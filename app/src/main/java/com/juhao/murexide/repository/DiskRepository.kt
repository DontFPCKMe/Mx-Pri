package com.juhao.murexide.repository

import com.juhao.murexide.data.DiskFileItem
import com.juhao.murexide.data.DiskListResponse
import com.juhao.murexide.data.DiskSizeResponse
import com.juhao.murexide.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class DiskRepository {
    private val client = NetworkClient.okHttpClient
    private val baseUrl get() = NetworkClient.BASE_URL
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun postJsonObject(
        path: String,
        token: String,
        payload: JsonObject
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl$path")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .header("token", token)
                .build()
            client.newCall(request).execute().use { resp ->
                val bodyStr = resp.body.string()
                if (resp.isSuccessful) {
                    Result.success(bodyStr)
                } else {
                    val serverMsg = runCatching {
                        JSONObject(bodyStr).optString("msg")
                    }.getOrNull().orEmpty()
                    Result.failure(
                        HttpStatusException(
                            code = resp.code,
                            message = serverMsg.ifBlank { "HTTP ${resp.code}" }
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private class HttpStatusException(
        val code: Int,
        override val message: String
    ) : Exception(message)

    private fun parseOperationStatus(body: String, defaultError: String) {
        val obj = JSONObject(body)
        val code = obj.optInt("code", 0)
        if (code != 1) {
            val msg = obj.optString("msg", "").trim()
            throw Exception(msg.ifEmpty { defaultError })
        }
    }

    private fun mapToJsonObject(body: Map<String, Any?>): JsonObject = buildJsonObject {
        body.forEach { (k, v) ->
            when (v) {
                is String -> put(k, v)
                is Int -> put(k, v)
                is Long -> put(k, v)
                is Boolean -> put(k, v)
                is JsonElement -> put(k, v)
                null -> put(k, "")
            }
        }
    }

    suspend fun listFiles(
        token: String,
        chatId: String,
        folderId: Long,
        sort: String = "name_asc"
    ): Result<List<DiskFileItem>> = withContext(Dispatchers.IO) {
        postJsonObject(
            path = "/v1/disk/file-list",
            token = token,
            payload = mapToJsonObject(
                mapOf(
                    "chatId" to chatId,
                    "chatType" to 2,
                    "folderId" to folderId,
                    "sort" to sort
                )
            )
        ).mapCatching { body ->
            val parsed = json.decodeFromString(DiskListResponse.serializer(), body)
            if (parsed.code == 1) parsed.data?.list.orEmpty()
            else throw Exception(parsed.msg.ifEmpty { "获取列表失败" })
        }
    }

    suspend fun getTotalSize(token: String, chatId: String): Result<Long> =
        withContext(Dispatchers.IO) {
            postJsonObject(
                path = "/v1/disk/file-size",
                token = token,
                payload = mapToJsonObject(mapOf("chatId" to chatId, "chatType" to 2))
            ).mapCatching { body ->
                val parsed = json.decodeFromString(DiskSizeResponse.serializer(), body)
                if (parsed.code == 1) parsed.data?.totalSize ?: 0L
                else throw Exception(parsed.msg.ifEmpty { "获取大小失败" })
            }
        }

    suspend fun createFolder(
        token: String,
        chatId: String,
        folderName: String,
        parentFolderId: Long
    ): Result<Unit> = withContext(Dispatchers.IO) {
        postJsonObject(
            path = "/v1/disk/create-folder",
            token = token,
            payload = mapToJsonObject(
                mapOf(
                    "chatId" to chatId,
                    "chatType" to 2,
                    "folderName" to folderName,
                    "parentFolderId" to parentFolderId
                )
            )
        ).mapCatching { body ->
            parseOperationStatus(body, "创建文件夹失败")
        }
    }

    suspend fun uploadFile(
        token: String,
        chatId: String,
        fileSizeBytes: Long,
        fileName: String,
        fileMd5WithExt: String,
        fileEtag: String,
        qiniuKey: String,
        folderId: Long
    ): Result<Unit> = withContext(Dispatchers.IO) {
        postJsonObject(
            path = "/v1/disk/upload-file",
            token = token,
            payload = mapToJsonObject(
                mapOf(
                    "chatId" to chatId,
                    "chatType" to 2,
                    "fileSize" to fileSizeBytes,
                    "fileName" to fileName,
                    "fileMd5" to fileMd5WithExt,
                    "fileEtag" to fileEtag,
                    "qiniuKey" to qiniuKey,
                    "folderId" to folderId
                )
            )
        ).mapCatching { body ->
            parseOperationStatus(body, "写入群云盘失败")
        }
    }

    suspend fun rename(
        token: String,
        chatId: String,
        id: Long,
        objectType: Int,
        name: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("chatId", chatId)
            put("groupId", chatId)
            put("chatType", 2)
            put("id", id)
            put("objectType", objectType)
            put("name", name)
            if (objectType == 1) {
                put("folderId", id)
                put("folderName", name)
            } else {
                put("fileId", id)
                put("fileName", name)
            }
        }
        postJsonObject("/v1/disk/rename", token, payload).mapCatching { body ->
            parseOperationStatus(body, "重命名失败")
        }
    }

    suspend fun remove(
        token: String,
        chatId: String,
        id: Long,
        objectType: Int,
        parentFolderId: Long = 0L
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val idsArray: JsonArray = buildJsonArray { add(JsonPrimitive(id)) }
        val payload = buildJsonObject {
            put("chatId", chatId)
            put("groupId", chatId)
            put("chatType", 2)
            put("id", id)
            put("ids", idsArray)
            put("objectType", objectType)
            put("parentFolderId", parentFolderId)
            if (objectType == 1) {
                put("folderId", id)
            } else {
                put("fileId", id)
                put("folderId", parentFolderId)
            }
        }

        val candidatePaths = buildList {
            add("/v1/disk/remove")
            add("/v1/disk/delete")
            if (objectType == 1) {
                add("/v1/disk/delete-folder")
                add("/v1/disk/remove-folder")
            } else {
                add("/v1/disk/delete-file")
                add("/v1/disk/remove-file")
            }
        }

        var primaryResult: Result<Unit>? = null
        for (path in candidatePaths) {
            val attempt = postJsonObject(path, token, payload).mapCatching { body ->
                parseOperationStatus(body, "删除失败")
            }
            if (attempt.isSuccess) {
                return@withContext Result.success(Unit)
            }
            if (primaryResult == null) {
                primaryResult = attempt
            }
            val err = attempt.exceptionOrNull()
            // Stop retrying alternate routes if server responded with an explicit business permission error
            val msg = err?.message.orEmpty()
            val isRouteError = (err is HttpStatusException && (err.code == 404 || err.code == 405)) ||
                msg.contains("404") ||
                msg.contains("not found", ignoreCase = true)
            if (!isRouteError && msg.isNotBlank() &&
                (msg.contains("权限") || msg.contains("群主") || msg.contains("管理员") || msg.contains("非空"))
            ) {
                return@withContext attempt
            }
        }
        primaryResult ?: Result.failure(Exception("删除失败"))
    }

    /** 1.6.46 群云盘文件 MD5 存在性预检（秒传检查 POST /v1/disk/file-exist-check） */
    suspend fun checkFileExist(
        token: String,
        fileMd5: String
    ): Result<DiskFileExistResult> = withContext(Dispatchers.IO) {
        postJsonObject(
            path = "/v1/disk/file-exist-check",
            token = token,
            payload = buildJsonObject { put("fileMd5", fileMd5) }
        ).mapCatching { body ->
            val root = JSONObject(body)
            if (root.optInt("code") != 1) {
                throw Exception(root.optString("msg").ifBlank { "秒传检查失败" })
            }
            val data = root.optJSONObject("data")
            val etag = data?.optString("fileEtag").orEmpty()
            val qiniuKey = data?.optString("qiniuKey").orEmpty()
            DiskFileExistResult(
                exists = etag.isNotBlank() && qiniuKey.isNotBlank(),
                fileEtag = etag,
                qiniuKey = qiniuKey
            )
        }
    }

    /**
     * 1.6.46 获取群 WebDAV 挂载列表（POST /v1/mount-setting/list）。
     * 若提供 RSA 公钥 PEM，将随机生成 AES-128 Key + IV 并 RSA 加密上传，自动用 AES/CBC/PKCS5Padding 解密 webdavPassword。
     */
    suspend fun listMountSettings(
        token: String,
        groupId: String,
        rsaPublicKeyPem: String? = null
    ): Result<List<WebDavMountSetting>> = withContext(Dispatchers.IO) {
        var plainAesKey: ByteArray? = null
        var plainIv: ByteArray? = null
        var encryptKey = ""
        var encryptIv = ""

        if (!rsaPublicKeyPem.isNullOrBlank()) {
            runCatching {
                val rnd = java.security.SecureRandom()
                val keyBytes = ByteArray(16).also { rnd.nextBytes(it) }
                val ivBytes = ByteArray(16).also { rnd.nextBytes(it) }
                val keyB64 = android.util.Base64.encodeToString(keyBytes, android.util.Base64.NO_WRAP)
                val ivB64 = android.util.Base64.encodeToString(ivBytes, android.util.Base64.NO_WRAP)
                encryptKey = rsaEncryptBase64(keyB64.toByteArray(Charsets.UTF_8), rsaPublicKeyPem)
                encryptIv = rsaEncryptBase64(ivB64.toByteArray(Charsets.UTF_8), rsaPublicKeyPem)
                plainAesKey = keyBytes
                plainIv = ivBytes
            }
        }

        postJsonObject(
            path = "/v1/mount-setting/list",
            token = token,
            payload = buildJsonObject {
                put("groupId", groupId)
                put("encryptKey", encryptKey)
                put("encryptIv", encryptIv)
            }
        ).mapCatching { body ->
            val root = JSONObject(body)
            if (root.optInt("code") != 1) {
                throw Exception(root.optString("msg").ifBlank { "获取 WebDAV 挂载列表失败" })
            }
            val arr = root.optJSONObject("data")?.optJSONArray("list")
            buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val rawPwd = obj.optString("webdavPassword")
                        val decryptedPwd = if (rawPwd.isNotBlank() && plainAesKey != null && plainIv != null) {
                            runCatching { aesCbcDecryptBase64(rawPwd, plainAesKey!!, plainIv!!) }
                                .getOrDefault(rawPwd)
                        } else {
                            rawPwd
                        }
                        add(
                            WebDavMountSetting(
                                id = obj.optLong("id"),
                                groupId = obj.optString("groupId").ifBlank { groupId },
                                mountName = obj.optString("mountName"),
                                webdavUrl = obj.optString("webdavUrl"),
                                webdavUserName = obj.optString("webdavUserName"),
                                webdavPassword = decryptedPwd,
                                webdavRootPath = obj.optString("webdavRootPath")
                            )
                        )
                    }
                }
            }
        }
    }

    /** 创建群 WebDAV 挂载配置（POST /v1/mount-setting/create） */
    suspend fun createMountSetting(
        token: String,
        groupId: String,
        mountName: String,
        webdavUrl: String,
        webdavUserName: String,
        webdavPassword: String,
        webdavRootPath: String
    ): Result<Unit> = postJsonObject(
        path = "/v1/mount-setting/create",
        token = token,
        payload = buildJsonObject {
            put("groupId", groupId)
            put("mountName", mountName.trim())
            put("webdavUrl", webdavUrl.trim())
            put("webdavUserName", webdavUserName.trim())
            put("webdavPassword", webdavPassword)
            put("webdavRootPath", webdavRootPath.trim().ifBlank { "/" })
        }
    ).mapCatching { body -> parseOperationStatus(body, "添加 WebDAV 挂载失败") }

    /** 编辑群 WebDAV 挂载配置（1.6.46: POST /v1/mount-setting/edit） */
    suspend fun editMountSetting(
        token: String,
        id: Long,
        mountName: String,
        webdavUrl: String,
        webdavUserName: String,
        webdavPassword: String,
        webdavRootPath: String
    ): Result<Unit> = postJsonObject(
        path = "/v1/mount-setting/edit",
        token = token,
        payload = buildJsonObject {
            put("id", id)
            put("mountName", mountName.trim())
            put("webdavUrl", webdavUrl.trim())
            put("webdavUserName", webdavUserName.trim())
            put("webdavPassword", webdavPassword)
            put("webdavRootPath", webdavRootPath.trim().ifBlank { "/" })
        }
    ).mapCatching { body -> parseOperationStatus(body, "编辑 WebDAV 挂载失败") }

    /** 删除群 WebDAV 挂载配置（POST /v1/mount-setting/delete） */
    suspend fun deleteMountSetting(token: String, id: Long): Result<Unit> = postJsonObject(
        path = "/v1/mount-setting/delete",
        token = token,
        payload = buildJsonObject { put("id", id) }
    ).mapCatching { body -> parseOperationStatus(body, "删除 WebDAV 挂载失败") }

    private fun rsaEncryptBase64(plainBytes: ByteArray, pem: String): String {
        val cleaned = pem
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace(Regex("\\s"), "")
        val keyBytes = android.util.Base64.decode(cleaned, android.util.Base64.DEFAULT)
        val pubKey = java.security.KeyFactory.getInstance("RSA")
            .generatePublic(java.security.spec.X509EncodedKeySpec(keyBytes))
        val cipher = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, pubKey)
        return android.util.Base64.encodeToString(cipher.doFinal(plainBytes), android.util.Base64.NO_WRAP)
    }

    private fun aesCbcDecryptBase64(cipherBase64: String, keyBytes: ByteArray, ivBytes: ByteArray): String {
        val encrypted = android.util.Base64.decode(cipherBase64, android.util.Base64.DEFAULT)
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(keyBytes, "AES"),
            javax.crypto.spec.IvParameterSpec(ivBytes)
        )
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }
}

data class DiskFileExistResult(
    val exists: Boolean,
    val fileEtag: String = "",
    val qiniuKey: String = ""
)

data class WebDavMountSetting(
    val id: Long = 0L,
    val groupId: String = "",
    val mountName: String = "",
    val webdavUrl: String = "",
    val webdavUserName: String = "",
    val webdavPassword: String = "",
    val webdavRootPath: String = "/"
)