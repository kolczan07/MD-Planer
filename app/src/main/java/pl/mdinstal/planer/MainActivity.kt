@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package pl.mdinstal.planer

import android.content.Intent
import android.graphics.Color as AColor
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

sealed interface Screen {
    data object Home : Screen
    data object Jobs : Screen
    data object Billing : Screen
    data object Clients : Screen
    data object Finder : Screen
    data class EditJob(val job: Job) : Screen
    data class NewJob(val job: Job) : Screen
    data class EditClient(val client: Client) : Screen
}

class MainActivity : ComponentActivity() {
    /** Tekst udostępniony z Google Maps / OpenStreetMap (Udostępnij → MD-Planer). */
    private var shared by mutableStateOf<String?>(null)

    private fun readShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { shared = it }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readShare(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Store(applicationContext)
        store.onChanged = { DriveSync.syncInBackground(applicationContext, store) }
        readShare(intent)
        MaterialWorker.schedule(applicationContext)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
                .launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val dark = when (store.theme) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(AColor.TRANSPARENT, AColor.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(AColor.TRANSPARENT, AColor.TRANSPARENT) { dark },
                )
            }
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                App(store, shared) { shared = null }
            }
        }
    }
}

@Composable
private fun App(store: Store, sharedText: String?, onShared: () -> Unit) {
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    val screen = stack.last()
    val go: (Screen) -> Unit = { stack.add(it) }
    val back: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = stack.size > 1, onBack = back)

    val context = androidx.compose.ui.platform.LocalContext.current
    var update by remember { mutableStateOf<Updater.Info?>(null) }
    LaunchedEffect(Unit) {
        // Zmiany z drugiego telefonu i sprawdzenie nowej wersji (nie częściej niż co 6 godzin).
        DriveSync.syncQuiet(context, store)
        val last = store.getPref("update_check").toLongOrNull() ?: 0L
        val now = System.currentTimeMillis()
        if (now - last > 6 * 3600 * 1000L) {
            runCatching {
                val info = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Updater.latest() }
                store.setPref("update_check", now.toString())
                if (info != null && Updater.isNewer(context, info)) update = info
            }
        }
    }
    update?.let { UpdateDialog(it) { update = null } }

    // Miejsce udostępnione z map: nowe zlecenie z adresem i punktem.
    LaunchedEffect(sharedText) {
        val text = sharedText ?: return@LaunchedEffect
        val point = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Geo.parseMapLink(text) }
        val address = Geo.addressFromShared(text)
        stack.add(Screen.NewJob(Job(address = address, lat = point?.lat, lon = point?.lon)))
        onShared()
    }

    // Logowanie bez hasła: kto korzysta z tego telefonu.
    if (store.user.isBlank()) AlertDialog(
        onDismissRequest = {},
        title = { Text("Kto korzysta z aplikacji?") },
        text = { Text("Przy zleceniach zapisujemy, kto je wpisał.") },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                USERS.forEach { name -> Button(onClick = { store.chooseUser(name) }) { Text(name) } }
            }
        },
    )

    val tabs = listOf(
        Triple(Screen.Home, "Kalendarz", Icons.Default.DateRange),
        Triple(Screen.Jobs, "Zlecenia", Icons.Default.Build),
        Triple(Screen.Billing, "Rozliczenia", Icons.Default.AccountBalanceWallet),
        Triple(Screen.Clients, "Klienci", Icons.Default.Person),
        Triple(Screen.Finder, "Wolne", Icons.Default.Search),
    )

    Scaffold(
        bottomBar = {
            if (tabs.any { it.first == screen }) NavigationBar {
                tabs.forEach { (target, label, icon) ->
                    NavigationBarItem(
                        selected = screen == target,
                        onClick = { stack.clear(); stack.add(target) },
                        icon = { Icon(icon, null) },
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            // key: każdy ekran ma własny stan formularza
            key(stack.size, screen) {
                when (screen) {
                    Screen.Home -> HomeScreen(store, go)
                    Screen.Jobs -> JobsScreen(store, go)
                    Screen.Billing -> BillingScreen(store, go)
                    Screen.Clients -> ClientsScreen(store, go)
                    Screen.Finder -> FinderScreen(store, go)
                    is Screen.EditJob -> JobScreen(store, screen.job, back)
                    is Screen.NewJob -> JobWizard(store, screen.job, go, back)
                    is Screen.EditClient -> ClientScreen(store, screen.client, go, back)
                }
            }
        }
    }
}
