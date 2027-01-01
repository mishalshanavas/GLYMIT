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
data class DeviceCode(val id: String, val code: String, val interval: Long, val lifetimeSeconds: Long = 900)
data class Session(
    val access: String,
    val refresh: String,
    val account: String?,
    val user: String? = null,
    val email: String? = null
) {
    override fun toString() = "Session(redacted)"
}

interface SessionStore {
    fun load(): Session?
    fun save(session: Session)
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

class Codex(private val http: Transport = Https) {
    fun start(): DeviceCode {
        val reply = http.request("$DEVICE/usercode", JSONObject().put("client_id", CLIENT).toString(), null)
        return DeviceCode(
            reply.getString("device_auth_id"),
            reply.optString("user_code").ifBlank { reply.getString("usercode") },
            reply.optLong("interval", 5).coerceIn(2, 900),
            reply.optLong("expires_in", 900).coerceIn(1, 86_400)
        )
    }

    fun poll(device: DeviceCode): Session? {
        val request = JSONObject().put("device_auth_id", device.id).put("user_code", device.code)
        val grant = try {
            http.request("$DEVICE/token", request.toString(), null)
        } catch (e: HttpFailure) {
            if (e.status == 403 || e.status == 404) return null
            throw e
        }
        val form = mapOf(
            "grant_type" to "authorization_code",
            "client_id" to CLIENT,
            "code" to grant.getString("authorization_code"),
            "redirect_uri" to "https://auth.openai.com/deviceauth/callback",
            "code_verifier" to grant.getString("code_verifier")
        ).entries.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        return sessionFrom(http.request(TOKEN, form, null))
    }

    fun read(store: SessionStore): Reading {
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
            val renewed = sessionFrom(token, old)
            if ((old.account != null && renewed.account != old.account) ||
                (old.user != null && renewed.user != old.user)) throw LoginRequired()
            store.save(renewed)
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

private fun claims(token: String): JSONObject? = runCatching {
    val payload = token.split('.')[1]
    JSONObject(String(Base64.getUrlDecoder().decode(payload), Charsets.UTF_8))
}.getOrNull()

private fun JSONObject?.claim(key: String) = this?.optString(key, "")?.takeIf { it.isNotBlank() }

// Claims identify the local profile and workspace. The server authenticates every request.
internal fun sessionFrom(data: JSONObject, previous: Session? = null): Session {
    val access = data.getString("access_token")
    val id = claims(data.optString("id_token"))
    val bearer = claims(access)
    val auth = "https://api.openai.com/auth"
    val identity = id?.optJSONObject(auth)
    val fallback = bearer?.optJSONObject(auth)
    val user = identity.claim("chatgpt_user_id") ?: fallback.claim("chatgpt_user_id")
        ?: identity.claim("user_id") ?: fallback.claim("user_id")
    val email = id.claim("email") ?: bearer?.optJSONObject("https://api.openai.com/profile").claim("email")
    return Session(
        access,
        data.optString("refresh_token").ifBlank { previous?.refresh.orEmpty() },
        identity.claim("chatgpt_account_id") ?: fallback.claim("chatgpt_account_id") ?: previous?.account,
        user ?: previous?.user,
        email ?: previous?.email
    )
}
