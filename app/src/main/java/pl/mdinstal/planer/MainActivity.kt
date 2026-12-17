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
    data object Calendar : Screen
    data object Jobs : Screen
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

    val tabs = listOf(
        Triple(Screen.Home, "Dziś", Icons.Default.Home),
        Triple(Screen.Calendar, "Kalendarz", Icons.Default.DateRange),
        Triple(Screen.Jobs, "Zlecenia", Icons.Default.Build),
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
                    Screen.Calendar -> CalendarScreen(store, go)
                    Screen.Jobs -> JobsScreen(store, go)
                    Screen.Clients -> ClientsScreen(store, go)
                    Screen.Finder -> FinderScreen(store, go)
                    is Screen.EditJob -> JobScreen(store, screen.job, back)
                    is Screen.EditClient -> ClientScreen(store, screen.client, go, back)
                }
            }
        }
    }
}
