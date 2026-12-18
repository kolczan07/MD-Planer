@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package pl.mdinstal.planer

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType

val USERS = listOf("Marcin", "Daniel")

@Composable
fun SettingsSection(store: Store) {
    Title("Wygląd")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("light" to "Jasny", "dark" to "Ciemny", "system" to "Systemowy").forEach { (key, label) ->
            FilterChip(selected = store.theme == key, onClick = { store.chooseTheme(key) }, label = { Text(label) })
        }
    }
    Title("Użytkownik")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        USERS.forEach { name ->
            FilterChip(selected = store.user == name, onClick = { store.chooseUser(name) }, label = { Text(name) })
        }
    }
    Title("Pomocnicy")
    Helper.entries.forEach { helper ->
        var phone by remember { mutableStateOf(store.phone(helper)) }
        Field("Telefon do ${helper.label}", phone, { phone = it; store.setPhone(helper, it) }, KeyboardType.Phone)
    }
    Title("Faktury (FS)")
    var mail by remember { mutableStateOf(store.fsEmail) }
    var buyer by remember { mutableStateOf(store.fsBuyer) }
    Field("E-mail do prośby o FS", mail, { mail = it; store.fsEmail = it }, KeyboardType.Email)
    Field("Nazwa, gdy zlecenie nie ma klienta", buyer, { buyer = it; store.fsBuyer = it })
    Title("Synchronizacja")
    GoogleSyncCard(store)
    Title("Aktualizacje")
    UpdateCard()
}
