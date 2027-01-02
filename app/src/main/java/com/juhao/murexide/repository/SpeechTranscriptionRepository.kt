package com.juhao.murexide.repository

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import com.juhao.murexide.data.MessageContent
import com.juhao.murexide.data.MessageItem
import com.juhao.murexide.datastore.AccountStorage
import com.juhao.murexide.datastore.SettingsStorage
import com.juhao.murexide.network.NetworkClient
import com.juhao.murexide.utils.QiniuUploader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

sealed interface AudioTranscriptionState {
    data class Loading(val partialText: String = "") : AudioTranscriptionState
    data class Success(val text: String) : AudioTranscriptionState
    data class Error(val message: String) : AudioTranscriptionState
}

/**
 * 语音消息转文字仓储：
 * 1. 若用户在设置中开启自定义 STT API，则使用兼容 OpenAI `/v1/audio/transcriptions` 的自定义接口；
 * 2. 默认直接调用云湖官方 SSE 流式接口 `POST /v1/msg/audio-to-text`，实时回传增量文本并支持随时取消；
 * 3. 无登录态或缺少会话标识时，在 Android 13+ 回退使用系统 [SpeechRecognizer]。
 */
object SpeechTranscriptionRepository {

    private const val REFERER_KEY = "Referer"
    private const val REFERER_VALUE = "https://myapp.jwznb.com"
    private const val MAX_AUDIO_BYTES = 15L * 1024L * 1024L
    private const val OFFICIAL_AUDIO_TO_TEXT_PATH = "/v1/msg/audio-to-text"

    data class CustomSttApiConfig(
        val enabled: Boolean,
        val url: String,
        val apiKey: String,
        val model: String,
        val language: String,
        val prompt: String
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val messageConversationKeys = ConcurrentHashMap<String, Set<String>>()

    private val sttHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val yunhuSttHttpClient: OkHttpClient by lazy {
        NetworkClient.okHttpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val _states = MutableStateFlow<Map<String, AudioTranscriptionState>>(emptyMap())
    val states: StateFlow<Map<String, AudioTranscriptionState>> = _states.asStateFlow()

    fun resolveSttEndpointUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        val parsed = trimmed.toHttpUrlOrNull() ?: return trimmed
        val cleanPath = parsed.encodedPath.trimEnd('/')
        return when {
            cleanPath.isEmpty() -> {
                parsed.newBuilder()
                    .encodedPath("/v1/audio/transcriptions")
                    .build()
                    .toString()
            }
            cleanPath.endsWith("/v1") -> {
                parsed.newBuilder()
                    .encodedPath("$cleanPath/audio/transcriptions")
                    .build()
                    .toString()
            }
            else -> parsed.toString()
        }
    }

    suspend fun loadCustomSttConfig(context: Context): CustomSttApiConfig {
        val storage = SettingsStorage(context.applicationContext)
        return CustomSttApiConfig(
            enabled = storage.getSttApiEnabled(),
            url = storage.getSttApiUrl(),
            apiKey = storage.getSttApiKey(),
            model = storage.getSttApiModel(),
            language = storage.getSttApiLanguage(),
            prompt = storage.getSttApiPrompt()
        )
    }

    suspend fun transcribeLocalAudioFile(
        context: Context,
        audioFile: File,
        audioSeconds: Int = 1,
        targetChatId: String = "",
        targetChatType: Int = 1,
        onPartialText: (String) -> Unit = {}
    ): String {
        if (!audioFile.exists() || audioFile.length() <= 0L) {
            throw IllegalStateException("录音文件为空，无法转写")
        }
        val appContext = context.applicationContext
        val config = loadCustomSttConfig(appContext)
        if (config.enabled && config.url.isNotBlank()) {
            return transcribeAudioFileWithCustomApi(audioFile, config)
        }
        return transcribeLocalAudioFileWithOfficialChannel(
            context = appContext,
            audioFile = audioFile,
            audioSeconds = audioSeconds.coerceAtLeast(1),
            targetChatId = targetChatId,
            targetChatType = targetChatType,
            onPartialText = onPartialText
        )
    }

    private suspend fun transcribeLocalAudioFileWithOfficialChannel(
        context: Context,
        audioFile: File,
        audioSeconds: Int,
        targetChatId: String,
        targetChatType: Int,
        onPartialText: (String) -> Unit
    ): String {
        val accountStorage = AccountStorage.getInstance(context)
        val token = accountStorage.getCurrentToken().orEmpty()
        val currentUserId = accountStorage.getCurrentUserId().orEmpty()

        // 优先尝试系统端侧/本地音频流识别（无需发送任何临时消息）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val androidLocal = runCatching {
                transcribeLocalFileWithAndroidAudioSource(context, audioFile)
            }.getOrNull()
            if (!androidLocal.isNullOrBlank()) {
                return androidLocal
            }
        }

        val validTargetChatId = targetChatId.trim()
        val canUseCurrentConversation = token.isNotBlank() &&
            validTargetChatId.isNotBlank() &&
            validTargetChatId != currentUserId

        if (canUseCurrentConversation) {
            return transcribeLocalAudioViaYunhuOfficial(
                context = context,
                token = token,
                targetChatId = validTargetChatId,
                targetChatType = targetChatType,
                audioFile = audioFile,
                audioSeconds = audioSeconds,
                onPartialText = onPartialText
            )
        }

        if (token.isBlank()) {
            throw IllegalStateException("请先登录后使用云湖官方语音转文字，或在设置中配置自定义语音转文字 API")
        }
        throw IllegalStateException("当前会话不支持官方通道直接转写未发送录音，请先发送语音后长按转文字，或在设置中配置自定义语音转文字 API")
    }

    private suspend fun transcribeLocalAudioViaYunhuOfficial(
        context: Context,
        token: String,
        targetChatId: String,
        targetChatType: Int,
        audioFile: File,
        audioSeconds: Int,
        onPartialText: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val uploader = QiniuUploader(
            context = context,
            userToken = token,
            uploadType = QiniuUploader.UPLOAD_TYPE_AUDIO
        )
        val uploadResp = uploader.upload(audioFile.absolutePath).getOrElse { err ->
            throw IllegalStateException("录音上传失败：${err.message ?: "请检查网络"}")
        }

        val messageRepository = MessageRepository()
        val content = MessageContent(
            audio = uploadResp.key,
            audioTime = audioSeconds,
            text = "",
            media = uploadResp.toMessageMedia()
        )
        val tempMsgId = messageRepository.sendMessage(
            token = token,
            chatId = targetChatId,
            chatType = targetChatType,
            content = content,
            contentType = MessageItem.CONTENT_TYPE_AUDIO
        ).getOrElse { err ->
            val rawReason = err.message.orEmpty()
            val friendly = when {
                rawReason.contains("好友") || rawReason.contains("禁言") ->
                    "当前会话限制发送语音，无法通过官方通道转文字，可在设置中配置自定义语音转文字 API"
                rawReason.isNotBlank() -> "官方语音转文字通道请求失败：$rawReason"
                else -> "官方语音转文字通道请求失败，请稍后重试"
            }
            throw IllegalStateException(friendly)
        }

        try {
            try {
                transcribeWithYunhuOfficialApi(
                    token = token,
                    chatType = targetChatType,
                    chatId = targetChatId,
                    msgId = tempMsgId,
                    onPartialText = onPartialText
                )
            } catch (firstErr: CancellationException) {
                throw firstErr
            } catch (_: Exception) {
                delay(350L)
                transcribeWithYunhuOfficialApi(
                    token = token,
                    chatType = targetChatType,
                    chatId = targetChatId,
                    msgId = tempMsgId,
                    onPartialText = onPartialText
                )
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching {
                    messageRepository.recallMessage(
                        token = token,
                        msgId = tempMsgId,
                        chatId = targetChatId,
                        chatType = targetChatType
                    )
                }.let { }
            }
        }
    }

    fun cancelTranscription(msgId: String) {
        if (msgId.isBlank()) return
        activeCalls.remove(msgId)?.cancel()
        activeJobs.remove(msgId)?.cancel()
        messageConversationKeys.remove(msgId)
        _states.update { it - msgId }
    }

    fun dismiss(msgId: String) {
        cancelTranscription(msgId)
    }

    /**
     * 退出会话时清理该会话下所有语音转文字记录与进行中的请求，
     * 再次进入会话后需要重新触发识别，避免状态常驻。
     */
    fun clearForConversation(chatType: Int, chatId: String) {
        val targetKey = "$chatType:$chatId"
        val matchedIds = messageConversationKeys.entries
            .filter { (_, keys) -> chatId.isBlank() || targetKey in keys }
            .map { it.key }
        if (matchedIds.isEmpty()) return
        matchedIds.forEach { id ->
            activeCalls.remove(id)?.cancel()
            activeJobs.remove(id)?.cancel()
            messageConversationKeys.remove(id)
        }
        _states.update { current ->
            var next = current
            matchedIds.forEach { id -> next = next - id }
            next
        }
    }

    fun clearAll() {
        activeCalls.values.forEach { it.cancel() }
        activeCalls.clear()
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        messageConversationKeys.clear()
        _states.value = emptyMap()
    }

    fun transcribeMessage(context: Context, message: MessageItem) {
        val msgId = message.msgId
        val audioUrl = message.audioUrl?.trim().orEmpty()
        if (msgId.isBlank() || (message.chatId.isBlank() && audioUrl.isBlank())) return

        val existing = _states.value[msgId]
        if (existing is AudioTranscriptionState.Loading) return

        val convKeys = buildSet {
            if (message.chatId.isNotBlank()) add("${message.chatType}:${message.chatId}")
            if (message.chatType == 1 && message.senderId.isNotBlank()) {
                add("${message.chatType}:${message.senderId}")
            }
        }
        messageConversationKeys[msgId] = convKeys

        val appContext = context.applicationContext
        _states.update { it + (msgId to AudioTranscriptionState.Loading()) }

        lateinit var job: Job
        job = scope.launch {
            try {
                val result = runCatching {
                    transcribeInternal(
                        context = appContext,
                        message = message,
                        audioUrl = audioUrl,
                        onPartialText = { partial ->
                            _states.update { current ->
                                if (current[msgId] is AudioTranscriptionState.Loading) {
                                    current + (msgId to AudioTranscriptionState.Loading(partial))
                                } else {
                                    current
                                }
                            }
                        }
                    )
                }
                result.fold(
                    onSuccess = { text ->
                        if (isActive && _states.value[msgId] is AudioTranscriptionState.Loading) {
                            _states.update {
                                it + (msgId to AudioTranscriptionState.Success(text))
                            }
                        }
                    },
                    onFailure = { err ->
                        if (err is CancellationException || !isActive) {
                            throw CancellationException("语音转文字已取消")
                        }
                        _states.update {
                            it + (msgId to AudioTranscriptionState.Error(
                                err.message?.takeIf { m -> m.isNotBlank() } ?: "语音转文字失败"
                            ))
                        }
                    }
                )
            } finally {
                activeCalls.remove(msgId)
                activeJobs.remove(msgId, job)
            }
        }
        activeJobs[msgId] = job
    }

    private suspend fun transcribeInternal(
        context: Context,
        message: MessageItem,
        audioUrl: String,
        onPartialText: (String) -> Unit
    ): String {
        val customConfig = loadCustomSttConfig(context)
        if (customConfig.enabled && customConfig.url.isNotBlank()) {
            if (audioUrl.isBlank()) {
                throw IllegalStateException("未找到语音音频地址，无法使用自定义 API 转写")
            }
            val downloadedFile = File.createTempFile("yh_stt_api_", ".m4a", context.cacheDir)
            try {
                downloadAudioToFile(audioUrl, downloadedFile)
                return transcribeAudioFileWithCustomApi(downloadedFile, customConfig)
            } finally {
                runCatching { downloadedFile.delete() }.let { }
            }
        }

        val accountStorage = AccountStorage.getInstance(context)
        val token = accountStorage.getCurrentToken().orEmpty()
        val currentUserId = accountStorage.getCurrentUserId().orEmpty()
        val effectiveChatId = when {
            message.chatType == 1 &&
                message.direction != "right" &&
                message.senderId.isNotBlank() &&
                (message.chatId.isBlank() || message.chatId == currentUserId) -> message.senderId
            else -> message.chatId
        }

        if (token.isNotBlank() && effectiveChatId.isNotBlank() && message.msgId.isNotBlank()) {
            return transcribeWithYunhuOfficialApi(
                token = token,
                chatType = message.chatType,
                chatId = effectiveChatId,
                msgId = message.msgId,
                onPartialText = onPartialText
            )
        }

        if (audioUrl.isBlank() || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            throw IllegalStateException("请先登录后使用云湖官方语音转文字，或在设置中配置自定义语音转文字 API")
        }

        return transcribeWithOfficialAndroidAudioSource(context, audioUrl)
    }

    private suspend fun transcribeAudioFileWithCustomApi(
        audioFile: File,
        config: CustomSttApiConfig
    ): String = withContext(Dispatchers.IO) {
        val endpointUrl = resolveSttEndpointUrl(config.url)
        val parsedUrl = endpointUrl.toHttpUrlOrNull()
            ?: throw IllegalStateException("自定义语音转文字 API 地址格式无效")

        if (!audioFile.exists() || audioFile.length() <= 0L) {
            throw IllegalStateException("语音音频文件为空，无法转写")
        }
        if (audioFile.length() > MAX_AUDIO_BYTES) {
            throw IllegalStateException("语音文件过大，暂不支持转写")
        }

        val fileName = audioFile.name.ifBlank { "voice.m4a" }
        val mimeType = when (audioFile.extension.lowercase(Locale.ROOT)) {
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "webm" -> "audio/webm"
            "flac" -> "audio/flac"
            else -> "audio/mp4"
        }

        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, audioFile.asRequestBody(mimeType.toMediaType()))
            .addFormDataPart("response_format", "json")

        val model = config.model.trim()
        if (model.isNotEmpty()) {
            multipartBuilder.addFormDataPart("model", model)
        }
        val language = config.language.trim()
        if (language.isNotEmpty()) {
            multipartBuilder.addFormDataPart("language", language)
        }
        val prompt = config.prompt.trim()
        if (prompt.isNotEmpty()) {
            multipartBuilder.addFormDataPart("prompt", prompt)
        }

        val requestBuilder = Request.Builder()
            .url(parsedUrl)
            .post(multipartBuilder.build())
            .header("Accept", "application/json, text/plain;q=0.9")

        val apiKey = config.apiKey.trim()
        if (apiKey.isNotEmpty()) {
            requestBuilder.header("Authorization", "Bearer $apiKey")
        }

        sttHttpClient.newCall(requestBuilder.build()).execute().use { resp ->
            val bodyStr = resp.body.string().trim()
            if (!resp.isSuccessful) {
                val errMsg = extractApiErrorMessage(bodyStr)
                    ?: bodyStr.takeIf { it.isNotBlank() && !it.startsWith("<") }?.take(140)
                    ?: "请求失败"
                throw IllegalStateException("API 转写失败（HTTP ${resp.code}）：$errMsg")
            }
            if (bodyStr.isEmpty()) {
                throw IllegalStateException("API 返回内容为空")
            }
            val parsedJson = runCatching {
                json.parseToJsonElement(bodyStr) as? JsonObject
            }.getOrNull()

            val extracted = if (parsedJson != null) {
                extractTranscribedText(parsedJson)
            } else if (!bodyStr.startsWith("<")) {
                bodyStr
            } else {
                null
            }

            extracted?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw IllegalStateException("未识别出有效文字内容")
        }
    }

    private fun extractApiErrorMessage(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        val root = runCatching {
            json.parseToJsonElement(rawBody) as? JsonObject
        }.getOrNull() ?: return null

        val errorObj = root["error"]
        if (errorObj is JsonObject) {
            (errorObj["message"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                return it.trim()
            }
        } else if (errorObj is JsonPrimitive) {
            errorObj.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                return it.trim()
            }
        }
        return listOf("message", "msg", "detail").firstNotNullOfOrNull { key ->
            (root[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.trim()
        }
    }

    private suspend fun transcribeWithYunhuOfficialApi(
        token: String,
        chatType: Int,
        chatId: String,
        msgId: String,
        onPartialText: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val baseUrl = NetworkClient.BASE_URL.trimEnd('/')
        val payload = buildJsonObject {
            put("chatType", chatType)
            put("chatId", chatId)
            put("msgId", msgId)
        }.toString()

        val request = Request.Builder()
            .url("$baseUrl$OFFICIAL_AUDIO_TO_TEXT_PATH")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("token", token)
            .header("Accept", "text/event-stream, application/json")
            .build()

        val call = yunhuSttHttpClient.newCall(request)
        activeCalls[msgId] = call
        val completionHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                call.cancel()
            }
        }

        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = runCatching { resp.body.string().trim() }.getOrDefault("")
                    val errMsg = extractApiErrorMessage(errBody)
                        ?: errBody.takeIf { it.isNotBlank() && !it.startsWith("<") }?.take(140)
                        ?: "语音转文字失败（HTTP ${resp.code}）"
                    throw IllegalStateException(errMsg)
                }

                val source = resp.body.source()
                val accumulated = StringBuilder()

                while (true) {
                    currentCoroutineContext().ensureActive()
                    val rawLine = source.readUtf8Line() ?: break
                    val line = rawLine.trim()
                    if (line.isEmpty()) continue

                    val dataPayload = when {
                        line.startsWith("data:") -> line.substring(5).trim()
                        line.startsWith("{") -> line
                        else -> continue
                    }
                    if (dataPayload.isEmpty()) continue
                    if (dataPayload == "[DONE]") break

                    val obj = runCatching {
                        json.parseToJsonElement(dataPayload) as? JsonObject
                    }.getOrNull() ?: continue

                    val code = (obj["code"] as? JsonPrimitive)?.intOrNull
                    if (code != null && code != 1) {
                        val errMsg = extractApiErrorMessage(dataPayload) ?: "语音转文字失败"
                        throw IllegalStateException(errMsg)
                    }

                    val chunkText = (obj["text"] as? JsonPrimitive)?.contentOrNull
                    if (!chunkText.isNullOrEmpty()) {
                        accumulated.append(chunkText)
                        onPartialText(accumulated.toString())
                    } else {
                        val extracted = extractTranscribedText(obj)
                        if (!extracted.isNullOrBlank()) {
                            accumulated.append(extracted)
                            onPartialText(accumulated.toString())
                        } else if (code == null) {
                            val errMsg = extractApiErrorMessage(dataPayload)
                            if (!errMsg.isNullOrBlank() &&
                                !errMsg.equals("success", ignoreCase = true) &&
                                !errMsg.equals("ok", ignoreCase = true)
                            ) {
                                throw IllegalStateException(errMsg)
                            }
                        }
                    }
                }

                val finalText = accumulated.toString().trim()
                if (finalText.isEmpty()) {
                    throw IllegalStateException("未识别到文字")
                }
                finalText
            }
        } catch (e: IOException) {
            if (call.isCanceled()) {
                throw CancellationException("已取消转文字")
            }
            throw e
        } finally {
            completionHandle?.dispose()
            activeCalls.remove(msgId, call)
        }
    }

    private fun extractTranscribedText(root: JsonObject): String? {
        val direct = listOf("text", "content", "result", "transcript").firstNotNullOfOrNull { key ->
            (root[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        }
        if (direct != null) return direct

        val dataElement = root["data"]
        if (dataElement is JsonPrimitive) {
            return dataElement.contentOrNull?.takeIf { it.isNotBlank() }
        }
        if (dataElement is JsonObject) {
            return listOf("text", "content", "result", "transcript").firstNotNullOfOrNull { key ->
                (dataElement[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            }
        }
        val segments = root["segments"] as? JsonArray
        if (segments != null && segments.isNotEmpty()) {
            val joined = segments.mapNotNull { seg ->
                ((seg as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull
            }.joinToString("").trim()
            if (joined.isNotEmpty()) return joined
        }
        return null
    }

    private data class DecodedPcmInfo(
        val pcmFile: File,
        val sampleRate: Int,
        val byteCount: Long
    )

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun transcribeWithOfficialAndroidAudioSource(
        context: Context,
        audioUrl: String
    ): String {
        val downloadedFile = File.createTempFile("yh_voice_", ".m4a", context.cacheDir)
        return try {
            downloadAudioToFile(audioUrl, downloadedFile)
            transcribeLocalFileWithAndroidAudioSource(context, downloadedFile)
        } finally {
            runCatching { downloadedFile.delete() }.let { }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun transcribeLocalFileWithAndroidAudioSource(
        context: Context,
        audioFile: File
    ): String {
        val isOnDevice = runCatching {
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        }.getOrDefault(false)
        val isStandard = runCatching {
            SpeechRecognizer.isRecognitionAvailable(context)
        }.getOrDefault(false)

        if (!isOnDevice && !isStandard) {
            throw IllegalStateException("当前系统未安装支持音频转写的官方语音识别服务")
        }

        var decodedPcm: DecodedPcmInfo? = null
        try {
            decodedPcm = decodeAudioToMono16BitPcm(context, audioFile)
            if (decodedPcm.byteCount <= 0L) {
                throw IllegalStateException("语音音频内容为空，无法转写")
            }

            if (isOnDevice) {
                val onDeviceResult = runCatching {
                    recognizePcmFileOnce(
                        context = context,
                        pcmInfo = decodedPcm,
                        preferOnDevice = true
                    )
                }.getOrNull()
                if (!onDeviceResult.isNullOrBlank()) {
                    return onDeviceResult
                }
            }

            if (isStandard) {
                val standardResult = recognizePcmFileOnce(
                    context = context,
                    pcmInfo = decodedPcm,
                    preferOnDevice = false
                )
                if (standardResult.isNotBlank()) {
                    return standardResult
                }
            }

            throw IllegalStateException("未识别出有效文字内容")
        } finally {
            runCatching { decodedPcm?.pcmFile?.delete() }.let { }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun recognizePcmFileOnce(
        context: Context,
        pcmInfo: DecodedPcmInfo,
        preferOnDevice: Boolean
    ): String {
        val pipe = ParcelFileDescriptor.createPipe()
        val readPfd = pipe[0]
        val writePfd = pipe[1]

        val writerJob = scope.launch {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(writePfd).use { out ->
                    pcmInfo.pcmFile.inputStream().use { input ->
                        val buffer = ByteArray(4096)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                        }
                        out.flush()
                    }
                }
            }.onFailure {
                runCatching { writePfd.close() }.let { }
            }
        }

        try {
            val recognized = withTimeoutOrNull(35_000L) {
                withContext(Dispatchers.Main) {
                    suspendCancellableCoroutine<Result<String>> { cont ->
                        val recognizer = runCatching {
                            if (preferOnDevice) {
                                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                            } else {
                                SpeechRecognizer.createSpeechRecognizer(context)
                            }
                        }.getOrElse { err ->
                            runCatching { readPfd.close() }.let { }
                            if (cont.isActive) cont.resume(Result.failure(err))
                            return@suspendCancellableCoroutine
                        }

                        var latestPartial = ""
                        var finished = false

                        fun finishWith(res: Result<String>) {
                            if (finished) return
                            finished = true
                            runCatching { readPfd.close() }.let { }
                            runCatching {
                                recognizer.cancel()
                                recognizer.destroy()
                            }.let { }
                            if (cont.isActive) {
                                cont.resume(res)
                            }
                        }

                        cont.invokeOnCancellation {
                            runCatching { readPfd.close() }.let { }
                            runCatching {
                                recognizer.cancel()
                                recognizer.destroy()
                            }.let { }
                        }

                        recognizer.setRecognitionListener(object : RecognitionListener {
                            override fun onReadyForSpeech(params: Bundle?) = Unit
                            override fun onBeginningOfSpeech() = Unit
                            override fun onRmsChanged(rmsdB: Float) = Unit
                            override fun onBufferReceived(buffer: ByteArray?) = Unit
                            override fun onEndOfSpeech() = Unit
                            override fun onEvent(eventType: Int, params: Bundle?) = Unit

                            override fun onPartialResults(partialResults: Bundle?) {
                                val partial = partialResults
                                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                    ?.firstOrNull { it.isNotBlank() }
                                    ?.trim()
                                if (!partial.isNullOrEmpty()) {
                                    latestPartial = partial
                                }
                            }

                            override fun onResults(results: Bundle?) {
                                val best = results
                                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                    ?.firstOrNull { it.isNotBlank() }
                                    ?.trim()
                                    .orEmpty()
                                    .ifBlank { latestPartial }
                                if (best.isNotBlank()) {
                                    finishWith(Result.success(best))
                                } else {
                                    finishWith(Result.failure(IllegalStateException("未识别到有效语音内容")))
                                }
                            }

                            override fun onError(error: Int) {
                                if (latestPartial.isNotBlank()) {
                                    finishWith(Result.success(latestPartial))
                                    return
                                }
                                val message = when (error) {
                                    SpeechRecognizer.ERROR_NO_MATCH,
                                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "未听清语音内容"
                                    SpeechRecognizer.ERROR_NETWORK,
                                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "语音识别网络异常，请检查网络"
                                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "系统语音服务暂不支持当前语言包"
                                    SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT,
                                    SpeechRecognizer.ERROR_CLIENT,
                                    SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "当前系统语音引擎不支持音频流转文字"
                                    else -> "语音转文字失败（错误码 $error）"
                                }
                                finishWith(Result.failure(IllegalStateException(message)))
                            }
                        })

                        val languageTag = Locale.getDefault().toLanguageTag()
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(
                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                            )
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readPfd)
                            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                            putExtra(
                                RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING,
                                AudioFormat.ENCODING_PCM_16BIT
                            )
                            putExtra(
                                RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE,
                                pcmInfo.sampleRate
                            )
                        }

                        runCatching {
                            recognizer.startListening(intent)
                        }.onFailure { err ->
                            finishWith(Result.failure(err))
                        }
                    }
                }
            } ?: throw IllegalStateException("语音转文字超时，请重试")

            return recognized.getOrThrow()
        } finally {
            writerJob.cancel()
            runCatching { readPfd.close() }.let { }
            runCatching { writePfd.close() }.let { }
        }
    }

    private suspend fun downloadAudioToFile(url: String, targetFile: File) = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).get()
        if (
            url.contains("chat-img.jwznb.com") ||
            url.contains("jwznb.com") ||
            url.contains("myapp.jwznb.com")
        ) {
            builder.header(REFERER_KEY, REFERER_VALUE)
        }
        NetworkClient.okHttpClient.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("下载语音失败（HTTP ${response.code}）")
            }
            FileOutputStream(targetFile).use { out ->
                response.body.byteStream().use { input ->
                    val buf = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_AUDIO_BYTES) {
                            throw IllegalStateException("语音文件过大，暂不支持转写")
                        }
                        out.write(buf, 0, read)
                    }
                }
            }
        }
    }

    private suspend fun decodeAudioToMono16BitPcm(
        context: Context,
        audioFile: File
    ): DecodedPcmInfo = withContext(Dispatchers.IO) {
        val pcmFile = File.createTempFile("yh_voice_pcm_", ".pcm", context.cacheDir)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(audioFile.absolutePath)
            var trackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    trackFormat = format
                    break
                }
            }
            val inputFormat = trackFormat ?: throw IllegalStateException("无法解析语音音频轨道")
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("不支持的语音编码格式")

            extractor.selectTrack(trackIndex)
            var sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                16000
            }
            var channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else {
                1
            }

            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var writtenBytes = 0L

            FileOutputStream(pcmFile).use { pcmOut ->
                while (!outputDone) {
                    if (!inputDone) {
                        val inBufIndex = decoder.dequeueInputBuffer(10_000L)
                        if (inBufIndex >= 0) {
                            val inBuf = decoder.getInputBuffer(inBufIndex)
                            if (inBuf != null) {
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    decoder.queueInputBuffer(
                                        inBufIndex,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    inputDone = true
                                } else {
                                    val presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                                    decoder.queueInputBuffer(
                                        inBufIndex,
                                        0,
                                        sampleSize,
                                        presentationTimeUs,
                                        0
                                    )
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outIndex = decoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val newFormat = decoder.outputFormat
                            if (newFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = newFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (newFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channelCount = newFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                    .coerceAtLeast(1)
                            }
                        }
                        outIndex >= 0 -> {
                            val outBuf = decoder.getOutputBuffer(outIndex)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val chunk = ByteArray(bufferInfo.size)
                                outBuf.get(chunk)
                                val monoChunk = if (channelCount <= 1) {
                                    chunk
                                } else {
                                    downmix16BitPcmToMono(chunk, channelCount)
                                }
                                pcmOut.write(monoChunk)
                                writtenBytes += monoChunk.size
                            }
                            decoder.releaseOutputBuffer(outIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
                pcmOut.flush()
            }

            DecodedPcmInfo(
                pcmFile = pcmFile,
                sampleRate = sampleRate.coerceIn(8000, 48000),
                byteCount = writtenBytes
            )
        } catch (e: Exception) {
            runCatching { pcmFile.delete() }.let { }
            throw e
        } finally {
            runCatching { codec?.stop() }.let { }
            runCatching { codec?.release() }.let { }
            runCatching { extractor.release() }.let { }
        }
    }

    private fun downmix16BitPcmToMono(interleaved: ByteArray, channels: Int): ByteArray {
        if (channels <= 1 || interleaved.size < channels * 2) return interleaved
        val frameBytes = channels * 2
        val frameCount = interleaved.size / frameBytes
        val src = ByteBuffer.wrap(interleaved).order(ByteOrder.LITTLE_ENDIAN)
        val dst = ByteBuffer.allocate(frameCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (frame in 0 until frameCount) {
            var sum = 0
            for (ch in 0 until channels) {
                sum += src.short.toInt()
            }
            val avg = (sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            dst.putShort(avg.toShort())
        }
        return dst.array()
    }
}
