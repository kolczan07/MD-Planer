package pl.mdinstal.planer

import android.content.Context
import android.location.Geocoder
import java.time.LocalDate
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Ustalanie położenia adresów (geokoder Androida, bez zgód na lokalizację) i bliskość prac. */
object Geo {
    data class Point(val lat: Double, val lon: Double)
    data class NearDay(val day: LocalDate, val km: Double, val who: String, val free: Double)

    fun distanceKm(a: Point, b: Point): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(sqrt(h))
    }

    /** Blokuje (sieć), więc wołać poza głównym wątkiem. Wyniki trafiają do pamięci podręcznej. */
    @Suppress("DEPRECATION")
    fun locate(context: Context, store: Store, address: String): Point? {
        val key = "geo_" + address.trim().lowercase()
        val cached = store.getPref(key)
        if (cached == "none") return null
        if (cached.contains(",")) {
            val p = cached.split(",")
            return Point(p[0].toDouble(), p[1].toDouble())
        }
        if (address.isBlank() || !Geocoder.isPresent()) return null
        val found = runCatching {
            Geocoder(context, Locale("pl", "PL")).getFromLocationName(address, 1)?.firstOrNull()
        }.getOrNull() ?: return null
        val point = Point(found.latitude, found.longitude)
        store.setPref(key, "${point.lat},${point.lon}")
        return point
    }

    /**
     * Dni (od [from]), w których pracujemy w promieniu [radiusKm] od [address].
     * [free] to wolna część dnia, żeby było widać, czy oględziny się zmieszczą.
     */
    fun nearbyDays(
        context: Context,
        store: Store,
        jobs: List<Job>,
        address: String,
        from: LocalDate,
        radiusKm: Double = 15.0,
    ): List<NearDay>? {
        val target = locate(context, store, address) ?: return null
        val load = Planner.load(jobs)
        val result = mutableListOf<NearDay>()
        for (job in jobs) {
            if (job.status == Status.ZROBIONE || job.address.isBlank()) continue
            val point = locate(context, store, job.address) ?: continue
            val km = distanceKm(target, point)
            if (km > radiusKm) continue
            val who = store.client(job.clientId)?.name ?: job.address
            for (day in Planner.occupancy(job).keys) {
                if (day.isBefore(from) || !Planner.isWorkday(day)) continue
                result += NearDay(day, km, who, (1.0 - (load[day] ?: 0.0)).coerceAtLeast(0.0))
            }
        }
        return result.sortedBy { it.day }.distinctBy { it.day }.take(8)
    }
}
