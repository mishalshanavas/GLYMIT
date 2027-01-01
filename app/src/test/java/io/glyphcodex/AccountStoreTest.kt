package io.glyphcodex

import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountStoreTest {
    private val files = object : AccountFiles {
        var saved = AccountIndex(emptyList(), null)
        val sessions = mutableMapOf<String, Session>()
        var failWrite = false
        var failDelete = false

        override fun index() = saved
        override fun writeIndex(index: AccountIndex) {
            if (failWrite) throw IOException("Write failed")
            saved = index
        }

        override fun session(id: String) = object : SessionStore {
            override fun load() = sessions[id]
            override fun save(session: Session) { sessions[id] = session }
        }

        override fun delete(id: String) {
            if (failDelete) throw IOException("Delete failed")
            sessions.remove(id)
        }
    }

    private val personal = Session("personal", "p-refresh", "home", "user", "me@example.com")
    private val work = Session("work", "w-refresh", "team", "user", "me@example.com")
    private val store = AccountStore(files).apply { open() }

    @Test fun legacySessionSurvivesAddingAndSwitchingAccounts() {
        files.saved = AccountIndex(listOf(LEGACY_ACCOUNT), LEGACY_ACCOUNT)
        files.sessions[LEGACY_ACCOUNT] = personal
        assertEquals(LEGACY_ACCOUNT, store.open().active)
        val added = store.add(work)
        val workId = added.active!!
        assertEquals(2, added.accounts.map { it.label }.distinct().size)
        assertEquals(work, store.session(workId).load())
        assertEquals(personal, store.session(LEGACY_ACCOUNT).load())
        store.select(LEGACY_ACCOUNT)
        val restarted = AccountStore(files)
        assertEquals(LEGACY_ACCOUNT, restarted.open().active)
        assertEquals(work, restarted.session(workId).load())
        assertEquals(workId, restarted.remove(LEGACY_ACCOUNT).active)
        assertEquals(setOf(workId), files.sessions.keys)
        assertNull(restarted.remove(workId).active)
        assertTrue(files.sessions.isEmpty())
    }

    @Test fun signingInAgainReusesOnlyTheMatchingUserAndWorkspace() {
        val id = store.add(personal).active!!
        val teammate = work.copy(user = "colleague", email = "other@example.com")
        val teamId = store.add(teammate).active!!
        store.add(work)
        val renewed = personal.copy(access = "new", refresh = "new-refresh")
        val updated = store.add(renewed)
        assertEquals(3, updated.accounts.size)
        assertEquals(id, updated.active)
        assertEquals(renewed, store.session(id).load())
        assertEquals(teammate, store.session(teamId).load())
        assertEquals(id, store.remove(teamId).active)
    }

    @Test fun renewalWritesOnlyToTheStoreBoundToTheOriginalRequest() {
        val first = store.add(personal).active!!
        val request = store.session(first)
        val second = store.add(work).active!!
        val api = Codex { _, _, session ->
            when (session?.access) {
                "personal" -> throw HttpFailure(401)
                null -> JSONObject("""{"access_token":"renewed","refresh_token":"rotated"}""")
                else -> JSONObject()
            }
        }
        api.read(request)
        assertEquals("rotated", store.session(first).load()!!.refresh)
        assertEquals(work, store.session(second).load())
        assertEquals(second, files.saved.active)
    }

    @Test fun missingSessionLeavesOtherAccountsAccessible() {
        val first = store.add(personal).active!!
        val second = store.add(work).active!!
        files.sessions.remove(second)
        val loaded = store.open()
        assertTrue(loaded.accounts.single { it.id == second }.unavailable)
        assertEquals(first, store.select(first).active)
        assertEquals(personal, store.session(first).load())
    }

    @Test fun signOutSelectsTheUsableSessionAndRetriesCommittedCleanup() {
        val unavailable = store.add(personal.copy(account = "unavailable")).active!!
        val usable = store.add(work).active!!
        val signedOut = store.add(personal).active!!
        files.sessions.remove(unavailable)
        store.open()
        val inFlight = store.session(signedOut)
        files.failDelete = true

        val result = store.remove(signedOut, setOf(usable))
        assertEquals(usable, result.state.active)
        assertTrue(result.cleanupPending)
        assertEquals(listOf(signedOut), files.saved.pendingDeletion)
        assertThrows(LoginRequired::class.java) { inFlight.save(personal) }

        files.failDelete = false
        val reloaded = AccountStore(files).open()
        assertEquals(usable, reloaded.active)
        assertFalse(files.sessions.containsKey(signedOut))
        assertTrue(files.saved.pendingDeletion.isEmpty())
    }

    @Test fun repairRejectsAnotherAccountAndPreventsLateRenewalFromOverwritingTheRepair() {
        val id = store.add(personal).active!!
        val inFlight = store.session(id)
        assertThrows(AccountMismatch::class.java) { store.add(work, repair = id) }
        assertEquals(mapOf(id to personal), files.sessions)

        val repaired = personal.copy(access = "repaired")
        assertEquals(id, store.add(repaired, repair = id).active)
        assertThrows(LoginRequired::class.java) { inFlight.save(personal.copy(access = "late")) }
        assertEquals(repaired, files.sessions[id])
    }

    @Test fun failedIndexWriteKeepsThePriorAccountAndDiscardsTheNewSession() {
        val id = store.add(personal).active!!
        files.failWrite = true
        assertThrows(IOException::class.java) { store.add(work) }
        assertEquals(id, store.open().active)
        assertEquals(mapOf(id to personal), files.sessions)
    }
}
