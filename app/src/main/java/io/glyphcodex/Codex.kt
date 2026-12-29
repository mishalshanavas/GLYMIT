package io.glyphcodex

import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

const val LOGIN_URL = "https://auth.openai.com/codex/device"
private const val DEVICE = "https://auth.openai.com/api/accounts/deviceauth"
private const val TOKEN = "https://auth.openai.com/oauth/token"
private const val USAGE = "https://chatgpt.com/backend-api/wham/usage"
// Public device-flow client identifier from openai/codex rust-v0.180.0.
private const val CLIENT = "app_EMoamEEZ73f0CkXaXp7hrann"

class HttpFailure(val status: Int, retrySeconds: Long? = null) : IOException() {
    val retryDelayMs = (retrySeconds ?: 300L).coerceIn(60L, 86_400L) * 1000L
}
class LoginRequired : IOException()
data class DeviceCode(val id: String, val code: String, val interval: Long)
data class Session(val access: String, val refresh: String, val account: String?)

interface SessionStore {
    fun load(): Session?
    fun save(session: Session)
    fun clear()
}

fun interface Transport {
    fun request(endpoint: String, body: String?, session: Session?): JSONObject
}

object Https : Transport {
    override fun request(endpoint: String, body: String?, session: Session?): JSONObject {
        val connection = URL(endpoint).openConnection() as HttpsURLConnection
        try {
            with(connection) {
                connectTimeout = 12_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "GLYMIT/${BuildConfig.VERSION_NAME} (Android)")
                if (session != null) {
                    require(endpoint == USAGE)
                    setRequestProperty("Authorization", "Bearer " + session.access)
                    session.account?.let { setRequestProperty("ChatGPT-Account-Id", it) }
                }
                if (body != null) {
                    requestMethod = "POST"
                    doOutput = true
                    val type = if (body.startsWith("{")) "application/json" else "application/x-www-form-urlencoded"
                    setRequestProperty("Content-Type", type)
                    val bytes = body.toByteArray()
                    setFixedLengthStreamingMode(bytes.size)
                    outputStream.use { it.write(bytes) }
                }
                if (responseCode !in 200..299) throw HttpFailure(responseCode,
                    getHeaderField("Retry-After")?.trim()?.toLongOrNull())
                return JSONObject(inputStream.bufferedReader().use { it.readText() })
            }
        } finally {
            connection.disconnect()
        }
    }
}

class Codex(private val store: SessionStore, private val http: Transport = Https) {
    fun start(): DeviceCode {
        val reply = http.request("$DEVICE/usercode", JSONObject().put("client_id", CLIENT).toString(), null)
        return DeviceCode(
            reply.getString("device_auth_id"),
            reply.optString("user_code").ifBlank { reply.getString("usercode") },
            reply.optLong("interval", 5).coerceAtLeast(2)
        )
    }

    fun poll(device: DeviceCode): Boolean {
        val request = JSONObject().put("device_auth_id", device.id).put("user_code", device.code)
        val grant = try {
            http.request("$DEVICE/token", request.toString(), null)
        } catch (e: HttpFailure) {
            if (e.status == 403 || e.status == 404) return false
            throw e
        }
        val form = mapOf(
            "grant_type" to "authorization_code",
            "client_id" to CLIENT,
            "code" to grant.getString("authorization_code"),
            "redirect_uri" to "https://auth.openai.com/deviceauth/callback",
            "code_verifier" to grant.getString("code_verifier")
        ).entries.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        persist(http.request(TOKEN, form, null), null)
        return true
    }

    private fun persist(data: JSONObject, previous: Session?): Session {
        // The account claim only selects a workspace. The server authenticates the request.
        val account = runCatching {
            val payload = data.getString("id_token").split('.')[1]
            JSONObject(String(Base64.getUrlDecoder().decode(payload)))
                .getJSONObject("https://api.openai.com/auth").getString("chatgpt_account_id")
        }.getOrNull() ?: previous?.account
        return Session(
            data.getString("access_token"),
            data.optString("refresh_token").ifBlank { previous?.refresh.orEmpty() },
            account
        ).also(store::save)
    }

    fun read(): Reading {
        val old = store.load() ?: throw LoginRequired()
        val payload = try {
            http.request(USAGE, null, old)
        } catch (e: HttpFailure) {
            if (e.status != 401) throw e
            if (old.refresh.isBlank()) throw LoginRequired()
            val body = JSONObject().put("client_id", CLIENT).put("grant_type", "refresh_token")
                .put("refresh_token", old.refresh)
            val token = try {
                http.request(TOKEN, body.toString(), null)
            } catch (expired: HttpFailure) {
                if (expired.status in listOf(400, 401)) throw LoginRequired()
                throw expired
            }
            val renewed = persist(token, old)
            try {
                http.request(USAGE, null, renewed)
            } catch (retry: HttpFailure) {
                if (retry.status == 401) throw LoginRequired()
                throw retry
            }
        }
        return Reading.parse(payload, System.currentTimeMillis() / 1000)
    }
}
