@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package pl.mdinstal.planer

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class DriveAuth {
    class Token(val token: String, val email: String?) : DriveAuth()
    class NeedsUi(val intent: PendingIntent) : DriveAuth()
}

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
}

/**
 * Synchronizacja zleceń i klientów przez Dysk Google: ukryty folder aplikacji (appDataFolder)
 * na wspólnym koncie firmowym. Oba telefony (Marcin, Daniel) logują się na to samo konto.
 * Scalanie: wygrywa nowszy updatedAt, usunięte zlecenia też się synchronizują.
 */
object DriveSync {
    private const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    private const val FILE_NAME = "md-planer.json"
    private const val API = "https://www.googleapis.com/drive/v3/files"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"

    private val http = OkHttpClient()
    private val lock = Mutex()
    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun authorize(ctx: Context, account: String?): DriveAuth {
        val b = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE), Scope(CalendarSync.SCOPE), Scope(CalendarSync.READ_SCOPE)))
        if (!account.isNullOrBlank() && account.contains("@")) b.setAccount(Account(account, "com.google"))
        val r = Identity.getAuthorizationClient(ctx).authorize(b.build()).awaitResult()
        val pi = r.pendingIntent
        return if (r.hasResolution() && pi != null) DriveAuth.NeedsUi(pi)
        else DriveAuth.Token(r.accessToken ?: throw IOException("Google nie zwrócił tokenu dostępu."), r.toGoogleSignInAccount()?.email)
    }

    /** Scala dane z Dysku z lokalnymi w obie strony. Zwraca liczbę zleceń. */
    suspend fun sync(store: Store, token: String): Int = withContext(Dispatchers.IO) {
        lock.withLock {
            val id = findFileId(token)
            val remote = if (id != null) runCatching { JSONObject(download(token, id)) }.getOrNull() else null
            val merged = store.mergeRemote(remote)
            upload(token, id, merged.toString())
            withContext(Dispatchers.Main) { store.reload() }
            store.setPref("last_sync", System.currentTimeMillis().toString())
            store.setPref("cal_status", try {
                "Kalendarz Google: ${CalendarSync.push(store, token)} zleceń"
            } catch (e: Exception) {
                "Kalendarz Google: błąd (" + (e.message ?: e.javaClass.simpleName) + ")"
            })
            merged.optJSONArray("jobs")?.length() ?: 0
        }
    }

    suspend fun syncQuiet(ctx: Context, store: Store): Boolean {
        val account = store.getPref("google_account")
        if (account.isBlank()) return false
        return try {
            val a = authorize(ctx, account)
            if (a is DriveAuth.Token) { sync(store, a.token); true } else false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    fun syncInBackground(ctx: Context, store: Store) {
        val app = ctx.applicationContext
        bg.launch { syncQuiet(app, store) }
    }

    /** Adres konta z Dysku (gdy Google nie podał go w wyniku autoryzacji). */
    fun accountEmail(token: String): String? = try {
        val url = "https://www.googleapis.com/drive/v3/about".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "user(emailAddress)").build()
        JSONObject(call(Request.Builder().url(url).header("Authorization", "Bearer $token").build()))
            .optJSONObject("user")?.optString("emailAddress")?.ifEmpty { null }
    } catch (e: Exception) { null }

    private fun findFileId(token: String): String? {
        val url = API.toHttpUrl().newBuilder()
            .addQueryParameter("spaces", "appDataFolder")
            .addQueryParameter("q", "name = '$FILE_NAME' and trashed = false")
            .addQueryParameter("fields", "files(id)")
            .addQueryParameter("pageSize", "1")
            .build()
        val body = call(Request.Builder().url(url).header("Authorization", "Bearer $token").build())
        val files: JSONArray = JSONObject(body).optJSONArray("files") ?: return null
        return if (files.length() > 0) files.getJSONObject(0).optString("id").ifEmpty { null } else null
    }

    private fun download(token: String, id: String): String {
        val url = "$API/$id".toHttpUrl().newBuilder().addQueryParameter("alt", "media").build()
        return call(Request.Builder().url(url).header("Authorization", "Bearer $token").build())
    }

    private fun upload(token: String, id: String?, json: String) {
        val jsonType = "application/json; charset=UTF-8".toMediaType()
        if (id == null) {
            val meta = JSONObject().put("name", FILE_NAME).put("parents", JSONArray().put("appDataFolder")).toString()
            val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
                .addPart(meta.toRequestBody(jsonType))
                .addPart(json.toRequestBody(jsonType))
                .build()
            val url = UPLOAD.toHttpUrl().newBuilder().addQueryParameter("uploadType", "multipart").build()
            call(Request.Builder().url(url).header("Authorization", "Bearer $token").post(body).build())
        } else {
            val url = "$UPLOAD/$id".toHttpUrl().newBuilder().addQueryParameter("uploadType", "media").build()
            call(Request.Builder().url(url).header("Authorization", "Bearer $token").patch(json.toRequestBody(jsonType)).build())
        }
    }

    private fun call(req: Request): String {
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = try { JSONObject(text).optJSONObject("error")?.optString("message").orEmpty() } catch (e: Exception) { "" }
                throw IOException("Drive: HTTP ${r.code}" + if (msg.isNotEmpty()) " ($msg)" else "")
            }
            return text
        }
    }
}

private fun fmtSync(t: Long): String =
    if (t <= 0) "jeszcze nie wykonano" else SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("pl", "PL")).format(Date(t))

/** Karta w ustawieniach: połączenie z kontem Google i synchronizacja z drugim telefonem. */
@Composable
fun GoogleSyncCard(store: Store) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf(store.getPref("google_account")) }
    var lastSync by remember { mutableStateOf(store.getPref("last_sync").toLongOrNull() ?: 0L) }
    var status by remember { mutableStateOf("") }
    var calStatus by remember { mutableStateOf(store.getPref("cal_status")) }
    var busy by remember { mutableStateOf(false) }
    var wantImport by remember { mutableStateOf(false) }

    fun finish(token: String, email: String?) {
        scope.launch {
            busy = true
            try {
                val mail = if (!email.isNullOrBlank()) email
                    else withContext(Dispatchers.IO) { DriveSync.accountEmail(token) }
                val saved = mail ?: account.ifBlank { "?" }
                store.setPref("google_account", saved); account = saved
                if (wantImport) {
                    wantImport = false
                    val hook = store.onChanged
                    store.onChanged = null
                    val k = try { withContext(Dispatchers.IO) { CalendarSync.import(store, token) } } finally { store.onChanged = hook }
                    status = "Zaimportowano z kalendarza: $k."
                }
                val n = DriveSync.sync(store, token)
                lastSync = store.getPref("last_sync").toLongOrNull() ?: 0L
                calStatus = store.getPref("cal_status")
                status = (if (status.startsWith("Zaimportowano")) "$status " else "") + "Gotowe. Zleceń: $n."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "Błąd synchronizacji: " + (e.message ?: e.javaClass.simpleName)
            } finally {
                busy = false
            }
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        try {
            val r = Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(res.data ?: throw IllegalStateException("brak odpowiedzi z okna zgody"))
            val t = r.accessToken
            if (t != null) finish(t, r.toGoogleSignInAccount()?.email) else status = "Nie otrzymano zgody."
        } catch (e: Exception) {
            status = "Anulowano albo błąd zgody: " + (e.message ?: e.javaClass.simpleName)
        }
    }

    fun run(import: Boolean = false) {
        scope.launch {
            busy = true
            status = ""
            wantImport = import
            try {
                when (val a = DriveSync.authorize(ctx, account.ifBlank { null })) {
                    is DriveAuth.Token -> finish(a.token, a.email ?: account)
                    is DriveAuth.NeedsUi -> consent.launch(IntentSenderRequest.Builder(a.intent).build())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "Nie udało się połączyć: " + (e.message ?: e.javaClass.simpleName)
            } finally {
                busy = false
            }
        }
    }

    Text(if (account.isBlank()) "Google: niepołączone" else if (account == "?") "Google: połączone" else "Google: $account")
    Text("Ostatnia synchronizacja: ${fmtSync(lastSync)}", style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = { run() }, Modifier.fillMaxWidth(), enabled = !busy) {
        Text(if (account.isBlank()) "Połącz z Google i synchronizuj" else "Synchronizuj teraz")
    }
    if (account.isNotBlank()) OutlinedButton(onClick = { run(true) }, Modifier.fillMaxWidth(), enabled = !busy) {
        Text("Importuj wpisy z głównego kalendarza Google")
    }
    if (calStatus.isNotEmpty()) Text(calStatus, style = MaterialTheme.typography.bodySmall)
    if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
}
