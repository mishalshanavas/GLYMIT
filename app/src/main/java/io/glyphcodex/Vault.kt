package io.glyphcodex

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

class Vault(context: Context) : SessionStore {
    private val file = AtomicFile(context.noBackupFilesDir.resolve("session"))
    private val alias = "glyphcodex.session"
    private val keys by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    fun exists() = file.baseFile.exists()

    private fun key(): SecretKey {
        (keys.getKey(alias, null) as? SecretKey)?.let { return it }
        val params = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply { init(params) }.generateKey()
    }

    override fun load(): Session? {
        if (!exists()) return null
        val data = file.readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        val json = JSONObject(String(cipher.doFinal(data, 12, data.size - 12)))
        return Session(json.getString("access"), json.getString("refresh"), json.optString("account").ifBlank { null })
    }

    override fun save(session: Session) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val json = JSONObject().put("access", session.access).put("refresh", session.refresh)
            .put("account", session.account)
        val data = cipher.iv + cipher.doFinal(json.toString().toByteArray())
        val out = file.startWrite()
        try {
            out.write(data)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    override fun clear() {
        file.delete()
        keys.deleteEntry(alias)
    }
}
