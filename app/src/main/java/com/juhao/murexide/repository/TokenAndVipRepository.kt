package com.juhao.murexide.repository

import com.juhao.murexide.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class TokenProductItem(
    val id: Long,
    val name: String,
    val description: String = "",
    val count: Long = 0L,
    val price: Double = 0.0,
    val priceOriginal: Double = 0.0
)

@Serializable
data class TokenRecordItem(
    val reason: String,
    val changeCount: Long,
    val createTime: Long = 0L
)

@Serializable
data class WeixinPayParams(
    val partnerId: String = "",
    val prepayId: String = "",
    val packageValue: String = "",
    val nonceStr: String = "",
    val timeStamp: String = "",
    val paySign: String = ""
)

@Serializable
data class VipProductItem(
    val id: Long,
    val name: String,
    val description: String = "",
    val price: Double = 0.0,
    val priceOriginal: Double = 0.0,
    val durationText: String = ""
)

@Serializable
data class VipBenefitItem(
    val title: String,
    val description: String = "",
    val iconUrl: String = ""
)

@Serializable
data class CoinShopOrderItem(
    val id: String = "",
    val productName: String = "",
    val productImage: String = "",
    val price: Double = 0.0,
    val payTime: Long = 0L,
    val statusText: String = ""
)

/**
 * AI Token 算力、VIP 会员与金币商城订单接口（不含广告任务）。
 */
class TokenAndVipRepository(
    private val client: OkHttpClient = NetworkClient.okHttpClient,
    private val overrideBaseUrl: String? = null
) {
    private val baseUrl get() = overrideBaseUrl ?: NetworkClient.BASE_URL
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private suspend fun postJson(token: String, path: String, payload: JsonObject): Result<JsonObject> =
        withContext(Dispatchers.IO) {
            if (token.isBlank()) return@withContext Result.failure(IllegalStateException("未登录"))
            try {
                val request = Request.Builder()
                    .url("$baseUrl$path")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .header("token", token)
                    .build()
                client.newCall(request).execute().use { response ->
                    val text = response.body.string()
                    val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                    if (!response.isSuccessful) {
                        val msg = root?.str("msg", "message").orEmpty()
                        return@use Result.failure(Exception(msg.ifBlank { "HTTP error: ${response.code}" }))
                    }
                    if (root == null) return@use Result.failure(Exception("响应格式无效"))
                    val code = root.intVal("code")
                    if (code == 1) Result.success(root)
                    else Result.failure(Exception(root.str("msg", "message").ifBlank { "请求失败 ($code)" }))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    // ---------- AI Token (/v1/token/*) ----------

    suspend fun getTokenProducts(token: String, platform: String = "android"): Result<List<TokenProductItem>> =
        postJson(token, "/v1/token/token-product-list", buildJsonObject {
            put("platform", platform)
        }).map { root ->
            extractArray(root["data"], "list", "products").mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                TokenProductItem(
                    id = obj.longVal("id"),
                    name = obj.str("name", "title").ifBlank { "Token 套餐" },
                    description = obj.str("description", "desc"),
                    count = obj.longVal("count", "tokenCount"),
                    price = obj.doubleVal("price"),
                    priceOriginal = obj.doubleVal("priceOriginal", "originalPrice")
                )
            }
        }

    suspend fun getTokenRecords(token: String, page: Int = 1, size: Int = 20): Result<List<TokenRecordItem>> =
        postJson(token, "/v1/token/token-record-list", buildJsonObject {
            put("page", page)
            put("size", size)
        }).map { root ->
            extractArray(root["data"], "tokenRecord", "list", "records").mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                TokenRecordItem(
                    reason = obj.str("reason", "desc", "title").ifBlank { "Token 变动" },
                    changeCount = obj.longVal("changeCount", "change", "count"),
                    createTime = obj.longVal("createTime", "create_time", "time")
                )
            }
        }

    suspend fun createTokenOrder(token: String, productId: Long): Result<String> =
        postJson(token, "/v1/token/order-create", buildJsonObject { put("id", productId) })
            .mapCatching { root ->
                (root["data"] as? JsonObject)?.str("id", "orderNo", "orderId")
                    ?.takeIf(String::isNotBlank)
                    ?: error("未返回订单号")
            }

    suspend fun getTokenWeixinPayParams(
        token: String,
        orderNo: String,
        amount: Double,
        description: String
    ): Result<WeixinPayParams> = postJson(token, "/v1/token/weixinpay", buildJsonObject {
        put("orderNo", orderNo)
        put("amount", amount)
        put("description", description)
    }).map { root -> (root["data"] as? JsonObject)?.toWeixinPayParams() ?: WeixinPayParams() }

    suspend fun editTokenOrder(token: String, orderId: String, orderStatus: Int): Result<Unit> =
        postJson(token, "/v1/token/order-edit", buildJsonObject {
            put("orderId", orderId)
            put("orderStatus", orderStatus)
        }).map { }

    suspend fun checkTokenOrder(token: String, orderId: String, verificationData: String): Result<Int> =
        postJson(token, "/v1/token/order-check", buildJsonObject {
            put("orderId", orderId)
            put("verificationData", verificationData)
        }).map { root -> (root["data"] as? JsonObject)?.intVal("checkStatus") ?: 0 }

    // ---------- VIP (/v1/vip/*) ----------

    suspend fun getVipProducts(token: String, platform: String = "android"): Result<List<VipProductItem>> =
        postJson(token, "/v1/vip/vip-product-list", buildJsonObject {
            put("platform", platform)
        }).map { root ->
            extractArray(root["data"], "list", "products", "vipProducts").mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                VipProductItem(
                    id = obj.longVal("id"),
                    name = obj.str("name", "title").ifBlank { "VIP 套餐" },
                    description = obj.str("description", "desc", "subTitle"),
                    price = obj.doubleVal("price"),
                    priceOriginal = obj.doubleVal("priceOriginal", "originalPrice"),
                    durationText = obj.str("durationText", "duration", "unit")
                )
            }
        }

    suspend fun getVipBenefits(token: String): Result<List<VipBenefitItem>> =
        postJson(token, "/v1/vip/vip-benefits-list", JsonObject(emptyMap())).map { root ->
            extractArray(root["data"], "list", "benefits").mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                VipBenefitItem(
                    title = obj.str("title", "name").ifBlank { "VIP 权益" },
                    description = obj.str("description", "desc", "content"),
                    iconUrl = obj.str("icon", "iconUrl", "image")
                )
            }
        }

    suspend fun createVipOrder(token: String, productId: Long, payChannel: String): Result<String> =
        postJson(token, "/v1/vip/order-create", buildJsonObject {
            put("id", productId)
            put("payChannel", payChannel)
        }).mapCatching { root ->
            (root["data"] as? JsonObject)?.str("id", "orderNo", "orderId")
                ?.takeIf(String::isNotBlank)
                ?: error("未返回 VIP 订单号")
        }

    suspend fun getVipAlipayParams(
        token: String,
        orderNo: String,
        amount: Double,
        description: String
    ): Result<String> = postJson(token, "/v1/vip/alipay", buildJsonObject {
        put("orderNo", orderNo)
        put("amount", amount)
        put("description", description)
    }).mapCatching { root ->
        (root["data"] as? JsonObject)?.str("orderInfo", "order_info")
            ?.takeIf(String::isNotBlank)
            ?: error("未返回支付宝支付参数")
    }

    suspend fun getVipWeixinPayParams(
        token: String,
        orderNo: String,
        amount: Double,
        description: String
    ): Result<WeixinPayParams> = postJson(token, "/v1/vip/weixinpay", buildJsonObject {
        put("orderNo", orderNo)
        put("amount", amount)
        put("description", description)
    }).map { root -> (root["data"] as? JsonObject)?.toWeixinPayParams() ?: WeixinPayParams() }

    suspend fun editVipOrder(token: String, orderId: String, orderStatus: Int): Result<Unit> =
        postJson(token, "/v1/vip/order-edit", buildJsonObject {
            put("orderId", orderId)
            put("orderStatus", orderStatus)
        }).map { }

    suspend fun checkVipOrder(token: String, orderId: String, verificationData: String): Result<Int> =
        postJson(token, "/v1/vip/order-check", buildJsonObject {
            put("orderId", orderId)
            put("verificationData", verificationData)
        }).map { root -> (root["data"] as? JsonObject)?.intVal("checkStatus") ?: 0 }

    // ---------- Coin Shop (/v1/coin/shop/*, 无广告接口) ----------

    suspend fun createCoinShopOrder(token: String, productId: Long, price: Double): Result<Unit> =
        postJson(token, "/v1/coin/shop/order-create", buildJsonObject {
            put("productId", productId)
            put("price", price)
        }).map { }

    suspend fun getCoinShopOrderList(token: String, page: Int = 1, size: Int = 50): Result<List<CoinShopOrderItem>> =
        postJson(token, "/v1/coin/shop/order-list", buildJsonObject {
            put("page", page)
            put("size", size)
        }).map { root ->
            extractArray(root["data"], "list", "orders", "records").mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val imagesArr = obj["productImages"] as? JsonArray
                val firstImg = imagesArr?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                CoinShopOrderItem(
                    id = obj.str("id", "orderId", "orderNo"),
                    productName = obj.str("productName", "name", "title").ifBlank { "金币商品" },
                    productImage = firstImg.ifBlank { obj.str("productImage", "image", "cover") },
                    price = obj.doubleVal("price", "coin"),
                    payTime = obj.longVal("payTime", "createTime", "time"),
                    statusText = obj.str("statusText", "status")
                )
            }
        }

    private fun JsonObject.toWeixinPayParams() = WeixinPayParams(
        partnerId = str("partnerId", "partnerid"),
        prepayId = str("prepayId", "prepayid"),
        packageValue = str("packageValue", "package"),
        nonceStr = str("nonceStr", "noncestr"),
        timeStamp = str("timeStamp", "timestamp"),
        paySign = str("paySign", "sign")
    )

    private fun extractArray(el: kotlinx.serialization.json.JsonElement?, vararg keys: String): JsonArray {
        return when (el) {
            is JsonArray -> el
            is JsonObject -> {
                for (k in keys) {
                    val arr = el[k] as? JsonArray
                    if (arr != null) return arr
                }
                JsonArray(emptyList())
            }
            else -> JsonArray(emptyList())
        }
    }

    private fun JsonObject.str(vararg keys: String): String =
        keys.firstNotNullOfOrNull { key ->
            (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
        }.orEmpty()

    private fun JsonObject.intVal(vararg keys: String): Int =
        keys.firstNotNullOfOrNull { key ->
            val p = this[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            p.intOrNull ?: p.contentOrNull?.toIntOrNull()
        } ?: 0

    private fun JsonObject.longVal(vararg keys: String): Long =
        keys.firstNotNullOfOrNull { key ->
            val p = this[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            p.longOrNull ?: p.contentOrNull?.toLongOrNull()
        } ?: 0L

    private fun JsonObject.doubleVal(vararg keys: String): Double =
        keys.firstNotNullOfOrNull { key ->
            val p = this[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            p.doubleOrNull ?: p.contentOrNull?.toDoubleOrNull()
        } ?: 0.0
}
