@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package pl.mdinstal.planer

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.KeyboardType

@Composable
fun SettingsSection(store: Store) {
    Title("Pomocnicy")
    Helper.entries.forEach { helper ->
        var phone by remember { mutableStateOf(store.phone(helper)) }
        Field("Telefon do ${helper.label}", phone, { phone = it; store.setPhone(helper, it) }, KeyboardType.Phone)
    }
    Title("Synchronizacja")
    GoogleSyncCard(store)
    Title("Aktualizacje")
    UpdateCard()
}
