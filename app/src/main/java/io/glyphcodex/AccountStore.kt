package io.glyphcodex

import java.util.UUID

internal const val LEGACY_ACCOUNT = "legacy"

internal data class AccountIndex(
    val ids: List<String>,
    val active: String?,
    val pendingDeletion: List<String> = emptyList()
) {
    init {
        require(ids.distinct().size == ids.size)
        require(pendingDeletion.distinct().size == pendingDeletion.size && pendingDeletion.none { it in ids })
        require(if (ids.isEmpty()) active == null else active in ids)
    }
}

internal interface AccountFiles {
    fun index(): AccountIndex
    fun writeIndex(index: AccountIndex)
    fun session(id: String): SessionStore
    fun delete(id: String)
}

internal data class Account(val id: String, val label: String, val unavailable: Boolean)
internal data class AccountsState(val accounts: List<Account> = emptyList(), val active: String? = null)
internal data class AccountRemoval(val state: AccountsState, val cleanupPending: Boolean)
internal class AccountMismatch : Exception()

// Keep file operations serialized while a quota request can remain in flight during account changes.
internal class AccountStore(private val files: AccountFiles) {
    private lateinit var index: AccountIndex
    private val profiles = mutableMapOf<String, Profile?>()
    private val sessionRevisions = mutableMapOf<String, Long>()

    private data class Profile(val account: String?, val user: String?, val email: String?) {
        fun matches(other: Profile): Boolean {
            if (account != other.account) return false
            if (user != null && other.user != null) return user == other.user
            return email != null && email.equals(other.email, ignoreCase = true)
        }
    }

    private fun Session.profile() = Profile(account, user, email)

    private fun state(): AccountsState {
        val accounts = index.ids.mapIndexed { number, id ->
            val profile = profiles[id]
            val email = profile?.email
            val label = when {
                email == null -> "Account ${number + 1}"
                profiles.values.count { it?.email == email } > 1 -> "$email · ${number + 1}"
                else -> email
            }
            Account(id, label, profile == null)
        }
        return AccountsState(accounts, index.active)
    }

    @Synchronized
    fun open(): AccountsState {
        index = files.index()
        retryCleanup()
        profiles.clear()
        for (id in index.ids) {
            // A damaged or inaccessible session must not lock out the other accounts.
            profiles[id] = runCatching { files.session(id).load()?.profile() }.getOrNull()
        }
        return state()
    }

    @Synchronized
    fun session(id: String): SessionStore {
        require(id in index.ids)
        val stored = files.session(id)
        val revision = sessionRevisions[id] ?: 0L
        return object : SessionStore {
            private fun available() = id in index.ids && revision == (sessionRevisions[id] ?: 0L)

            override fun load(): Session? = synchronized(this@AccountStore) {
                if (available()) stored.load() else null
            }

            override fun save(session: Session) = synchronized(this@AccountStore) {
                if (!available()) throw LoginRequired()
                stored.save(session)
            }
        }
    }

    @Synchronized
    fun select(id: String): AccountsState {
        require(id in index.ids)
        val next = index.copy(active = id)
        files.writeIndex(next)
        index = next
        return state()
    }

    @Synchronized
    fun add(session: Session, repair: String? = null): AccountsState {
        val profile = session.profile()
        val existing = index.ids.firstOrNull { profiles[it]?.matches(profile) == true }
        if (repair != null && profiles[repair]?.matches(profile) != true) throw AccountMismatch()
        val id = repair ?: existing ?: UUID.randomUUID().toString()
        val next = index.copy(ids = if (id in index.ids) index.ids else index.ids + id, active = id)
        files.session(id).save(session)
        sessionRevisions[id] = (sessionRevisions[id] ?: 0L) + 1
        try {
            files.writeIndex(next)
        } catch (error: Exception) {
            if (id !in index.ids) runCatching { files.delete(id) }
            throw error
        }
        index = next
        profiles[id] = profile
        return state()
    }

    @Synchronized
    fun remove(id: String): AccountsState =
        remove(id, index.ids.filter { profiles[it] != null }.toSet()).state

    @Synchronized
    fun remove(id: String, usable: Set<String>): AccountRemoval {
        require(id in index.ids)
        val remaining = index.ids - id
        val nextActive = if (id == index.active) remaining.firstOrNull { it in usable } ?: remaining.firstOrNull()
            else index.active
        val next = AccountIndex(remaining, nextActive, index.pendingDeletion + id)
        files.writeIndex(next)
        index = next
        profiles.remove(id)
        sessionRevisions.remove(id)
        retryCleanup()
        return AccountRemoval(state(), id in index.pendingDeletion)
    }

    private fun retryCleanup() {
        val pending = index.pendingDeletion.filter { runCatching { files.delete(it) }.isFailure }
        if (pending == index.pendingDeletion) return
        val next = index.copy(pendingDeletion = pending)
        if (runCatching { files.writeIndex(next) }.isSuccess) index = next
    }
}
