package pl.mdinstal.planer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Codzienne przypomnienie o zamówieniu materiału: raz 7-4 dni przed startem, a jeśli materiał
 * nadal nie jest zamówiony, drugi raz 3 dni przed startem. Każde przypomnienie tylko raz na zlecenie i termin.
 */
class MaterialWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val store = Store(applicationContext)
        val today = LocalDate.now()
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Zamówienie materiału", NotificationManager.IMPORTANCE_DEFAULT)
        )
        for (job in store.jobs.toList()) {
            val alert = Planner.materialAlert(job, today) ?: continue
            val key = "mat_${job.id}_${job.start}_${alert.name}"
            if (store.getPref(key).isNotEmpty()) continue
            val client = store.client(job.clientId)?.name ?: "Bez klienta"
            val what = job.services.joinToString(", ") { it.label }
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, job.start)
            val when_ = if (days == 0L) "dziś" else if (days == 1L) "jutro" else "za $days dni"
            val title = if (alert == Planner.MaterialAlert.TRZY_DNI) "Materiał nadal niezamówiony" else "Zamów materiał"
            val open = PendingIntent.getActivity(
                applicationContext, job.id.hashCode(),
                Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(applicationContext, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(title)
                .setContentText("$client: $what, start ${job.start?.pl()} ($when_)")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            runCatching { manager.notify(job.id.hashCode() + alert.ordinal, n) }
            store.setPref(key, "1")
        }
        return Result.success()
    }

    companion object {
        private const val CHANNEL = "material"

        /** Uruchamia sprawdzanie raz dziennie, ok. 8:00 czasu telefonu. */
        fun schedule(context: Context) {
            val now = LocalDateTime.now()
            var next = now.toLocalDate().atTime(LocalTime.of(8, 0))
            if (!next.isAfter(now)) next = next.plusDays(1)
            val request = PeriodicWorkRequestBuilder<MaterialWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(Duration.between(now, next).toMinutes(), TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("material", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
