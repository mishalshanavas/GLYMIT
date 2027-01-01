package io.glyphcodex

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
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

private suspend fun downloadUpdate(
    context: Context, release: AppRelease, onProgress: (Int) -> Unit
): File =
    withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val temporary = File.createTempFile("download-", ".apk", context.cacheDir)
        try {
            downloadFrom(release.apkUrl) { connection ->
                connection.inputStream.use { source ->
                    temporary.outputStream().use { target ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var size = 0L
                        var previousProgress = -1
                        while (true) {
                            ensureActive()
                            val count = source.read(buffer)
                            if (count == -1) break
                            size += count
                            if (size > release.size) throw IOException("Unexpected APK size")
                            target.write(buffer, 0, count)
                            val progress = (size.toDouble() / release.size * 100).toInt()
                            if (progress != previousProgress) {
                                onProgress(progress)
                                previousProgress = progress
                            }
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

internal class AppUpdateState(private val context: Context) {
    private val scope = MainScope()
    private var downloadJob: Job? = null
    private var downloaded by mutableStateOf<File?>(null)
    var progress by mutableStateOf<Int?>(null)
        private set
    val readyToInstall get() = downloaded != null
    var status by mutableStateOf<String?>(null)
        private set
    var release by mutableStateOf<AppRelease?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var startupPrompt by mutableStateOf(false)
        private set

    fun startCheck(automatic: Boolean = false) {
        scope.launch { check(automatic) }
    }

    private suspend fun check(automatic: Boolean) {
        if (checking || progress != null || (automatic && release != null)) return
        checking = true
        status = "Checking GitHub Releases…"
        try {
            val update = withContext(Dispatchers.IO) { latestUpdate() }
            if (release != update) downloaded = null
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

    fun download() {
        val update = release ?: return
        if (checking || progress != null || downloaded != null) return
        progress = 0
        status = null
        downloadJob = scope.launch {
            try {
                downloaded = downloadUpdate(context, update) { progress = it }
                status = "GLYMIT ${update.version} is ready to install."
            } catch (error: CancellationException) {
                status = "Download canceled."
                throw error
            } catch (_: Exception) {
                status = "Could not download the update. Try again."
            } finally {
                progress = null
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    fun install(activity: Context) {
        val apk = downloaded ?: return
        if (!apk.exists()) {
            downloaded = null
            status = "Download the update again to install it."
            return
        }
        try {
            if (!activity.packageManager.canRequestPackageInstalls()) {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    "package:${activity.packageName}".toUri()))
                status = "Allow GLYMIT to install apps, then return and tap Install update."
                return
            }
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", apk)
            activity.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            status = "Confirm the update in Android’s installer."
        } catch (_: Exception) {
            status = "Could not open the installer. Try again."
        }
    }

    fun dismissPrompt() {
        startupPrompt = false
    }
}

@Composable
internal fun AppUpdates(updates: AppUpdateState) {
    val context = LocalContext.current
    val progress = updates.progress
    val message = progress?.let { "Downloading update · $it%" } ?: updates.status
    ListItem(
        headlineContent = { Text("App version ${BuildConfig.VERSION_NAME}") },
        supportingContent = message?.let { { Text(it) } },
        leadingContent = { SettingIcon(Icons.Default.Info) },
        colors = settingsRowColors()
    )
    val ready = progress == null && !updates.checking
    SettingsDivider()
    SettingsAction("Check for updates", Icons.Default.Refresh, enabled = ready) {
        updates.startCheck()
    }
    if (updates.release != null) {
        SettingsDivider()
        when {
            progress != null -> SettingsAction("Cancel download", Icons.Default.Close, onClick = updates::cancelDownload)
            updates.readyToInstall -> SettingsAction("Install update", Icons.Default.KeyboardArrowDown, enabled = ready) {
                updates.install(context)
            }
            else -> SettingsAction("Download update", Icons.Default.KeyboardArrowDown, enabled = ready, onClick = updates::download)
        }
    }
}
