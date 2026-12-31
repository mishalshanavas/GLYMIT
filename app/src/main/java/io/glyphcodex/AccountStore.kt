package io.glyphcodex

import java.util.UUID

internal const val LEGACY_ACCOUNT = "legacy"

internal data class AccountIndex(val ids: List<String>, val active: String?) {
    init {
        require(ids.distinct().size == ids.size)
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

// The dashboard serializes operations. A quota request always receives a store bound to one ID.
internal class AccountStore(private val files: AccountFiles) {
    private lateinit var index: AccountIndex
    private val profiles = mutableMapOf<String, Profile?>()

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

    fun open(): AccountsState {
        index = files.index()
        profiles.clear()
        for (id in index.ids) {
            // A damaged or inaccessible session must not lock out the other accounts.
            profiles[id] = runCatching { files.session(id).load()?.profile() }.getOrNull()
        }
        return state()
    }

    fun session(id: String): SessionStore {
        require(id in index.ids)
        return files.session(id)
    }

    fun select(id: String): AccountsState {
        require(id in index.ids)
        val next = index.copy(active = id)
        files.writeIndex(next)
        index = next
        return state()
    }

    fun add(session: Session): AccountsState {
        val profile = session.profile()
        val existing = index.ids.firstOrNull { profiles[it]?.matches(profile) == true }
        val id = existing ?: UUID.randomUUID().toString()
        val next = AccountIndex(if (existing == null) index.ids + id else index.ids, id)
        files.session(id).save(session)
        try {
            files.writeIndex(next)
        } catch (error: Exception) {
            if (existing == null) files.delete(id)
            throw error
        }
        index = next
        profiles[id] = profile
        return state()
    }

    fun remove(id: String): AccountsState {
        require(id in index.ids)
        val remaining = index.ids - id
        val next = AccountIndex(remaining, if (id == index.active) remaining.firstOrNull() else index.active)
        files.writeIndex(next)
        index = next
        profiles.remove(id)
        files.delete(id)
        return state()
    }
}
