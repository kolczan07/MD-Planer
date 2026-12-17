@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package pl.mdinstal.planer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Kreator pierwszego uruchomienia: kto korzysta, wygląd, synchronizacja Google, pomocnicy. */
@Composable
fun Onboarding(store: Store, onDone: () -> Unit) {
    val steps = 5
    var step by remember { mutableIntStateOf(0) }
    BackHandler(enabled = step > 0) { step-- }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
    Page {
        Text("Krok ${step + 1} z $steps", style = MaterialTheme.typography.bodySmall)
        LinearProgressIndicator(progress = { (step + 1) / steps.toFloat() }, Modifier.fillMaxWidth())
        when (step) {
            0 -> {
                Title("Witaj w MD-Planerze")
                Text("Kto korzysta z tego telefonu? Przy zleceniach zapisujemy, kto je wpisał. Bez hasła.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    USERS.forEach { name ->
                        FilterChip(selected = store.user == name, onClick = { store.chooseUser(name) }, label = { Text(name) })
                    }
                }
            }
            1 -> {
                Title("Wygląd")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("light" to "Jasny", "dark" to "Ciemny", "system" to "Systemowy").forEach { (key, label) ->
                        FilterChip(selected = store.theme == key, onClick = { store.chooseTheme(key) }, label = { Text(label) })
                    }
                }
            }
            2 -> {
                Title("Synchronizacja z Google")
                Text(
                    "Zlecenia wymieniają się między telefonami przez wspólne konto firmowe Google (Dysk) " +
                        "i trafiają do kalendarza MD-Planer. Możesz to zrobić teraz albo później w Ustawieniach.",
                )
                GoogleSyncCard(store)
            }
            3 -> {
                Title("Pomocnicy (opcjonalnie)")
                Text("Numery telefonów, żeby od razu dzwonić z zlecenia.")
                Helper.entries.forEach { helper ->
                    var phone by remember { mutableStateOf(store.phone(helper)) }
                    Field("Telefon do ${helper.label}", phone, { phone = it; store.setPhone(helper, it) }, KeyboardType.Phone)
                }
            }
            else -> {
                Title("Gotowe")
                Text("Zaczynasz od pustego kalendarza. Dodaj pierwsze zlecenie przyciskiem \"Nowe zlecenie\" - poprowadzi Cię kreator.")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            if (step > 0) OutlinedButton(onClick = { step-- }) { Text("Wstecz") }
            if (step < steps - 1) Button(onClick = { step++ }, enabled = step != 0 || store.user.isNotBlank()) {
                Text(if (step == 2) "Dalej / pomiń" else "Dalej")
            } else Button(onClick = onDone) { Text("Zaczynamy") }
        }
    }
    }
    }
}
