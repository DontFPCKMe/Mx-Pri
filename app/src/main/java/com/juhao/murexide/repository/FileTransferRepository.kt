package com.juhao.murexide.repository

import com.juhao.murexide.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * WebRTC P2P 好友在线文件直传信令接口 (/v1/file/answer, /v1/file/candidate, /v1/file/disconnect)。
 */
class FileTransferRepository(
    private val client: OkHttpClient = NetworkClient.okHttpClient,
    private val overrideBaseUrl: String? = null
) {
    private val baseUrl get() = overrideBaseUrl ?: NetworkClient.BASE_URL
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun sendAnswer(
        token: String,
        deviceId: String,
        userId: String,
        sessionId: String,
        sdp: String,
        type: String = "answer",
        fileProtocol: Int = 1
    ): Result<Unit> = postSignal(
        token = token,
        deviceId = deviceId,
        path = "/v1/file/answer",
        payload = buildJsonObject {
            put("deviceId", deviceId)
            put("userId", userId)
            put("sessionId", sessionId)
            put("description", buildJsonObject {
                put("type", type)
                put("sdp", sdp)
                put("fileProtocol", fileProtocol)
            })
        }
    )

    suspend fun sendCandidate(
        token: String,
        deviceId: String,
        userId: String,
        did: String,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String
    ): Result<Unit> = postSignal(
        token = token,
        deviceId = deviceId,
        path = "/v1/file/candidate",
        payload = buildJsonObject {
            put("deviceId", deviceId)
            put("userId", userId)
            put("data", buildJsonObject {
                put("did", did)
                put("sdpMid", sdpMid)
                put("sdpMLineIndex", sdpMLineIndex)
                put("candidate", candidate)
            })
        }
    )

    suspend fun disconnect(
        token: String,
        deviceId: String,
        userId: String,
        sessionId: String
    ): Result<Unit> = postSignal(
        token = token,
        deviceId = deviceId,
        path = "/v1/file/disconnect",
        payload = buildJsonObject {
            put("deviceId", deviceId)
            put("userId", userId)
            put("sessionId", sessionId)
        }
    )

    private suspend fun postSignal(
        token: String,
        deviceId: String,
        path: String,
        payload: JsonObject
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext Result.failure(IllegalStateException("未登录"))
        try {
            val builder = Request.Builder()
                .url("$baseUrl$path")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("token", token)
            if (deviceId.isNotBlank()) {
                builder.header("Device-Id", deviceId)
            }
            client.newCall(builder.build()).execute().use { response ->
                val text = response.body.string()
                val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                if (!response.isSuccessful) {
                    val msg = (root?.get("msg") as? JsonPrimitive)?.contentOrNull.orEmpty()
                    return@use Result.failure(Exception(msg.ifBlank { "HTTP error: ${response.code}" }))
                }
                val code = (root?.get("code") as? JsonPrimitive)?.intOrNull ?: 1
                if (code == 1) Result.success(Unit)
                else Result.failure(Exception((root?.get("msg") as? JsonPrimitive)?.contentOrNull.orEmpty().ifBlank { "信令发送失败" }))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
