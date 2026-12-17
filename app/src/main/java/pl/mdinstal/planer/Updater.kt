@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package pl.mdinstal.planer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Aktualizacje z GitHub Releases (repo publiczne kolczan07/MD-Planer, wydanie "latest"). */
object Updater {
    private const val REPO = "kolczan07/MD-Planer"
    private val http = OkHttpClient()

    /** [build] to numer buildu z nazwy wydania ("MD-Planer 0.1.12" → 12), równy versionCode zainstalowanej apki. */
    data class Info(val build: Long, val name: String, val url: String)

    fun installedBuild(ctx: Context): Long =
        PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0))

    fun latest(): Info? {
        val req = Request.Builder().url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json").build()
        val text = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("GitHub: HTTP ${r.code}")
            r.body?.string().orEmpty()
        }
        val json = JSONObject(text)
        val name = json.optString("name")
        val build = name.substringAfterLast('.').trim().toLongOrNull() ?: return null
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                return Info(build, name, a.getString("browser_download_url"))
            }
        }
        return null
    }

    fun isNewer(ctx: Context, info: Info) = info.build > installedBuild(ctx)

    fun download(ctx: Context, info: Info, onProgress: (Int) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "MD-Planer.apk")
        val req = Request.Builder().url(info.url).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("Pusta odpowiedź")
            val total = body.contentLength()
            var done = 0L
            file.outputStream().use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done * 100 / total).toInt())
                    }
                }
            }
        }
        return file
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    }
}

@Composable
fun UpdateDialog(info: Updater.Info, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf(-1) }
    var message by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (progress < 0) onClose() },
        title = { Text("Dostępna nowa wersja") },
        text = {
            Column {
                Text(info.name)
                if (progress >= 0) {
                    LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    Text("Pobieranie… $progress%", Modifier.padding(top = 6.dp))
                }
                if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = progress < 0, onClick = {
                if (!Updater.canInstall(ctx)) {
                    message = "Zezwól tej aplikacji na instalowanie aktualizacji, wróć i kliknij ponownie."
                    Updater.openInstallPermission(ctx)
                    return@TextButton
                }
                message = ""
                progress = 0
                scope.launch {
                    try {
                        val f = withContext(Dispatchers.IO) { Updater.download(ctx, info) { p -> progress = p } }
                        Updater.install(ctx, f)
                        onClose()
                    } catch (e: Exception) {
                        progress = -1
                        message = "Nie udało się pobrać aktualizacji."
                    }
                }
            }) { Text("Pobierz i zainstaluj") }
        },
        dismissButton = { TextButton(enabled = progress < 0, onClick = onClose) { Text("Później") } },
    )
}

@Composable
fun UpdateCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Wersja ${Updater.installedBuild(ctx)}") }
    var found by remember { mutableStateOf<Updater.Info?>(null) }

    OutlinedButton(onClick = {
        status = "Sprawdzam…"
        scope.launch {
            try {
                val info = withContext(Dispatchers.IO) { Updater.latest() }
                if (info != null && Updater.isNewer(ctx, info)) {
                    found = info
                    status = "Dostępna: ${info.name}"
                } else status = "Masz najnowszą wersję (${Updater.installedBuild(ctx)})"
            } catch (e: Exception) {
                status = "Nie udało się sprawdzić (brak sieci albo wydania)."
            }
        }
    }, Modifier.fillMaxWidth()) { Text("Sprawdź aktualizacje") }
    Text(status, style = MaterialTheme.typography.bodySmall)
    found?.let { UpdateDialog(it) { found = null } }
}
