package io.glyphcodex

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

internal class Vault(context: Context) : AccountFiles {
    private val directory = context.noBackupFilesDir
    private val catalog = AtomicFile(directory.resolve("accounts"))
    private val keys by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    // Only opaque local IDs are indexed. The original file and key remain usable in place.
    override fun index(): AccountIndex {
        if (!catalog.baseFile.exists()) {
            return if (file(LEGACY_ACCOUNT).baseFile.exists()) {
                AccountIndex(listOf(LEGACY_ACCOUNT), LEGACY_ACCOUNT)
            } else AccountIndex(emptyList(), null)
        }
        val json = JSONObject(String(catalog.readFully(), Charsets.UTF_8))
        val entries = json.getJSONArray("ids")
        val ids = List(entries.length()) { entries.getString(it) }
        val deleted = json.optJSONArray("pendingDeletion")
        val pending = if (deleted == null) emptyList() else List(deleted.length()) { deleted.getString(it) }
        require((ids + pending).all { it == LEGACY_ACCOUNT || UUID.fromString(it).toString() == it })
        return AccountIndex(ids, json.optString("active").ifBlank { null }, pending)
    }

    override fun writeIndex(index: AccountIndex) {
        val json = JSONObject().put("ids", JSONArray(index.ids)).put("active", index.active)
            .put("pendingDeletion", JSONArray(index.pendingDeletion))
        catalog.write(json.toString().toByteArray())
    }

    private fun file(id: String) = AtomicFile(directory.resolve(if (id == LEGACY_ACCOUNT) "session" else "session-$id"))
    private fun alias(id: String) = if (id == LEGACY_ACCOUNT) "glyphcodex.session" else "glyphcodex.session.$id"

    private fun key(id: String): SecretKey {
        val alias = alias(id)
        (keys.getKey(alias, null) as? SecretKey)?.let { return it }
        val params = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply { init(params) }.generateKey()
    }

    override fun session(id: String): SessionStore = object : SessionStore {
        private val file = file(id)

        override fun load(): Session? {
            if (!file.baseFile.exists()) return null
            val data = file.readFully()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(id), GCMParameterSpec(128, data, 0, 12))
            val json = JSONObject(String(cipher.doFinal(data, 12, data.size - 12), Charsets.UTF_8))
            val saved = Session(
                json.getString("access"), json.getString("refresh"), json.optString("account").ifBlank { null },
                json.optString("user").ifBlank { null }, json.optString("email").ifBlank { null }
            )
            if (saved.user != null || saved.email != null) return saved
            // Older sessions saved only tokens and the workspace. Recover display claims locally.
            return sessionFrom(JSONObject().put("access_token", saved.access), saved)
        }

        override fun save(session: Session) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(id))
            val json = JSONObject().put("access", session.access).put("refresh", session.refresh)
                .put("account", session.account).put("user", session.user).put("email", session.email)
            file.write(cipher.iv + cipher.doFinal(json.toString().toByteArray()))
        }
    }

    override fun delete(id: String) {
        keys.deleteEntry(alias(id))
        val session = file(id)
        session.delete()
        check(!session.baseFile.exists()) { "Could not remove saved session" }
    }

    private fun AtomicFile.write(data: ByteArray) {
        val out = startWrite()
        try {
            out.write(data)
            finishWrite(out)
        } catch (error: Exception) {
            failWrite(out)
            throw error
        }
    }
}
