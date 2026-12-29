package io.glyphcodex

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CodexTest {
    private val store = object : SessionStore {
        var saved: Session? = null
        override fun load() = saved
        override fun save(session: Session) { saved = session }
        override fun clear() { saved = null }
    }

    @Test fun deviceLoginAndRead() {
        var calls = 0
        val api = Codex(store) { url, body, session ->
            when (calls++) {
                0 -> {
                    assertTrue(url.endsWith("/usercode"))
                    JSONObject("""{"device_auth_id":"d","user_code":"ABC","interval":"4"}""")
                }
                1 -> throw HttpFailure(403)
                2 -> {
                    assertEquals("ABC", JSONObject(body!!).getString("user_code"))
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
        assertEquals(4L, code.interval)
        assertFalse(api.poll(code))
        assertTrue(api.poll(code))
        assertEquals(10, api.read().windows.single().lights(20))
        assertEquals(5, calls)
    }

    @Test fun rotatesBeforeRetry() {
        store.save(Session("expired", "refresh", "workspace"))
        val api = Codex(store) { _, body, session ->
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
        api.read()
    }

    @Test(expected = LoginRequired::class)
    fun missingLoginNeverMakesARequest() {
        Codex(store) { _, _, _ -> error("Unexpected request") }.read()
    }

    @Test fun networkErrorsDontRotateTokens() {
        store.save(Session("a", "r", null))
        var calls = 0
        val api = Codex(store) { _, _, _ -> calls++; throw HttpFailure(429) }
        assertThrows(HttpFailure::class.java) { api.read() }
        assertEquals(1, calls)
    }

    @Test fun rejectedRenewalRequiresSignIn() {
        for (status in listOf(400, 401, 200)) {
            store.save(Session("expired", "r", null))
            var calls = 0
            val api = Codex(store) { _, _, session ->
                calls++
                if (session != null) throw HttpFailure(401)
                if (status != 200) throw HttpFailure(status)
                JSONObject("""{"access_token":"rejected"}""")
            }
            assertThrows(LoginRequired::class.java) { api.read() }
            assertEquals(if (status == 200) 3 else 2, calls)
        }
    }

    @Test fun rateLimitUsesBoundedRetryDelay() {
        assertEquals(300_000L, HttpFailure(429).retryDelayMs)
        assertEquals(60_000L, HttpFailure(429, 0).retryDelayMs)
        assertEquals(600_000L, HttpFailure(429, 600).retryDelayMs)
        assertEquals(86_400_000L, HttpFailure(429, Long.MAX_VALUE).retryDelayMs)
    }
}
