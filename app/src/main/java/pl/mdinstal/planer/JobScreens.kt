@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package pl.mdinstal.planer

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@Composable
private fun ServiceChips(selected: Set<Service>, onToggle: (Service) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Service.entries.forEach {
            FilterChip(selected = it in selected, onClick = { onToggle(it) }, label = { Text(it.label) })
        }
    }

private fun toggle(set: Set<Service>, s: Service) = if (s in set) set - s else set + s

private fun parseDays(s: String): Double? =
    s.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it <= 60 && it % 0.5 == 0.0 }

@Composable
private fun ClientPicker(store: Store, selected: String, onPick: (Client) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth()) {
        Text(store.client(selected)?.name ?: "Wybierz klienta")
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        DropdownMenuItem(text = { Label(Icons.Default.PersonAdd, "Nowy klient") }, onClick = { open = false; adding = true })
        store.clients.sortedBy { it.name.lowercase() }.forEach {
            DropdownMenuItem(text = { Text(it.name) }, onClick = { onPick(it); open = false })
        }
    }
    if (adding) {
        var client by remember { mutableStateOf(Client()) }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Nowy klient") },
            text = {
                Column {
                    Field("Nazwa", client.name, { client = client.copy(name = it) })
                    Field("Telefon", client.phone, { client = client.copy(phone = it) }, KeyboardType.Phone)
                    Field("Adres", client.address, { client = client.copy(address = it) })
                }
            },
            confirmButton = {
                TextButton(enabled = client.name.isNotBlank(), onClick = {
                    store.save(client); onPick(client); adding = false
                }) { Text("Dodaj") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Anuluj") } },
        )
    }
}

@Composable
fun JobScreen(store: Store, initial: Job, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var job by remember { mutableStateOf(initial) }
    var price by remember { mutableStateOf(initial.priceNet?.let { "%.2f".format(it / 100.0) } ?: "") }
    var days by remember { mutableStateOf(initial.days.toString().removeSuffix(".0")) }
    var pickDate by remember { mutableStateOf(false) }
    var askHelper by remember { mutableStateOf<Helper?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var freed by remember { mutableStateOf<List<LocalDate>>(emptyList()) }
    val isSaved = store.jobs.any { it.id == initial.id }
    val others = store.jobs.filter { it.id != job.id }

    val priceOk = price.isBlank() || parseMoney(price) != null
    val valid = job.services.isNotEmpty() && parseDays(days) != null && priceOk

    fun current() = job.copy(priceNet = parseMoney(price), days = parseDays(days) ?: job.days)

    fun save() {
        val result = current()
        store.save(result)
        val free = Planner.freedDays(result)
        if (free.isNotEmpty() && initial.finishedOn == null) freed = free else back()
    }

    Page {
        Title(if (isSaved) "Zlecenie" else "Nowe zlecenie")
        if (isSaved) Text(
            "Wpisał: ${job.createdBy.ifBlank { "-" }} · ostatnio zmienił: ${job.updatedBy.ifBlank { "-" }}",
            style = MaterialTheme.typography.bodySmall,
        )
        ClientPicker(store, job.clientId) {
            job = job.copy(clientId = it.id, address = job.address.ifBlank { it.address })
        }
        Field("Adres obiektu", job.address, { job = job.copy(address = it) })
        Title("Lokalizacja")
        val hasPoint = job.lat != null && job.lon != null
        Text(
            if (hasPoint) "Punkt na mapie: ${"%.5f".format(job.lat)}, ${"%.5f".format(job.lon)}"
            else "Bez punktu na mapie (użyję adresu). W Google Maps albo OpenStreetMap wybierz Udostępnij i MD-Planer.",
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showOnMap(context, job, google = true) }, enabled = hasPlace(job)) { Label(Icons.Default.Map, "Google Maps") }
            OutlinedButton(onClick = { showOnMap(context, job, google = false) }, enabled = hasPlace(job)) { Label(Icons.Default.Public, "OpenStreetMap") }
            if (hasPoint) OutlinedButton(onClick = { job = job.copy(lat = null, lon = null) }) { Label(Icons.Default.LocationOff, "Usuń punkt") }
        }
        var link by remember { mutableStateOf("") }
        var linkMsg by remember { mutableStateOf("") }
        Field("Wklej link z map albo współrzędne", link, { link = it; linkMsg = "" })
        if (link.isNotBlank()) OutlinedButton(onClick = {
            scope.launch {
                val p = withContext(Dispatchers.IO) { Geo.parseMapLink(link) }
                if (p != null) {
                    job = job.copy(lat = p.lat, lon = p.lon)
                    link = ""
                } else linkMsg = "Nie rozpoznano lokalizacji w tym tekście."
            }
        }) { Label(Icons.Default.PinDrop, "Użyj tej lokalizacji") }
        if (linkMsg.isNotEmpty()) Text(linkMsg, color = MaterialTheme.colorScheme.error)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val phone = store.client(job.clientId)?.phone.orEmpty()
            if (phone.isNotBlank()) OutlinedButton(onClick = { dial(context, phone) }) { Label(Icons.Default.Call, "Zadzwoń") }
            if (hasPlace(job)) OutlinedButton(onClick = { navigateJob(context, job) }) { Label(Icons.Default.Navigation, "Nawiguj") }
        }

        Title("Usługi")
        ServiceChips(job.services) { service ->
            val adding = service !in job.services
            val services = toggle(job.services, service)
            job = job.copy(
                services = services,
                done = job.done intersect services,
                helpers = job.helpers.filterKeys { it.forService in services },
            )
            if (services.isNotEmpty()) days = Planner.duration(services).toString().removeSuffix(".0")
            if (adding) askHelper = Helper.entries.firstOrNull { it.forService == service }
        }
        Field("Zakres prac", job.scope, { job = job.copy(scope = it) }, lines = 3)

        Title("Termin")
        OutlinedButton(onClick = { pickDate = true }, Modifier.fillMaxWidth()) {
            Text(job.start?.pl() ?: "Wybierz datę")
        }
        if (job.start != null) TextButton(onClick = { job = job.copy(start = null) }) { Text("Usuń termin") }
        Field("Czas w dniach roboczych (co 0,5)", days, { days = it }, KeyboardType.Decimal)
        if (Planner.conflicts(current(), others)) {
            Label(Icons.Default.Warning, "Ten termin nakłada się na inne zlecenie.")
        }

        job.helpers.forEach { (helper, confirmed) ->
            Check("${helper.name.lowercase().replaceFirstChar { it.uppercase() }} potwierdził", confirmed) {
                job = job.copy(helpers = job.helpers + (helper to !confirmed))
            }
            val phone = store.phone(helper)
            if (phone.isNotBlank()) OutlinedButton(onClick = { dial(context, phone) }) { Label(Icons.Default.Call, "Zadzwoń do ${helper.label}") }
        }

        Title("Materiały")
        Field("Lista materiałów", job.materials, { job = job.copy(materials = it) }, lines = 3)
        Check("Zamówione", job.materialsOrdered) { job = job.copy(materialsOrdered = !job.materialsOrdered) }

        if (Service.OGLEDZINY in job.services) {
            Title("Oględziny w okolicy")
            var searching by remember { mutableStateOf(false) }
            var near by remember { mutableStateOf<List<Geo.NearDay>?>(null) }
            var failed by remember { mutableStateOf(false) }
            OutlinedButton(
                onClick = {
                    searching = true; failed = false; near = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            Geo.nearbyDays(context, store, others, job.address, today, known = if (job.lat != null && job.lon != null) Geo.Point(job.lat!!, job.lon!!) else null)
                        }
                        near = result
                        failed = result == null
                        searching = false
                    }
                },
                Modifier.fillMaxWidth(),
                enabled = hasPlace(job) && !searching,
            ) { Text(if (searching) "Szukam…" else "Znajdź termin, gdy będziemy w pobliżu") }
            if (!hasPlace(job)) Text("Podaj adres albo wskaż punkt na mapie.")
            if (failed) Text("Nie udało się ustalić położenia adresu (sprawdź adres i internet).", color = MaterialTheme.colorScheme.error)
            near?.let { list ->
                if (list.isEmpty()) Text("Nie planujemy prac w promieniu 15 km.")
                list.forEach {
                    val free = if (it.free >= 0.5) "wolne ${daysText(it.free)}" else "dzień zajęty"
                    OutlinedButton(onClick = { job = job.copy(start = it.day) }, Modifier.fillMaxWidth()) {
                        Text("${it.day.pl()} · ${"%.0f".format(it.km)} km od: ${it.who} · $free")
                    }
                }
            }
        }

        job.services.sortedBy { it.ordinal }.forEach { service ->
            val items = CHECKLISTS[service].orEmpty()
            if (items.isNotEmpty()) {
                val doneCount = items.count { checkKey(service, it) in job.checks }
                Title("${service.label}: lista kontrolna ($doneCount/${items.size})")
                items.forEach { item ->
                    val key = checkKey(service, item)
                    Check(item.text, key in job.checks) {
                        job = job.copy(checks = if (key in job.checks) job.checks - key else job.checks + key)
                    }
                }
            }
        }

        Title("Wykonanie")
        job.services.sortedBy { it.ordinal }.forEach { service ->
            Check("${service.label} zrobione" + (job.doneBy[service.name]?.let { " ($it)" } ?: ""), service in job.done) {
                val toggled = Planner.toggleDone(job, service, today)
                job = toggled.copy(
                    doneBy = if (service in toggled.done) toggled.doneBy + (service.name to store.user) else toggled.doneBy - service.name
                )
            }
        }
        Text("Status")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Status.entries.forEach {
                FilterChip(selected = job.status == it, label = { Text(it.label) }, onClick = {
                    job = job.copy(status = it, finishedOn = if (it == Status.ZROBIONE) job.finishedOn ?: today else null)
                })
            }
        }

        Title("Rozliczenie")
        Field("Ustalona cena netto (zł)", price, { price = it }, KeyboardType.Decimal)
        if (!priceOk) Text("Nieprawidłowa kwota.", color = MaterialTheme.colorScheme.error)
        Check("Rozliczone", job.settled) { job = job.copy(settled = !job.settled) }

        if (isSaved) OutlinedButton(onClick = { Protocol.share(context, store, current()) }, Modifier.fillMaxWidth()) {
            Label(Icons.Default.PictureAsPdf, "Protokół odbioru (PDF)")
        }
        Button(onClick = ::save, Modifier.fillMaxWidth(), enabled = valid) { Label(Icons.Default.Save, "Zapisz") }
        if (!valid) Text("Wybierz co najmniej jedną usługę i podaj poprawny czas.")
        if (isSaved) TextButton(onClick = { confirmDelete = true }) { Label(Icons.Default.Delete, "Usuń zlecenie") }
    }

    if (pickDate) DateDialog(job.start, { pickDate = false }) { job = job.copy(start = it) }

    askHelper?.let { helper ->
        AlertDialog(
            onDismissRequest = { askHelper = null },
            title = { Text("Dzwonimy po ${helper.label}?") },
            confirmButton = {
                TextButton(onClick = {
                    job = job.copy(helpers = job.helpers + (helper to false)); askHelper = null
                }) { Text("Tak") }
            },
            dismissButton = { TextButton(onClick = { askHelper = null }) { Text("Nie") } },
        )
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Usunąć zlecenie?") },
        confirmButton = {
            TextButton(onClick = { store.save(initial.copy(deleted = true)); back() }) { Text("Usuń") }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Anuluj") } },
    )

    if (freed.isNotEmpty()) {
        val candidates = Planner.pullForward(store.jobs.filter { it.id != job.id }, freed, today)
        AlertDialog(
            onDismissRequest = back,
            title = { Text("Zwolniło się: ${daysText(freed.size.toDouble())} od ${freed.first().pl()}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (candidates.isEmpty()) Text("Nic z najbliższych 2 tygodni się nie zmieści.")
                    else Text("Co wciskamy? Najpierw zadzwoń do klienta.")
                    candidates.take(4).forEach { other ->
                        val client = store.client(other.clientId)
                        Text("${client?.name ?: "Bez klienta"}: ${other.services.joinToString { it.label }}, ${other.start?.pl()}")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            client?.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                                OutlinedButton(onClick = { dial(context, phone) }) { Label(Icons.Default.Call, "Zadzwoń") }
                            }
                            Button(onClick = { store.save(other.copy(start = freed.first())); back() }) { Label(Icons.Default.Event, "Przenieś") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = back) { Text("Zamknij") } },
        )
    }
}

@Composable
fun FinderScreen(store: Store, go: (Screen) -> Unit) {
    var services by remember { mutableStateOf(setOf<Service>()) }
    var days by remember { mutableStateOf("") }
    var from by remember { mutableStateOf(LocalDate.now().plusDays(1)) }
    var pickDate by remember { mutableStateOf(false) }

    Page {
        Title("Znajdź wolny termin")
        ServiceChips(services) {
            services = toggle(services, it)
            days = if (services.isEmpty()) "" else Planner.duration(services).toString().removeSuffix(".0")
        }
        Field("Czas w dniach roboczych", days, { days = it }, KeyboardType.Decimal)
        OutlinedButton(onClick = { pickDate = true }) { Text("Szukaj od: ${from.pl()}") }

        val length = parseDays(days)
        if (services.isNotEmpty() && length != null) {
            val slots = Planner.freeSlots(store.jobs, services, length, from)
            if (slots.isEmpty()) Text("Brak wolnych terminów w ciągu roku.")
            slots.forEach { slot ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Title(if (slot.start == slot.end) slot.start.pl() else "${slot.start.pl()} – ${slot.end.pl()}")
                        slot.combineWith?.let { other ->
                            Text("Razem z: ${store.client(other.clientId)?.name ?: "inne zlecenie"} (${other.services.joinToString { it.label }})")
                        }
                        Button(onClick = {
                            go(Screen.EditJob(Job(services = services, start = slot.start, days = length)))
                        }) { Label(Icons.Default.EventAvailable, "Zaplanuj") }
                    }
                }
            }
        }
    }
    if (pickDate) DateDialog(from, { pickDate = false }) { from = it }
}
