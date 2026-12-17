@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package pl.mdinstal.planer

import android.os.Bundle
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

sealed interface Screen {
    data object Home : Screen
    data object Jobs : Screen
    data object Billing : Screen
    data object Clients : Screen
    data object Finder : Screen
    data class EditJob(val job: Job) : Screen
    data class EditClient(val client: Client) : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = Store(applicationContext)
        store.onChanged = { DriveSync.syncInBackground(applicationContext, store) }
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                App(store)
            }
        }
    }
}

@Composable
private fun App(store: Store) {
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
                    is Screen.EditClient -> ClientScreen(store, screen.client, go, back)
                }
            }
        }
    }
}
