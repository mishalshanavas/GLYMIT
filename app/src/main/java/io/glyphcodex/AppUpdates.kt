package io.glyphcodex

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val REPOSITORY = "mishalshanavas/GLYMIT"
private const val APK_NAME = "GLYMIT.apk"
private val versionPattern = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")

internal fun isNewerRelease(candidate: String, installed: String): Boolean {
    require(versionPattern.matches(candidate) && versionPattern.matches(installed))
    val installedParts = installed.split('.').map(String::toInt)
    for ((index, part) in candidate.split('.').map(String::toInt).withIndex()) {
        if (part != installedParts[index]) return part > installedParts[index]
    }
    return false
}

internal data class AppRelease(val version: String, val size: Long) {
    val apkUrl = "https://github.com/$REPOSITORY/releases/download/v$version/$APK_NAME"
}

private fun latestUpdate(): AppRelease? =
    downloadFrom("https://api.github.com/repos/$REPOSITORY/releases/latest") { connection ->
        val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val tag = release.getString("tag_name")
        require(tag.startsWith("v"))
        val version = tag.removePrefix("v")
        if (!isNewerRelease(version, BuildConfig.VERSION_NAME)) return@downloadFrom null
        val assets = release.getJSONArray("assets")
        for (index in 0 until assets.length()) {
            val asset = assets.getJSONObject(index)
            if (asset.getString("name") == APK_NAME && asset.getString("state") == "uploaded") {
                val size = asset.getLong("size")
                require(size > 0)
                return@downloadFrom AppRelease(version, size)
            }
        }
        throw IOException("Release APK is unavailable")
    }

private fun <T> downloadFrom(url: String, read: (HttpsURLConnection) -> T): T {
    val connection = URL(url).openConnection() as HttpsURLConnection
    connection.connectTimeout = 15_000
    connection.readTimeout = 30_000
    try {
        if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
        return read(connection)
    } finally {
        connection.disconnect()
    }
}

private suspend fun downloadUpdate(context: Context, release: AppRelease): File =
    withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val temporary = File.createTempFile("download-", ".apk", context.cacheDir)
        try {
            downloadFrom(release.apkUrl) { connection ->
                connection.inputStream.use { source ->
                    temporary.outputStream().use { target ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var size = 0L
                        while (true) {
                            ensureActive()
                            val count = source.read(buffer)
                            if (count == -1) break
                            size += count
                            if (size > release.size) throw IOException("Unexpected APK size")
                            target.write(buffer, 0, count)
                        }
                        if (size != release.size) throw IOException("Incomplete APK")
                    }
                }
            }
            val archive = context.packageManager.getPackageArchiveInfo(
                temporary.path, PackageManager.PackageInfoFlags.of(0)
            )
            if (archive == null || archive.packageName != context.packageName ||
                archive.versionName != release.version || archive.longVersionCode <= BuildConfig.VERSION_CODE
            ) {
                throw IOException("Invalid update APK")
            }
            ensureActive()
            val apk = File(directory, APK_NAME)
            if (!temporary.renameTo(apk)) throw IOException("Could not save APK")
            apk
        } finally {
            temporary.delete()
        }
    }

internal class AppUpdateState {
    var status by mutableStateOf<String?>(null)
        private set
    var release by mutableStateOf<AppRelease?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var startupPrompt by mutableStateOf(false)
        private set

    suspend fun check(automatic: Boolean = false) {
        if (checking || (automatic && release != null)) return
        checking = true
        release = null
        status = "Checking GitHub Releases…"
        try {
            val update = withContext(Dispatchers.IO) { latestUpdate() }
            release = update
            status = if (update == null) "GLYMIT is up to date." else "GLYMIT ${update.version} is available."
            startupPrompt = automatic && update != null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            status = if (automatic) null else "Couldn’t check for updates. Try again."
        } finally {
            checking = false
        }
    }

    fun dismissPrompt() {
        startupPrompt = false
    }
}

@Composable
internal fun AppUpdates(updates: AppUpdateState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun install(update: AppRelease) {
        busy = true
        status = "Downloading GLYMIT ${update.version}…"
        scope.launch {
            try {
                val apk = downloadUpdate(context.applicationContext, update)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
                context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
                status = "Confirm the update in Android’s installer."
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                status = "Couldn’t download or open the update. Try again."
            } finally {
                busy = false
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val update = updates.release
        if (update == null) {
            busy = false
            return@rememberLauncherForActivityResult
        }
        if (context.packageManager.canRequestPackageInstalls()) {
            install(update)
        } else {
            status = "Allow GLYMIT to install apps to continue."
            busy = false
        }
    }

    ListItem(
        headlineContent = { Text("App version ${BuildConfig.VERSION_NAME}") },
        supportingContent = (status ?: updates.status)?.let { message -> { Text(message) } },
        leadingContent = { SettingIcon(Icons.Default.Info) },
        colors = settingsRowColors()
    )
    val ready = !busy && !updates.checking
    SettingsDivider()
    SettingsAction("Check for updates", Icons.Default.Refresh, enabled = ready) {
        status = null
        scope.launch { updates.check() }
    }
    updates.release?.let { update ->
        SettingsDivider()
        SettingsAction("Download and install", Icons.Default.KeyboardArrowDown, enabled = ready) {
            if (context.packageManager.canRequestPackageInstalls()) {
                install(update)
            } else {
                busy = true
                try {
                    permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
                } catch (_: Exception) {
                    status = "Couldn’t open Android’s install permission settings."
                    busy = false
                }
            }
        }
    }
}
