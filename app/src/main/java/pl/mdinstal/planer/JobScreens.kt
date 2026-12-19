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
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

@Composable
private fun ServiceChips(selected: Set<Service>, onToggle: (Service) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Service.entries.forEach {
            FilterChip(selected = it in selected, onClick = { onToggle(it) }, label = { Text(it.label) })
        }
    }

private fun toggle(set: Set<Service>, s: Service) = if (s in set) set - s else set + s

/** Czas zlecenia w dniach roboczych (8 godz. = 1 dzień); dozwolone kroki co pół godziny (1/16 dnia). */
private fun parseDays(s: String): Double? =
    s.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it <= 60 && (it * 16) % 1.0 == 0.0 }

private enum class DurMode(val label: String) { HOURS("Godziny"), HALF("Pół dnia"), DAYS("Dni") }

private fun modeOf(v: Double?) = when {
    v == null -> DurMode.DAYS
    v == 0.5 -> DurMode.HALF
    v < 1.0 -> DurMode.HOURS
    else -> DurMode.DAYS
}

private fun hoursText(days: Double): String = (days * 8).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString().replace('.', ',') }

/** Czas pracy: godziny (do 8), pół dnia albo całe dni. [days] to tekst w dniach roboczych, pusty = błędny. */
@Composable
private fun DurationPicker(days: String, onDays: (String) -> Unit) {
    val v = parseDays(days)
    var mode by remember { mutableStateOf(modeOf(v)) }
    var hours by remember { mutableStateOf(if (v != null && v < 1.0) hoursText(v) else "2") }
    LaunchedEffect(v) {
        if (v != null && modeOf(v) != mode && !(mode == DurMode.HOURS && v == 0.5)) {
            mode = modeOf(v)
            if (v < 1.0) hours = hoursText(v)
        }
    }
    fun setHours(t: String) {
        hours = t
        val h = t.replace(',', '.').toDoubleOrNull()
        onDays(if (h != null && h > 0 && h <= 8 && (h * 2) % 1.0 == 0.0) (h / 8).toString() else "")
    }
    Title("Czas pracy")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DurMode.entries.forEach { m ->
            FilterChip(selected = mode == m, label = { Text(m.label) }, onClick = {
                mode = m
                when (m) {
                    DurMode.HALF -> onDays("0.5")
                    DurMode.HOURS -> setHours(hours)
                    DurMode.DAYS -> onDays(if (v != null && v >= 1.0) days else "1")
                }
            })
        }
    }
    when (mode) {
        DurMode.HOURS -> {
            Field("Liczba godzin (do 8, co 0,5)", hours, { setHours(it) }, KeyboardType.Decimal)
            Text("Dzień roboczy to 8 godzin.", style = MaterialTheme.typography.bodySmall)
        }
        DurMode.HALF -> Text("Pół dnia roboczego (4 godz.).", style = MaterialTheme.typography.bodySmall)
        DurMode.DAYS -> Field("Liczba dni roboczych", days, { onDays(it) }, KeyboardType.Decimal)
    }
}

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
                    ContactButton { n, p -> client = client.copy(name = n.ifBlank { client.name }, phone = p) }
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
    var askFs by remember { mutableStateOf(false) }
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
        val inspection = job.services == setOf(Service.OGLEDZINY) && job.clientId.isBlank()
        if (inspection) {
            Text("Oględziny: najpierw podaj miejsce, apka znajdzie dzień, gdy będziemy blisko. Osoba trafi na listę klientów dopiero, gdy się dogadacie.", style = MaterialTheme.typography.bodySmall)
        } else ClientPicker(store, job.clientId) {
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
            val phone = store.client(job.clientId)?.phone.orEmpty().ifBlank { job.contactPhone }
            if (phone.isNotBlank()) OutlinedButton(onClick = { dial(context, phone) }) { Label(Icons.Default.Call, "Zadzwoń") }
            if (hasPlace(job)) OutlinedButton(onClick = { navigateJob(context, job) }) { Label(Icons.Default.Navigation, "Nawiguj") }
        }

        if (Service.OGLEDZINY in job.services) {
            Title("Kiedy będziemy w okolicy (2 tygodnie)")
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
                if (list.isEmpty()) Text("W najbliższych 2 tygodniach nie planujemy prac w promieniu 15 km.")
                list.forEach {
                    val free = if (it.free >= 0.5) "wolne ${daysText(it.free)}" else "dzień zajęty"
                    OutlinedButton(onClick = { job = job.copy(start = it.day) }, Modifier.fillMaxWidth()) {
                        Text("${it.day.pl()} · ${"%.0f".format(it.km)} km od: ${it.who} · $free")
                    }
                }
            }
        }


        if (inspection) {
            Title("Kontakt (jeszcze nie klient)")
            Field("Imię i nazwisko / nazwa", job.contactName, { job = job.copy(contactName = it) })
            Field("Telefon", job.contactPhone, { job = job.copy(contactPhone = it) }, KeyboardType.Phone)
            ContactButton { n, p -> job = job.copy(contactName = n.ifBlank { job.contactName }, contactPhone = p) }
            if (job.contactName.isNotBlank()) OutlinedButton(onClick = {
                val client = Client(name = job.contactName, phone = job.contactPhone, address = job.address)
                store.save(client)
                job = job.copy(clientId = client.id, contactName = "", contactPhone = "")
            }) { Label(Icons.Default.PersonAdd, "Dogadaliśmy się: dodaj do klientów") }
        }

        Field("Zakres prac", job.scope, { job = job.copy(scope = it) }, lines = 3)

        Title("Termin")
        OutlinedButton(onClick = { pickDate = true }, Modifier.fillMaxWidth()) {
            Text(job.start?.pl() ?: "Wybierz datę")
        }
        if (job.start != null) TextButton(onClick = { job = job.copy(start = null) }) { Text("Usuń termin") }
        DurationPicker(days) { days = it }
        Check("Sobota pracująca", job.saturday) { job = job.copy(saturday = !job.saturday) }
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
        Check("Zamówiony materiał", job.materialsOrdered) { job = job.copy(materialsOrdered = !job.materialsOrdered) }

        Title("Wykonanie")
        Check("Zakończone", job.status == Status.ZROBIONE) {
            val finish = job.status != Status.ZROBIONE
            job = if (finish) job.copy(
                done = job.services,
                status = Status.ZROBIONE,
                finishedOn = job.finishedOn ?: today,
                doneBy = job.doneBy + job.services.filter { it !in job.done }.associate { it.name to store.user },
            ) else job.copy(done = emptySet(), status = Status.UMOWIONE, finishedOn = null, doneBy = emptyMap())
            if (finish && Service.POMPA in job.services) askFs = true
        }
        if (job.services.size > 1) job.services.sortedBy { it.ordinal }.forEach { service ->
            Check("${service.label} zrobione" + (job.doneBy[service.name]?.let { " ($it)" } ?: ""), service in job.done) {
                val toggled = Planner.toggleDone(job, service, today)
                if (service == Service.POMPA && service !in job.done) askFs = true
                job = toggled.copy(
                    doneBy = if (service in toggled.done) toggled.doneBy + (service.name to store.user) else toggled.doneBy - service.name
                )
            }
        }
        if (Service.POMPA in job.services && Service.POMPA in job.done) {
            OutlinedButton(onClick = { askFs = true }) { Text("Poproś o FS") }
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

        Button(onClick = ::save, Modifier.fillMaxWidth(), enabled = valid) { Label(Icons.Default.Save, "Zapisz") }
        if (!valid) Text("Wybierz co najmniej jedną usługę i podaj poprawny czas.")
        if (isSaved) TextButton(onClick = { confirmDelete = true }) { Label(Icons.Default.Delete, "Usuń zlecenie") }
    }

    if (askFs) {
        val buyer = invoiceBuyer(store, job)
        val amount = parseMoney(price)?.let(::money) ?: "brak kwoty"
        val address = job.address.ifBlank { store.client(job.clientId)?.address.orEmpty() }
        val body = "Dzień dobry,\n\nPani Justyno, potrzebujemy FS na $buyer, Montaż pompy ciepła, $address, $amount.\n\nPozdrawiam"
        AlertDialog(
            onDismissRequest = { askFs = false },
            title = { Text("Poprosić o FS?") },
            text = {
                Text(
                    if (store.fsEmail.isBlank()) "Najpierw wpisz adres e-mail w Ustawieniach (ekran Dziś)."
                    else "Otworzę szkic maila do ${store.fsEmail}. Wysyłasz go sam.",
                )
            },
            confirmButton = {
                TextButton(enabled = store.fsEmail.isNotBlank(), onClick = {
                    composeMail(context, store.fsEmail, "Prośba o FS – $buyer, $address", body)
                    askFs = false
                }) { Text("Otwórz szkic") }
            },
            dismissButton = { TextButton(onClick = { askFs = false }) { Text("Nie teraz") } },
        )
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
fun NearbyDays(store: Store, jobs: List<Job>, address: String, point: Geo.Point?, onPick: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var searching by remember { mutableStateOf(false) }
    var near by remember { mutableStateOf<List<Geo.NearDay>?>(null) }
    var failed by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = {
            searching = true; failed = false; near = null
            scope.launch {
                val result = withContext(Dispatchers.IO) { Geo.nearbyDays(context, store, jobs, address, today, known = point) }
                near = result
                failed = result == null
                searching = false
            }
        },
        Modifier.fillMaxWidth(),
        enabled = (address.isNotBlank() || point != null) && !searching,
    ) { Text(if (searching) "Szukam…" else "Znajdź dzień, gdy będziemy w pobliżu (2 tygodnie)") }
    if (failed) Text("Nie udało się ustalić położenia adresu (sprawdź adres i internet).", color = MaterialTheme.colorScheme.error)
    near?.let { list ->
        if (list.isEmpty()) Text("W najbliższych 2 tygodniach nie planujemy prac w promieniu 15 km.")
        list.forEach {
            val free = if (it.free >= 0.5) "wolne ${daysText(it.free)}" else "dzień zajęty"
            OutlinedButton(onClick = { onPick(it.day) }, Modifier.fillMaxWidth()) {
                Text("${it.day.pl()} · ${"%.0f".format(it.km)} km od: ${it.who} · $free")
            }
        }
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
        val inspection = services == setOf(Service.OGLEDZINY)
        var address by remember { mutableStateOf("") }
        if (inspection) {
            Text("Gdzie oględziny? Znajdę dzień, w którym i tak będziemy w okolicy.", style = MaterialTheme.typography.bodySmall)
            Field("Adres", address, { address = it })
            NearbyDays(store, store.jobs, address, null) { day ->
                go(Screen.NewJob(Job(services = services, start = day, days = 0.5, address = address)))
            }
            Title("Inne wolne dni")
        }
        DurationPicker(days) { days = it }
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
                            go(Screen.NewJob(Job(services = services, start = slot.start, days = length)))
                        }) { Label(Icons.Default.EventAvailable, "Zaplanuj") }
                    }
                }
            }
        }
    }
    if (pickDate) DateDialog(from, { pickDate = false }) { from = it }
}


/** Czy zlecenie (bez soboty) przechodzi przez weekend - wtedy ma sens pytać o sobotę pracującą. */
private fun crossesWeekend(job: Job): Boolean {
    val days = Planner.occupancy(job.copy(saturday = false)).keys
    if (days.isEmpty()) return false
    var d = days.min()
    val last = days.max()
    while (d.isBefore(last)) {
        if (d.dayOfWeek == java.time.DayOfWeek.SATURDAY && !Planner.isHoliday(d)) return true
        d = d.plusDays(1)
    }
    return false
}

/** Kreator nowego zlecenia: inwestor -> adres -> typ prac -> termin -> szczegóły. */
@Composable
fun JobWizard(store: Store, initial: Job, go: (Screen) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf(initial) }
    // Oględziny: bez inwestora, najpierw miejsce i szukanie terminu; osoba nie trafia do klientów.
    val inspection = job.services == setOf(Service.OGLEDZINY)
    val order = if (inspection) listOf("type", "address", "date", "contact")
    else listOf("type", "client", "address", "date", "details")
    val steps = order.size
    var name by remember { mutableStateOf(store.client(initial.clientId)?.name.orEmpty()) }
    var phone by remember { mutableStateOf(store.client(initial.clientId)?.phone.orEmpty()) }
    var days by remember { mutableStateOf(initial.days.toString().removeSuffix(".0")) }
    var price by remember { mutableStateOf("") }
    var pickDate by remember { mutableStateOf(false) }
    var askHelper by remember { mutableStateOf<Helper?>(null) }
    var clientMenu by remember { mutableStateOf(false) }
    val others = store.jobs.filter { it.id != job.id }

    val contact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        try {
            context.contentResolver.query(
                uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0).orEmpty()
                    phone = c.getString(1).orEmpty()
                }
            }
        } catch (e: Exception) { /* brak dostępu do kontaktu - zostaje ręczne wpisanie */ }
    }

    BackHandler(enabled = step > 0) { step-- }

    fun current() = job.copy(priceNet = parseMoney(price), days = parseDays(days) ?: job.days)
    val priceOk = price.isBlank() || parseMoney(price) != null
    val canNext = when (order[step]) {
        "client" -> name.isNotBlank()
        "type" -> job.services.isNotEmpty()
        "date" -> parseDays(days) != null
        "details" -> priceOk
        else -> true
    }

    /** Klient o tej nazwie (bez względu na wielkość liter) albo nowy. */
    fun resolveClient(): Client {
        val n = name.trim()
        val existing = store.clients.firstOrNull { it.name.trim().equals(n, ignoreCase = true) }
        if (existing != null) {
            if (existing.phone.isBlank() && phone.isNotBlank()) store.save(existing.copy(phone = phone.trim()))
            return existing
        }
        return Client(name = n, phone = phone.trim(), address = job.address).also { store.save(it) }
    }

    fun save() {
        if (inspection) {
            store.save(current().copy(contactName = name.trim(), contactPhone = phone.trim()))
            back()
            return
        }
        val c = resolveClient()
        store.save(current().copy(clientId = c.id, address = job.address.ifBlank { c.address }))
        back()
    }

    Page {
        Text("Krok ${step + 1} z $steps", style = MaterialTheme.typography.bodySmall)
        LinearProgressIndicator(progress = { (step + 1) / steps.toFloat() }, Modifier.fillMaxWidth())
        when (order[step]) {
            "client" -> {
                Title("Inwestor")
                Field("Nazwa inwestora", name, { name = it })
                Field("Telefon", phone, { phone = it }, KeyboardType.Phone)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        try {
                            contact.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                        } catch (e: Exception) { /* brak aplikacji Kontakty */ }
                    }) { Label(Icons.Default.Contacts, "Z kontaktów") }
                    if (store.clients.isNotEmpty()) Box {
                        OutlinedButton(onClick = { clientMenu = true }) { Label(Icons.Default.Person, "Z listy klientów") }
                        DropdownMenu(expanded = clientMenu, onDismissRequest = { clientMenu = false }) {
                            store.clients.sortedBy { it.name.lowercase() }.forEach { c ->
                                DropdownMenuItem(text = { Text(c.name) }, onClick = {
                                    name = c.name; phone = c.phone
                                    job = job.copy(address = job.address.ifBlank { c.address })
                                    clientMenu = false
                                })
                            }
                        }
                    }
                }
            }
            "address" -> {
                Title(if (inspection) "Gdzie oględziny?" else "Adres obiektu")
                Field("Adres", job.address, { job = job.copy(address = it) })
                val hasPoint = job.lat != null && job.lon != null
                if (hasPoint) Text("Punkt na mapie: ${"%.5f".format(job.lat)}, ${"%.5f".format(job.lon)}", style = MaterialTheme.typography.bodySmall)
                else Text("Punkt na mapie możesz dodać później w pełnej edycji zlecenia.", style = MaterialTheme.typography.bodySmall)
                if (inspection) {
                    val point = if (job.lat != null && job.lon != null) Geo.Point(job.lat!!, job.lon!!) else null
                    NearbyDays(store, others, job.address, point) { day -> job = job.copy(start = day); step++ }
                }
            }
            "type" -> {
                Title("Typ prac")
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
                Field("Zakres prac (opcjonalnie)", job.scope, { job = job.copy(scope = it) }, lines = 3)
            }
            "date" -> {
                Title("Termin")
                OutlinedButton(onClick = { pickDate = true }, Modifier.fillMaxWidth()) {
                    Label(Icons.Default.Event, job.start?.pl() ?: "Wybierz datę")
                }
                if (job.start != null) TextButton(onClick = { job = job.copy(start = null) }) { Text("Bez terminu") }
                DurationPicker(days) { days = it }
                if (job.start != null && crossesWeekend(current())) {
                    Check("Sobota pracująca (zlecenie przechodzi przez weekend)", job.saturday) {
                        job = job.copy(saturday = !job.saturday)
                    }
                }
                val occupied = Planner.occupancy(current()).keys
                if (occupied.isNotEmpty()) Text("Praca: ${occupied.min().pl()} – ${occupied.max().pl()}", style = MaterialTheme.typography.bodySmall)
                if (job.start != null && Planner.conflicts(current(), others)) {
                    Label(Icons.Default.Warning, "Ten termin nakłada się na inne zlecenie.")
                }
            }
            "contact" -> {
                Title("Kontakt (opcjonalnie)")
                Text("Osoba trafi do klientów dopiero, gdy się dogadacie.", style = MaterialTheme.typography.bodySmall)
                Field("Imię i nazwisko / nazwa", name, { name = it })
                Field("Telefon", phone, { phone = it }, KeyboardType.Phone)
                OutlinedButton(onClick = {
                    try {
                        contact.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                    } catch (e: Exception) { /* brak aplikacji Kontakty */ }
                }) { Label(Icons.Default.Contacts, "Z kontaktów") }
                Title("Podsumowanie")
                Text(
                    listOf(
                        "Oględziny",
                        job.address.ifBlank { "bez adresu" },
                        (job.start?.pl() ?: "bez terminu") + " · ${daysText(parseDays(days) ?: 0.0)}",
                    ).joinToString("\n"),
                )
            }
            else -> {
                Title("Szczegóły")
                Field("Materiał", job.materials, { job = job.copy(materials = it) }, lines = 2)
                Check("Zamówiony materiał", job.materialsOrdered) { job = job.copy(materialsOrdered = !job.materialsOrdered) }
                Field("Cena netto (zł, opcjonalnie)", price, { price = it }, KeyboardType.Decimal)
                Title("Podsumowanie")
                Text(
                    listOf(
                        name.trim() + if (phone.isNotBlank()) " ($phone)" else "",
                        job.address.ifBlank { "bez adresu" },
                        job.services.joinToString(", ") { it.label },
                        (job.start?.pl() ?: "bez terminu") + " · ${daysText(parseDays(days) ?: 0.0)}" + if (job.saturday) " · sobota pracująca" else "",
                    ).joinToString("\n"),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            if (step > 0) OutlinedButton(onClick = { step-- }) { Text("Wstecz") }
            if (step < steps - 1) Button(onClick = { step++ }, enabled = canNext) { Text("Dalej") }
            else Button(onClick = { save() }, enabled = canNext) { Text("Zapisz zlecenie") }
        }
        if (step == steps - 1 && !inspection) TextButton(onClick = {
            val c = resolveClient()
            val j = current().copy(clientId = c.id, address = job.address.ifBlank { c.address })
            back(); go(Screen.EditJob(j))
        }, enabled = canNext) { Text("Więcej opcji (lokalizacja, pomocnicy…)") }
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
}
