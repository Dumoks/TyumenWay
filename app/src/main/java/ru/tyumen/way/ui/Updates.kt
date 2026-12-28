package ru.tyumen.way.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import java.io.File
import java.io.Serializable
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import ru.tyumen.way.BuildConfig
import ru.tyumen.way.data.network.NetworkMonitor

private val client by lazy {
    OkHttpClient.Builder().callTimeout(3, TimeUnit.MINUTES).followSslRedirects(false).build()
}

internal fun shouldCheck(lastCheck: Long, now: Long, manual: Boolean, online: Boolean): Boolean =
    online && (manual || lastCheck == 0L || now < lastCheck || now - lastCheck >= TimeUnit.DAYS.toMillis(1))

internal fun newerVersion(tag: String, installed: String): Boolean {
    fun parts(value: String) = value.removePrefix("v").split('.').map {
        if (it.all(Char::isDigit)) it.toIntOrNull() ?: -1 else -1
    }
    val remote = parts(tag)
    val local = parts(installed.substringBefore('-'))
    if (remote.size != 3 || local.size != 3 || (remote + local).any { it < 0 }) return false
    val change = remote.indices.firstOrNull { remote[it] != local[it] } ?: return false
    return remote[change] > local[change]
}

internal fun apkName(version: String, abis: List<String>, assets: Set<String>): String? {
    val arch = when {
        "arm64-v8a" in abis -> "arm64"
        "armeabi-v7a" in abis -> "armv7"
        else -> "universal"
    }
    return listOf(arch, "universal").map { "TyumenWay-v$version-$it-release.apk" }.firstOrNull { it in assets }
}

internal data class Release(val tag: String, val notes: String, val url: String, val size: Long) : Serializable

private fun latest(): Release? {
    val request = Request.Builder().url("https://api.github.com/repos/Dumoks/TyumenWay/releases/latest").build()
    val json = client.newCall(request).execute().use {
        check(it.isSuccessful)
        JSONObject(it.body.string())
    }
    return parseRelease(json, BuildConfig.VERSION_NAME, Build.SUPPORTED_ABIS.toList())
}

internal fun parseRelease(json: JSONObject, installed: String, abis: List<String>): Release? {
    val tag = json.getString("tag_name")
    if (json.optBoolean("draft") || json.optBoolean("prerelease") || !newerVersion(tag, installed)) return null
    val assets = json.getJSONArray("assets")
    val files = (0 until assets.length()).map { assets.getJSONObject(it) }.associateBy { it.getString("name") }
    val name = requireNotNull(apkName(tag.removePrefix("v"), abis, files.keys))
    val asset = files.getValue(name)
    val url = asset.getString("browser_download_url")
    require(url == "https://github.com/Dumoks/TyumenWay/releases/download/$tag/$name")
    val size = asset.getLong("size")
    require(size > 0)
    val notes = if (json.isNull("body")) "" else json.optString("body").trim()
    return Release(tag, notes.ifBlank { "Доступна новая версия TyumenWay." }, url, size)
}

private suspend fun Release.download(context: Context, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
    val folder = File(context.cacheDir, "updates").apply { mkdirs() }
    val apk = File(folder, "update.apk")
    val temp = File.createTempFile("update", ".apk", context.cacheDir)
    try {
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            check(response.isSuccessful)
            response.body.byteStream().use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= size)
                        output.write(buffer, 0, count)
                        progress(total.toFloat() / size)
                    }
                    check(total == size)
                }
            }
        }
        ensureActive()
        verifyApk(context, temp)
        check(temp.renameTo(apk))
        apk
    } finally {
        temp.delete()
    }
}

// GET_SIGNATURES works from API 26 and reports the original signer after a key rotation.
@Suppress("DEPRECATION")
private fun Release.verifyApk(context: Context, apk: File) {
    val manager = context.packageManager
    val current = manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
    val info = checkNotNull(manager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES))
    check(info.packageName == current.packageName && info.versionName == tag.removePrefix("v"))
    check(PackageInfoCompat.getLongVersionCode(info) > PackageInfoCompat.getLongVersionCode(current))
    val signers = current.signatures.orEmpty().toSet()
    check(signers.isNotEmpty() && info.signatures.orEmpty().toSet() == signers)
}

private fun install(context: Context, apk: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
    context.startActivity(Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpdateSheet(travel: TravelPreferences) {
    val context = LocalContext.current
    var release by rememberSaveable { mutableStateOf<Release?>(null) }
    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    LaunchedEffect(travel.check) {
        val manual = travel.check != 0
        val now = System.currentTimeMillis()
        val online = NetworkMonitor(context).isCurrentlyOnline()
        if (!shouldCheck(travel.prefs.getLong("checked", 0), now, manual, online)) {
            if (manual && !online) message("Нет подключения к интернету")
            return@LaunchedEffect
        }
        travel.prefs.edit { putLong("checked", now) }
        try {
            release = withContext(Dispatchers.IO) { latest() }
            if (manual && release == null) message("Установлена последняя версия")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (manual) message("Не удалось проверить обновления")
        }
    }
    val update = release ?: return
    if (travel.asking) return
    val scope = rememberCoroutineScope()
    var progress by remember(update) { mutableStateOf<Float?>(null) }
    var ready by rememberSaveable(update) { mutableStateOf<File?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val apk = ready ?: return@rememberLauncherForActivityResult
        if (context.packageManager.canRequestPackageInstalls()) {
            try {
                install(context, apk)
            } catch (_: Exception) {
                message("Не удалось открыть установщик Android")
            }
        }
    }
    ModalBottomSheet(onDismissRequest = { release = null }) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("TyumenWay ${update.tag}", style = MaterialTheme.typography.headlineSmall)
            Text(update.notes, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
            progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
            if (ready != null && !context.packageManager.canRequestPackageInstalls()) {
                Text("Для установки разрешите обновления из этого источника в настройках Android.")
            }
            Button(enabled = progress == null, onClick = {
                scope.launch {
                    try {
                        val apk = ready?.takeIf(File::isFile) ?: run {
                            progress = 0f
                            update.download(context) { progress = it }.also { ready = it }
                        }
                        if (context.packageManager.canRequestPackageInstalls()) {
                            install(context, apk)
                        } else {
                            permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                "package:${context.packageName}".toUri()))
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        ready = null
                        message("Не удалось скачать, проверить или установить обновление")
                    } finally {
                        progress = null
                    }
                }
            }) { Text(if (ready == null) "Обновить" else "Установить") }
        }
    }
}
