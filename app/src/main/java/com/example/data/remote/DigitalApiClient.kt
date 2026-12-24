package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ApiResult(
    val ok: Boolean,
    val status: Int,
    val json: JSONObject,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val requestId: String? = null,
)

class DigitalApiClient {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private var activeSocket: WebSocket? = null

    suspend fun request(
        baseUrl: String,
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        accessToken: String? = null,
    ): ApiResult = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (!cleanBase.startsWith("http://") && !cleanBase.startsWith("https://")) {
            return@withContext ApiResult(
                ok = false,
                status = 0,
                json = JSONObject(),
                errorCode = "INVALID_SERVER_URL",
                errorMessage = "عنوان الخادم يجب أن يبدأ بـ http:// أو https://",
            )
        }
        val reqBuilder = Request.Builder()
            .url("$cleanBase$path")
            .header("ngrok-skip-browser-warning", "true")
        if (!accessToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $accessToken")
        }
        when (method.uppercase()) {
            "GET" -> reqBuilder.get()
            "POST" -> reqBuilder.post((body?.toString() ?: "{}").toRequestBody(jsonMedia))
            "PATCH" -> reqBuilder.patch((body?.toString() ?: "{}").toRequestBody(jsonMedia))
            "PUT" -> reqBuilder.put((body?.toString() ?: "{}").toRequestBody(jsonMedia))
            "DELETE" -> reqBuilder.delete(body?.toString()?.toRequestBody(jsonMedia))
        }

        runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
                val errObj = json.optJSONObject("error")
                ApiResult(
                    ok = res.isSuccessful,
                    status = res.code,
                    json = json,
                    errorCode = errObj?.optString("code"),
                    errorMessage = errObj?.optString("message"),
                    requestId = json.optString("requestId").takeIf { it.isNotBlank() },
                )
            }
        }.getOrElse { err ->
            ApiResult(
                ok = false,
                status = 0,
                json = JSONObject(),
                errorCode = "NETWORK_UNAVAILABLE",
                errorMessage = "تعذر الاتصال بالخادم ($cleanBase): ${err.localizedMessage ?: "الشبكة غير متاحة"}",
            )
        }
    }

    fun connectWebSocket(
        baseUrl: String,
        accessToken: String,
        onEvent: (event: String, payload: JSONObject) -> Unit,
        onStateChanged: (connected: Boolean) -> Unit,
    ) {
        disconnectWebSocket()
        val wsBase = baseUrl.trim().trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val req = Request.Builder()
            .url("$wsBase/ws?token=$accessToken")
            .header("ngrok-skip-browser-warning", "true")
            .build()

        activeSocket = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                onStateChanged(true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val obj = JSONObject(text)
                    val ev = obj.optString("event")
                    val payload = obj.optJSONObject("payload") ?: JSONObject()
                    if (ev.isNotBlank()) onEvent(ev, payload)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                onStateChanged(false)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onStateChanged(false)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onStateChanged(false)
            }
        })
    }

    fun sendWsEvent(event: String, payload: JSONObject) {
        val msg = JSONObject().put("event", event).put("payload", payload).toString()
        activeSocket?.send(msg)
    }

    fun disconnectWebSocket() {
        activeSocket?.close(1000, "Client closed")
        activeSocket = null
    }
}
