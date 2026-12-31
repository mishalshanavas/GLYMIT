package io.glyphcodex

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class CodexTest {
    private val store = object : SessionStore {
        var saved: Session? = null
        override fun load() = saved
        override fun save(session: Session) { saved = session }
    }

    @Test fun deviceLoginAndRead() {
        var calls = 0
        val api = Codex { url, body, session ->
            when (calls++) {
                0 -> {
                    assertTrue(url.endsWith("/usercode"))
                    JSONObject("""{"device_auth_id":"d","user_code":"ABCD-EFGH","interval":"4"}""")
                }
                1 -> throw HttpFailure(403)
                2 -> {
                    assertEquals("ABCD-EFGH", JSONObject(body!!).getString("user_code"))
                    JSONObject("""{"authorization_code":"a+b","code_verifier":"c"}""")
                }
                3 -> {
                    assertTrue(body!!.contains("code=a%2Bb"))
                    assertTrue(body.contains("code_verifier=c"))
                    JSONObject("""{"access_token":"a","refresh_token":"r"}""")
                }
                else -> {
                    assertEquals("a", session!!.access)
                    assertNull(body)
                    JSONObject("""{"rate_limit":{"primary_window":{"limit_window_seconds":18000,"used_percent":50}}}""")
                }
            }
        }
        val code = api.start()
        assertEquals("ABCD-EFGH", code.code)
        assertEquals(4L, code.interval)
        assertNull(api.poll(code))
        store.save(api.poll(code)!!)
        assertEquals(10, api.read(store).windows.single().lights(20))
        assertEquals(5, calls)
    }

    @Test fun rotatesBeforeRetry() {
        store.save(Session("expired", "refresh", "workspace"))
        val api = Codex { _, body, session ->
            when (session?.access) {
                "expired" -> throw HttpFailure(401)
                null -> {
                    assertEquals("refresh", JSONObject(body!!).getString("refresh_token"))
                    JSONObject("""{"access_token":"new","refresh_token":"next"}""")
                }
                else -> {
                    assertEquals("new", session.access)
                    assertEquals("workspace", session.account)
                    assertEquals("next", store.load()!!.refresh)
                    JSONObject()
                }
            }
        }
        api.read(store)
    }

    @Test(expected = LoginRequired::class)
    fun missingLoginNeverMakesARequest() {
        Codex { _, _, _ -> error("Unexpected request") }.read(store)
    }

    @Test fun networkErrorsDontRotateTokens() {
        store.save(Session("a", "r", null))
        var calls = 0
        val api = Codex { _, _, _ -> calls++; throw HttpFailure(429) }
        assertThrows(HttpFailure::class.java) { api.read(store) }
        assertEquals(1, calls)
    }

    @Test fun rejectedRenewalRequiresSignIn() {
        for (status in listOf(400, 401, 200)) {
            store.save(Session("expired", "r", null))
            var calls = 0
            val api = Codex { _, _, session ->
                calls++
                if (session != null) throw HttpFailure(401)
                if (status != 200) throw HttpFailure(status)
                JSONObject("""{"access_token":"rejected"}""")
            }
            assertThrows(LoginRequired::class.java) { api.read(store) }
            assertEquals(if (status == 200) 3 else 2, calls)
        }
    }

    @Test fun recoversIdentityFromAccessTokenAndPreservesItOnRotation() {
        val claims = """{
            "https://api.openai.com/auth":{"chatgpt_account_id":"team","chatgpt_user_id":"member"},
            "https://api.openai.com/profile":{"email":"member@example.com"}
        }"""
        val token = "header.${Base64.getUrlEncoder().encodeToString(claims.toByteArray())}.signature"
        val original = sessionFrom(JSONObject().put("access_token", token).put("refresh_token", "r"))
        assertEquals(Session(token, "r", "team", "member", "member@example.com"), original)
        val rotated = sessionFrom(JSONObject().put("access_token", "rotated"), original)
        assertEquals(original.copy(access = "rotated"), rotated)
    }

    @Test fun rejectsRenewalForADifferentWorkspaceBeforeSaving() {
        val original = Session("expired", "r", "personal", "member")
        store.save(original)
        val claims = """{"https://api.openai.com/auth":{"chatgpt_account_id":"team"}}"""
        val token = "header.${Base64.getUrlEncoder().encodeToString(claims.toByteArray())}.signature"
        val api = Codex { _, _, session ->
            if (session != null) throw HttpFailure(401)
            JSONObject().put("access_token", token)
        }
        assertThrows(LoginRequired::class.java) { api.read(store) }
        assertEquals(original, store.load())
    }

    @Test fun rateLimitUsesBoundedRetryDelay() {
        assertEquals(300_000L, HttpFailure(429).retryDelayMs)
        assertEquals(60_000L, HttpFailure(429, 0).retryDelayMs)
        assertEquals(600_000L, HttpFailure(429, 600).retryDelayMs)
        assertEquals(86_400_000L, HttpFailure(429, Long.MAX_VALUE).retryDelayMs)
    }
}
