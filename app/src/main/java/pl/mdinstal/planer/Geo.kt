package pl.mdinstal.planer

import android.content.Context
import android.location.Geocoder
import okhttp3.OkHttpClient
import okhttp3.Request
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

    private val http = OkHttpClient()
    private val num = "(-?\\d{1,3}\\.\\d+)"

    private fun valid(lat: Double, lon: Double) = lat in -90.0..90.0 && lon in -180.0..180.0

    /**
     * Wyciąga punkt z linku Google Maps / OpenStreetMap (także skróconego), z udostępnionego tekstu
     * albo z samych współrzędnych ("52.1234, 21.5678"). Blokuje (rozwija skrócone linki), wołać poza głównym wątkiem.
     */
    fun parseMapLink(text: String): Point? {
        var url = Regex("https?://\\S+").find(text)?.value
        if (url != null && (url.contains("goo.gl") || url.contains("maps.app"))) {
            url = runCatching {
                http.newCall(Request.Builder().url(url!!).build()).execute().use { it.request.url.toString() }
            }.getOrDefault(url)
        }
        val source = url ?: text
        val patterns = listOf(
            Regex("@$num,$num"),
            Regex("!3d$num!4d$num"),
            Regex("[?&](?:q|ll|query|destination|center)=$num(?:,|%2C)$num"),
            Regex("mlat=$num&mlon=$num"),
            Regex("#map=\\d+/$num/$num"),
            Regex("$num\\s*[,; ]\\s*$num"),
        )
        for (p in patterns) {
            val m = p.find(source) ?: continue
            val lat = m.groupValues[1].toDoubleOrNull() ?: continue
            val lon = m.groupValues[2].toDoubleOrNull() ?: continue
            if (valid(lat, lon)) return Point(lat, lon)
        }
        return null
    }

    /** Tekst bez linków (np. nazwa i adres z udostępnionego miejsca) do pola adresu. */
    fun addressFromShared(text: String): String =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("http") }.joinToString(", ")

    fun jobPoint(context: Context, store: Store, job: Job): Point? {
        val lat = job.lat
        val lon = job.lon
        return if (lat != null && lon != null) Point(lat, lon) else locate(context, store, job.address)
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
        known: Point? = null,
        horizonDays: Long = 14,
    ): List<NearDay>? {
        val target = known ?: locate(context, store, address) ?: return null
        val load = Planner.load(jobs)
        val result = mutableListOf<NearDay>()
        for (job in jobs) {
            if (job.status == Status.ZROBIONE) continue
            val point = jobPoint(context, store, job) ?: continue
            val km = distanceKm(target, point)
            if (km > radiusKm) continue
            val who = store.client(job.clientId)?.name ?: job.contactName.ifBlank { job.address }
            for (day in Planner.occupancy(job).keys) {
                if (day.isBefore(from) || day.isAfter(from.plusDays(horizonDays)) || !Planner.isWorkday(day)) continue
                result += NearDay(day, km, who, (1.0 - (load[day] ?: 0.0)).coerceAtLeast(0.0))
            }
        }
        return result.sortedBy { it.day }.distinctBy { it.day }.take(8)
    }
}
