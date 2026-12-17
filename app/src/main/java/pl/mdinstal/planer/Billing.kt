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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun BillingScreen(store: Store, go: (Screen) -> Unit) {
    val jobs = store.jobs.toList()
    val thisMonth = YearMonth.now()
    val unsettled = jobs.filter { it.status == Status.ZROBIONE && !it.settled }.sortedBy { it.finishedOn }
    val noPrice = unsettled.count { it.priceNet == null }
    val settledMonth = jobs.filter {
        it.settled && (it.finishedOn ?: it.start)?.let { d -> YearMonth.from(d) == thisMonth } == true
    }
    val planned = jobs.filter { it.status != Status.ZROBIONE }

    Page {
        Title("Rozliczenia")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Do rozliczenia: ${money(unsettled.sumOf { it.priceNet ?: 0 })}")
                if (noPrice > 0) Text("Zleceń bez ceny: $noPrice", color = MaterialTheme.colorScheme.error)
                Text("Rozliczone w tym miesiącu: ${money(settledMonth.sumOf { it.priceNet ?: 0 })}")
                Text("Zaplanowane (jeszcze nie zrobione): ${money(planned.sumOf { it.priceNet ?: 0 })}")
            }
        }

        Title("Nierozliczone prace")
        if (unsettled.isEmpty()) Text("Wszystko rozliczone.")
        unsettled.forEach { job ->
            JobCard(store, job, showMoney = true) { go(Screen.EditJob(job)) }
            Button(onClick = { store.save(job.copy(settled = true)) }) { Label(Icons.Default.CheckCircle, "Oznacz jako rozliczone") }
        }

        val unpaidDays = unsettled.mapNotNull { j -> j.finishedOn?.let { j to java.time.temporal.ChronoUnit.DAYS.between(it, LocalDate.now()) } }
            .filter { it.second > 14 }
        if (unpaidDays.isNotEmpty()) {
            Title("Czekają ponad 2 tygodnie")
            unpaidDays.forEach { (job, days) ->
                Text("${store.client(job.clientId)?.name ?: "Bez klienta"}: $days dni od zakończenia")
            }
        }
    }
}
