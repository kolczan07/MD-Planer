@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package pl.mdinstal.planer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun HomeScreen(
    store: Store,
    month: YearMonth,
    selected: LocalDate,
    onMonth: (YearMonth) -> Unit,
    onSelect: (LocalDate) -> Unit,
    go: (Screen) -> Unit,
) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val jobs = store.jobs.sortedBy { it.start }
    val open: (Job) -> Unit = { go(Screen.EditJob(it)) }

    Page {
        MonthCalendar(
            jobs = jobs,
            month = month,
            selected = selected,
            onMonth = onMonth,
            onSelect = onSelect,
        )

        Text(selected.pl(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 6.dp))
        Planner.holidayName(selected)?.let {
            Text("Święto: $it (dzień wolny od pracy)", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        val onDay = jobs.filter { selected in Planner.occupancy(it) }
        if (onDay.isEmpty()) Text("Wolne.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        onDay.forEach { job ->
            JobCard(store, job) { open(job) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val phone = store.client(job.clientId)?.phone.orEmpty()
                if (phone.isNotBlank()) OutlinedButton(onClick = { dial(context, phone) }) { Label(Icons.Default.Call, "Zadzwoń") }
                if (hasPlace(job)) OutlinedButton(onClick = { navigateJob(context, job) }) { Label(Icons.Default.Navigation, "Nawiguj") }
            }
        }
        Button(onClick = { go(Screen.NewJob(Job(start = selected))) }, Modifier.fillMaxWidth()) { Label(Icons.Default.Add, "Nowe zlecenie na ten dzień") }

        val material = jobs.filter { Planner.needsMaterial(it, today) }
        if (material.isNotEmpty()) {
            WarnTitle("Zamów materiał")
            material.forEach { JobCard(store, it) { open(it) } }
        }
        val waiting = jobs.filter { it.status != Status.ZROBIONE && it.helpers.containsValue(false) }
        if (waiting.isNotEmpty()) {
            WarnTitle("Pomocnik nie potwierdził")
            waiting.forEach { JobCard(store, it) { open(it) } }
        }

        Title("Najbliższe 7 dni")
        val week = jobs.filter { job ->
            Planner.occupancy(job).keys.any { it.isAfter(today) && !it.isAfter(today.plusDays(7)) }
        }
        if (week.isEmpty()) Text("Nic zaplanowanego.")
        week.forEach { JobCard(store, it) { open(it) } }

        val unsettled = jobs.filter { it.status == Status.ZROBIONE && !it.settled }
        if (unsettled.isNotEmpty()) {
            Title("Nierozliczone: ${money(unsettled.sumOf { it.priceNet ?: 0 })}")
            unsettled.forEach { JobCard(store, it, showMoney = true) { open(it) } }
        }

        OutlinedButton(onClick = { go(Screen.Settings) }, Modifier.fillMaxWidth()) { Label(Icons.Default.Settings, "Ustawienia") }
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
        list.forEach { JobCard(store, it, showMoney = filter != 0) { go(Screen.EditJob(it)) } }
        Button(onClick = { go(Screen.NewJob(Job())) }, Modifier.fillMaxWidth()) { Label(Icons.Default.Add, "Nowe zlecenie") }
    }
}

@Composable
fun ClientsScreen(store: Store, go: (Screen) -> Unit) {
    var query by remember { mutableStateOf("") }
    Page {
        Button(onClick = { go(Screen.EditClient(Client())) }, Modifier.fillMaxWidth()) { Label(Icons.Default.PersonAdd, "Nowy klient") }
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
        ContactButton { n, p -> client = client.copy(name = n.ifBlank { client.name }, phone = p) }
        Field("Adres", client.address, { client = client.copy(address = it) })
        Field("Uwagi", client.notes, { client = client.copy(notes = it) }, lines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { store.save(client); back() }, enabled = client.name.isNotBlank()) { Label(Icons.Default.Save, "Zapisz") }
            if (client.phone.isNotBlank()) OutlinedButton(onClick = { dial(context, client.phone) }) { Label(Icons.Default.Call, "Zadzwoń") }
            if (client.address.isNotBlank()) OutlinedButton(onClick = { navigate(context, client.address) }) { Label(Icons.Default.Navigation, "Nawiguj") }
        }
        val history = store.jobs.filter { it.clientId == client.id }.sortedByDescending { it.start }
        if (history.isNotEmpty()) {
            Title("Prace u klienta")
            history.forEach { JobCard(store, it) { go(Screen.EditJob(it)) } }
        }
    }
}

private val monthNames = listOf(
    "Styczeń", "Luty", "Marzec", "Kwiecień", "Maj", "Czerwiec",
    "Lipiec", "Sierpień", "Wrzesień", "Październik", "Listopad", "Grudzień",
)

/**
 * Widżet kalendarza na dany miesiąc. Dzień z pracą ma tło w kolorze typu usługi
 * (kilka usług tego dnia = kilka pasków obok siebie). Strzałki zmieniają miesiąc.
 */
@Composable
fun MonthCalendar(
    jobs: List<Job>,
    month: YearMonth,
    selected: LocalDate,
    onMonth: (YearMonth) -> Unit,
    onSelect: (LocalDate) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val today = LocalDate.now()

    // dzień -> usługi wykonywane tego dnia (w stałej kolejności enuma)
    val byDay: Map<LocalDate, List<Service>> = remember(jobs, month) {
        val map = HashMap<LocalDate, MutableSet<Service>>()
        jobs.forEach { job ->
            Planner.occupancy(job).keys.forEach { day ->
                if (YearMonth.from(day) == month) map.getOrPut(day) { linkedSetOf() }.addAll(job.services.ifEmpty { setOf(Service.INNE) })
            }
        }
        map.mapValues { (_, v) -> Service.entries.filter { it in v } }
    }

    // Przesunięcie palcem w bok zmienia miesiąc (w lewo = następny, w prawo = poprzedni).
    var drag by remember { mutableStateOf(0f) }
    Card(
        Modifier.fillMaxWidth().pointerInput(month) {
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f },
                onDragEnd = {
                    if (drag < -80f) onMonth(month.plusMonths(1))
                    else if (drag > 80f) onMonth(month.minusMonths(1))
                    drag = 0f
                },
                onDragCancel = { drag = 0f },
                onHorizontalDrag = { _, amount -> drag += amount },
            )
        },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onMonth(month.minusMonths(1)) }) {
                    Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "Poprzedni miesiąc")
                }
                Text(
                    "${monthNames[month.monthValue - 1]} ${month.year}",
                    Modifier.weight(1f).clickable { onMonth(YearMonth.from(today)); onSelect(today) },
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(onClick = { onMonth(month.plusMonths(1)) }) {
                    Icon(Icons.Default.KeyboardArrowRight, contentDescription = "Następny miesiąc")
                }
            }
            Row {
                listOf("Pn", "Wt", "Śr", "Cz", "Pt", "So", "Nd").forEach {
                    Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
            val offset = month.atDay(1).dayOfWeek.value - 1
            val cells = List(offset) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
            cells.chunked(7).forEach { week ->
                Row {
                    (week + List(7 - week.size) { null }).forEach { day ->
                        if (day == null) Spacer(Modifier.weight(1f).height(46.dp)) else {
                            val services = byDay[day].orEmpty()
                            val shape = RoundedCornerShape(12.dp)
                            val border = when {
                                day == selected -> BorderStroke(2.5.dp, colors.primary)
                                day == today -> BorderStroke(1.5.dp, colors.primary.copy(alpha = 0.6f))
                                else -> null
                            }
                            Box(
                                Modifier.weight(1f).height(46.dp).padding(2.dp)
                                    .clip(shape)
                                    .background(colors.background)
                                    .let { if (border != null) it.border(border, shape) else it }
                                    .clickable { onSelect(day) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (services.isNotEmpty()) Row(Modifier.fillMaxSize()) {
                                    services.take(3).forEach { Box(Modifier.weight(1f).fillMaxHeight().background(it.color)) }
                                }
                                Text(
                                    day.dayOfMonth.toString(),
                                    fontWeight = if (day == today || Planner.isHoliday(day)) FontWeight.Bold else FontWeight.Normal,
                                    color = when {
                                        services.isNotEmpty() -> Color.White
                                        Planner.isHoliday(day) -> colors.error
                                        !Planner.isWorkday(day) -> colors.outline
                                        else -> colors.onSurface
                                    },
                                )
                            }
                        }
                    }
                }
            }
            // legenda kolorów
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Service.entries.forEach {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(it.color))
                        Spacer(Modifier.width(4.dp))
                        Text(it.label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
