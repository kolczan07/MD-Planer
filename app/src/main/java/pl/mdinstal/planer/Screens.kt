@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package pl.mdinstal.planer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth

private const val RELEASES = "https://github.com/kolczan07/MD-Planer/releases/latest"

@Composable
fun HomeScreen(store: Store, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val jobs = store.jobs.sortedBy { it.start }
    var settings by remember { mutableStateOf(false) }
    val open: (Job) -> Unit = { go(Screen.EditJob(it)) }

    Page {
        Button(onClick = { open(Job()) }, Modifier.fillMaxWidth()) { Text("+ Nowe zlecenie") }

        val material = jobs.filter { Planner.needsMaterial(it, today) }
        if (material.isNotEmpty()) {
            Title("⚠ Zamów materiał")
            material.forEach { JobCard(store, it) { open(it) } }
        }
        val waiting = jobs.filter { it.status != Status.ZROBIONE && it.helpers.containsValue(false) }
        if (waiting.isNotEmpty()) {
            Title("⚠ Pomocnik nie potwierdził")
            waiting.forEach { JobCard(store, it) { open(it) } }
        }

        Title("Dziś")
        val now = jobs.filter { today in Planner.occupancy(it) }
        if (now.isEmpty()) Text("Nic zaplanowanego.")
        now.forEach { job ->
            JobCard(store, job) { open(job) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val phone = store.client(job.clientId)?.phone.orEmpty()
                if (phone.isNotBlank()) OutlinedButton(onClick = { dial(context, phone) }) { Text("Zadzwoń") }
                if (job.address.isNotBlank()) OutlinedButton(onClick = { navigate(context, job.address) }) { Text("Nawiguj") }
            }
        }

        Title("Najbliższe 7 dni")
        val week = jobs.filter { job ->
            job !in now && Planner.occupancy(job).keys.any { it.isAfter(today) && !it.isAfter(today.plusDays(7)) }
        }
        if (week.isEmpty()) Text("Nic zaplanowanego.")
        week.forEach { JobCard(store, it) { open(it) } }

        val unsettled = jobs.filter { it.status == Status.ZROBIONE && !it.settled }
        if (unsettled.isNotEmpty()) {
            Title("Nierozliczone: ${money(unsettled.sumOf { it.priceNet ?: 0 })}")
            unsettled.forEach { JobCard(store, it) { open(it) } }
        }

        TextButton(onClick = { settings = !settings }) { Text("Ustawienia") }
        if (settings) {
            Helper.entries.forEach { helper ->
                var phone by remember { mutableStateOf(store.phone(helper)) }
                Field("Telefon do ${helper.label}", phone, { phone = it; store.setPhone(helper, it) }, KeyboardType.Phone)
            }
            OutlinedButton(onClick = { browse(context, RELEASES) }) { Text("Pobierz najnowszą wersję") }
        }
    }
}

@Composable
fun CalendarScreen(store: Store, go: (Screen) -> Unit) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selected by remember { mutableStateOf(LocalDate.now()) }
    val load = Planner.load(store.jobs)
    val names = listOf("sty", "lut", "mar", "kwi", "maj", "cze", "lip", "sie", "wrz", "paź", "lis", "gru")
    val colors = MaterialTheme.colorScheme

    Page {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { month = month.minusMonths(1) }) { Text("‹") }
            Text("${names[month.monthValue - 1]} ${month.year}", Modifier.weight(1f), textAlign = TextAlign.Center)
            TextButton(onClick = { month = month.plusMonths(1) }) { Text("›") }
        }
        Row {
            listOf("Pn", "Wt", "Śr", "Cz", "Pt", "So", "Nd").forEach {
                Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
            }
        }
        val offset = month.atDay(1).dayOfWeek.value - 1
        val cells = List(offset) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        cells.chunked(7).forEach { week ->
            Row {
                (week + List(7 - week.size) { null }).forEach { day ->
                    if (day == null) Spacer(Modifier.weight(1f)) else {
                        val busy = load[day] ?: 0.0
                        val color = when {
                            day == selected -> colors.primary
                            busy >= 1.0 -> colors.errorContainer
                            busy > 0.0 -> colors.tertiaryContainer
                            else -> colors.surface
                        }
                        Text(
                            day.dayOfMonth.toString(),
                            Modifier.weight(1f).padding(2.dp).background(color)
                                .clickable { selected = day }.padding(vertical = 12.dp),
                            textAlign = TextAlign.Center,
                            color = when {
                                day == selected -> colors.onPrimary
                                !Planner.isWorkday(day) -> colors.outline
                                else -> colors.onSurface
                            },
                        )
                    }
                }
            }
        }
        Title(selected.pl())
        val onDay = store.jobs.filter { selected in Planner.occupancy(it) }
        if (onDay.isEmpty()) Text("Wolne.")
        onDay.forEach { JobCard(store, it) { go(Screen.EditJob(it)) } }
        OutlinedButton(onClick = { go(Screen.EditJob(Job(start = selected))) }) { Text("+ Dodaj na ten dzień") }
    }
}

@Composable
fun JobsScreen(store: Store, go: (Screen) -> Unit) {
    var filter by remember { mutableStateOf(0) }
    Page {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("W planie", "Nierozliczone", "Rozliczone").forEachIndexed { i, label ->
                FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(label) })
            }
        }
        val list = store.jobs.filter {
            when (filter) {
                0 -> it.status != Status.ZROBIONE
                1 -> it.status == Status.ZROBIONE && !it.settled
                else -> it.settled
            }
        }.sortedBy { it.start }
        if (list.isEmpty()) Text("Brak zleceń.")
        list.forEach { JobCard(store, it) { go(Screen.EditJob(it)) } }
        Button(onClick = { go(Screen.EditJob(Job())) }, Modifier.fillMaxWidth()) { Text("+ Nowe zlecenie") }
    }
}

@Composable
fun ClientsScreen(store: Store, go: (Screen) -> Unit) {
    var query by remember { mutableStateOf("") }
    Page {
        Button(onClick = { go(Screen.EditClient(Client())) }, Modifier.fillMaxWidth()) { Text("+ Nowy klient") }
        Field("Szukaj", query, { query = it })
        store.clients
            .filter { "${it.name} ${it.phone} ${it.address}".contains(query, ignoreCase = true) }
            .sortedBy { it.name.lowercase() }
            .forEach { client ->
                Card(Modifier.fillMaxWidth().clickable { go(Screen.EditClient(client)) }) {
                    Column(Modifier.padding(12.dp)) {
                        Text(client.name, fontWeight = FontWeight.Bold)
                        Text(listOf(client.phone, client.address).filter { it.isNotBlank() }.joinToString(" · "))
                    }
                }
            }
    }
}

@Composable
fun ClientScreen(store: Store, initial: Client, go: (Screen) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    var client by remember { mutableStateOf(initial) }
    Page {
        Title("Klient")
        Field("Imię i nazwisko / firma", client.name, { client = client.copy(name = it) })
        Field("Telefon", client.phone, { client = client.copy(phone = it) }, KeyboardType.Phone)
        Field("Adres", client.address, { client = client.copy(address = it) })
        Field("Uwagi", client.notes, { client = client.copy(notes = it) }, lines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { store.save(client); back() }, enabled = client.name.isNotBlank()) { Text("Zapisz") }
            if (client.phone.isNotBlank()) OutlinedButton(onClick = { dial(context, client.phone) }) { Text("Zadzwoń") }
            if (client.address.isNotBlank()) OutlinedButton(onClick = { navigate(context, client.address) }) { Text("Nawiguj") }
        }
        val history = store.jobs.filter { it.clientId == client.id }.sortedByDescending { it.start }
        if (history.isNotEmpty()) {
            Title("Prace u klienta")
            history.forEach { JobCard(store, it) { go(Screen.EditJob(it)) } }
        }
    }
}
