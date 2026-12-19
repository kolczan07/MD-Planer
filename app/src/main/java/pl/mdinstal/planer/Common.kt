@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package pl.mdinstal.planer

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayFormat = DateTimeFormatter.ofPattern("EE d.MM.yyyy", Locale("pl"))
fun LocalDate.pl(): String = format(dayFormat)

fun daysText(d: Double): String = when (d) {
    0.5 -> "pół dnia"
    1.0 -> "1 dzień"
    in 0.0..1.0 -> (d * 8).let { h -> "${if (h % 1.0 == 0.0) h.toInt().toString() else h.toString().replace('.', ',')} godz." }
    else -> "${if (d % 1.0 == 0.0) d.toInt().toString() else d.toString().replace('.', ',')} dni"
}

fun money(grosze: Long): String = String.format(Locale("pl"), "%,.2f zł netto", grosze / 100.0)

fun parseMoney(s: String): Long? =
    s.replace(" ", "").replace("\u00a0", "").replace(',', '.').toBigDecimalOrNull()
        ?.takeIf { it.signum() >= 0 }?.movePointRight(2)?.toLong()

private fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }
}

fun dial(context: Context, phone: String) =
    open(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(phone)}")))

fun navigate(context: Context, address: String) =
    open(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(address)}")))

/** Otwiera aplikację pocztową ze szkicem. Nic nie wysyła samo. */
fun composeMail(context: Context, to: String, subject: String, body: String) = open(
    context,
    Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    },
)

fun browse(context: Context, url: String) =
    open(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

@Composable
fun Page(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
    content = content,
)

@Composable
fun Title(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.padding(top = 8.dp),
)

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text,
    lines: Int = 1,
) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label) },
    modifier = Modifier.fillMaxWidth(),
    keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    singleLine = lines == 1,
    minLines = lines,
    shape = MaterialTheme.shapes.small,
)

@Composable
fun Check(text: String, checked: Boolean, onToggle: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onToggle),
    verticalAlignment = Alignment.CenterVertically,
) {
    Checkbox(checked = checked, onCheckedChange = { onToggle() })
    Text(text)
}

@Composable
fun DateDialog(initial: LocalDate?, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let {
                    onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj") } },
    ) { DatePicker(state = state) }
}

/** Na kogo wystawić FS: nazwa klienta (kontaktu) ze zlecenia. */
fun invoiceBuyer(store: Store, job: Job): String =
    store.client(job.clientId)?.name?.takeIf { it.isNotBlank() } ?: job.contactName.ifBlank { store.fsBuyer }

/** Szkic maila z prośbą o fakturę (FS) na nabywcę z ustawień. Nic nie wysyła samo. */
fun requestInvoice(context: Context, store: Store, job: Job) {
    if (store.fsEmail.isBlank()) {
        Toast.makeText(context, "Wpisz adres do FS w Ustawieniach", Toast.LENGTH_LONG).show()
        return
    }
    val what = if (job.services == setOf(Service.POMPA)) "Montaż pompy ciepła"
    else job.services.joinToString(", ") { it.label }
    val address = job.address.ifBlank { store.client(job.clientId)?.address.orEmpty() }
    val amount = job.priceNet?.let(::money) ?: "brak kwoty"
    val buyer = invoiceBuyer(store, job)
    composeMail(
        context, store.fsEmail, "Prośba o FS – $buyer, $address",
        "Dzień dobry,\n\nPani Justyno, potrzebujemy FS na $buyer, $what, $address, $amount.\n\nPozdrawiam",
    )
}

@Composable
fun JobCard(store: Store, job: Job, showMoney: Boolean = false, onClick: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    var reschedule by remember { mutableStateOf(false) }
    val finished = job.status == Status.ZROBIONE

    Box {
        Card(
            Modifier.fillMaxWidth().combinedClickable(
                onClick = onClick,
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
            ),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        ) {
            Row(Modifier.height(IntrinsicSize.Min)) {
                // pasek w kolorach typów prac
                Column(Modifier.width(6.dp).fillMaxHeight()) {
                    val parts = job.services.sortedBy { it.ordinal }.ifEmpty { listOf(Service.INNE) }
                    parts.forEach { Box(Modifier.weight(1f).fillMaxWidth().background(it.color)) }
                }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(store.who(job), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        if (finished) Text(
                            "Zrobione",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        job.services.joinToString(", ") { it.label },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    job.start?.let {
                        Text(it.pl(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (showMoney) job.priceNet?.let {
                        Text(money(it) + if (job.settled) " · rozliczone" else " · nierozliczone", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Przełóż") }, onClick = { menu = false; reschedule = true })
            DropdownMenuItem(
                text = { Text(if (finished) "Cofnij zakończenie" else "Zakończone") },
                onClick = {
                    menu = false
                    val today = LocalDate.now()
                    store.save(
                        if (!finished) job.copy(
                            done = job.services,
                            status = Status.ZROBIONE,
                            finishedOn = job.finishedOn ?: today,
                            doneBy = job.doneBy + job.services.filter { it !in job.done }.associate { it.name to store.user },
                        ) else job.copy(done = emptySet(), status = Status.UMOWIONE, finishedOn = null, doneBy = emptyMap()),
                    )
                },
            )
            DropdownMenuItem(
                text = { Text("Poproś o FS (${invoiceBuyer(store, job)})") },
                onClick = { menu = false; requestInvoice(context, store, job) },
            )
        }
    }
    if (reschedule) DateDialog(job.start, { reschedule = false }) { store.save(job.copy(start = it)) }
}

/** Kolor typu pracy w kalendarzu. */
val Service.color: Color
    get() = when (this) {
        Service.INSTALACJA -> Color(0xFF2563EB)
        Service.OSPRZET -> Color(0xFF0D9488)
        Service.BRAMA -> Color(0xFFD97706)
        Service.DOMOFON -> Color(0xFF7C3AED)
        Service.ALARM -> Color(0xFFDC2626)
        Service.KAMERY -> Color(0xFFDB2777)
        Service.POMPA -> Color(0xFF16A34A)
        Service.OGLEDZINY -> Color(0xFFCA8A04)
        Service.INNE -> Color(0xFF64748B)
    }

/** Ikona Material Design z podpisem, do przycisków. */
@Composable
fun Label(icon: ImageVector, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(text)
}

@Composable
fun WarnTitle(text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
    Spacer(Modifier.width(6.dp))
    Title(text)
}

fun hasPlace(job: Job) = job.address.isNotBlank() || (job.lat != null && job.lon != null)

/** Nawigacja do punktu z mapy, a gdy go brak, do adresu. */
fun navigateJob(context: Context, job: Job) {
    val lat = job.lat
    val lon = job.lon
    if (lat != null && lon != null) open(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon")))
    else navigate(context, job.address)
}

/** Pokazuje miejsce zlecenia w Google Maps albo OpenStreetMap (w przeglądarce lub aplikacji map). */
fun showOnMap(context: Context, job: Job, google: Boolean) {
    val lat = job.lat
    val lon = job.lon
    val url = if (google) {
        "https://www.google.com/maps/search/?api=1&query=" +
            if (lat != null && lon != null) "$lat,$lon" else Uri.encode(job.address)
    } else {
        if (lat != null && lon != null) "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=17/$lat/$lon"
        else "https://www.openstreetmap.org/search?query=" + Uri.encode(job.address)
    }
    browse(context, url)
}


/** Przycisk "Z kontaktów": systemowy wybór kontaktu (bez zgody na całą książkę), zwraca nazwę i numer. */
@Composable
fun ContactButton(onPicked: (name: String, phone: String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        try {
            context.contentResolver.query(
                uri,
                arrayOf(
                    android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
                ),
                null, null, null,
            )?.use { c -> if (c.moveToFirst()) onPicked(c.getString(0).orEmpty(), c.getString(1).orEmpty()) }
        } catch (e: Exception) { /* zostaje ręczne wpisanie */ }
    }
    OutlinedButton(onClick = {
        try {
            launcher.launch(android.content.Intent(
                android.content.Intent.ACTION_PICK,
                android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            ))
        } catch (e: Exception) { /* brak aplikacji Kontakty */ }
    }) { Label(Icons.Default.Contacts, "Z kontaktów") }
}
