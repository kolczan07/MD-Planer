package pl.mdinstal.planer

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate

/**
 * Jednokierunkowa synchronizacja zleceń do Kalendarza Google: osobny kalendarz "MD-Planer"
 * na koncie firmowym (zakres calendar.app.created - apka widzi tylko kalendarze, które sama utworzyła).
 * Zlecenie = wydarzenie całodniowe o stałym id, więc edycje i usunięcia aktualizują to samo wydarzenie.
 */
object CalendarSync {
    const val SCOPE = "https://www.googleapis.com/auth/calendar.app.created"
    const val READ_SCOPE = "https://www.googleapis.com/auth/calendar.events.readonly"
    private const val API = "https://www.googleapis.com/calendar/v3"
    private val http = OkHttpClient()
    private val json = "application/json; charset=UTF-8".toMediaType()

    private class Resp(val code: Int, val body: String)

    private fun req(token: String, method: String, url: String, body: JSONObject? = null): Resp {
        val rb = body?.toString()?.toRequestBody(json)
        val r = Request.Builder().url(url.toHttpUrl()).header("Authorization", "Bearer $token")
            .method(method, rb ?: if (method == "GET" || method == "DELETE") null else "".toRequestBody(json))
            .build()
        http.newCall(r).execute().use { return Resp(it.code, it.body?.string().orEmpty()) }
    }

    private fun fail(r: Resp): Nothing {
        val msg = try { JSONObject(r.body).optJSONObject("error")?.optString("message").orEmpty() } catch (e: Exception) { "" }
        throw IOException("Kalendarz: HTTP ${r.code}" + if (msg.isNotEmpty()) " ($msg)" else "")
    }

    private fun calendarId(store: Store, token: String): String {
        store.getPref("cal_id").takeIf { it.isNotEmpty() }?.let { return it }
        val r = req(token, "POST", "$API/calendars",
            JSONObject().put("summary", "MD-Planer").put("timeZone", "Europe/Warsaw"))
        if (r.code !in 200..299) fail(r)
        val id = JSONObject(r.body).getString("id")
        store.setPref("cal_id", id)
        return id
    }

    /** Ostatni dzień pracy zlecenia (z pominięciem weekendów i świąt). */
    private fun lastDay(j: Job, start: LocalDate, days: Double): LocalDate {
        var left = Math.ceil(days).toInt().coerceAtLeast(1)
        var d = start
        while (true) {
            if (Planner.isWorkday(d) || Planner.workingSaturday(j, d)) left--
            if (left <= 0) return d
            d = d.plusDays(1)
        }
    }

    private fun eventId(jobId: String) = "mdp" + jobId.replace("-", "").lowercase()

    private fun event(store: Store, j: Job): JSONObject {
        val last = lastDay(j, j.start!!, j.days)
        val services = j.services.joinToString(", ") { it.label }.ifEmpty { "Zlecenie" }
        val client = store.client(j.clientId)?.name.orEmpty()
        val tag = if (j.status == Status.ZAPYTANIE || j.status == Status.WYCENA) "[${j.status.label}] " else ""
        val desc = buildList {
            if (j.scope.isNotBlank()) add(j.scope)
            if (j.materials.isNotBlank()) add("Materiał: ${j.materials}" + if (j.materialsOrdered) " (zamówiony)" else " (NIE zamówiony)")
            store.client(j.clientId)?.phone?.takeIf { it.isNotBlank() }?.let { add("Tel: $it") }
            add("Status: ${j.status.label}")
            if (j.createdBy.isNotEmpty()) add("Wpisał: ${j.createdBy}")
        }.joinToString("\n")
        return JSONObject()
            .put("summary", tag + services + if (client.isNotEmpty()) " – $client" else "")
            .put("location", j.address)
            .put("description", desc)
            .put("start", JSONObject().put("date", j.start.toString()))
            .put("end", JSONObject().put("date", last.plusDays(1).toString()))
            .put("transparency", "transparent")
            .put("status", "confirmed")
    }

    private fun upsert(token: String, cal: String, id: String, ev: JSONObject) {
        val url = "$API/calendars/${cal.encode()}/events/$id"
        var r = req(token, "PUT", url, ev.put("id", id))
        if (r.code == 404) {
            r = req(token, "POST", "$API/calendars/${cal.encode()}/events", ev)
            if (r.code == 409) r = req(token, "PATCH", url, ev)
        }
        if (r.code !in 200..299) fail(r)
    }

    private fun remove(token: String, cal: String, id: String) {
        val r = req(token, "DELETE", "$API/calendars/${cal.encode()}/events/$id")
        if (r.code !in 200..299 && r.code != 404 && r.code != 410) fail(r)
    }

    private fun String.encode() = java.net.URLEncoder.encode(this, "UTF-8")

    /** Wypycha zmiany do kalendarza. Zwraca liczbę zleceń w kalendarzu. */
    fun push(store: Store, token: String): Int {
        val cal = calendarId(store, token)
        val wanted = store.jobs.filter { it.start != null }
        val known = store.getPref("cal_ids").split(',').filter { it.isNotEmpty() }.toMutableSet()
        for (j in wanted) {
            val ev = event(store, j)
            val sig = ev.toString().hashCode().toString()
            if (store.getPref("cal_${j.id}") == sig && j.id in known) continue
            upsert(token, cal, eventId(j.id), ev)
            store.setPref("cal_${j.id}", sig)
            known.add(j.id)
        }
        val keep = wanted.map { it.id }.toSet()
        for (id in known.filter { it !in keep }) {
            remove(token, cal, eventId(id))
            store.setPref("cal_$id", "")
            known.remove(id)
        }
        store.setPref("cal_ids", known.joinToString(","))
        return wanted.size
    }

    private fun guessServices(text: String): Set<Service> {
        val t = text.lowercase()
        val out = linkedSetOf<Service>()
        if ("instalac" in t || "elektryk" in t) out.add(Service.INSTALACJA)
        if ("osprz" in t || "gniazd" in t || "włącznik" in t || "wlacznik" in t) out.add(Service.OSPRZET)
        if ("bram" in t) out.add(Service.BRAMA)
        if ("domofon" in t || "wideofon" in t) out.add(Service.DOMOFON)
        if ("alarm" in t) out.add(Service.ALARM)
        if ("kamer" in t || "monitoring" in t) out.add(Service.KAMERY)
        if ("pomp" in t) out.add(Service.POMPA)
        if ("oględz" in t || "ogledz" in t) out.add(Service.OGLEDZINY)
        if (out.isEmpty()) out.add(Service.INNE)
        return out
    }

    /** Jednorazowy import: wpisy z głównego kalendarza (od dziś, 2 lata do przodu) -> zlecenia. Nie nadpisuje istniejących. */
    fun import(store: Store, token: String): Int {
        val from = LocalDate.now()
        val zone = java.time.ZoneId.of("Europe/Warsaw")
        val fmt = java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME
        val min = fmt.format(from.atStartOfDay(zone))
        val max = fmt.format(from.plusYears(2).atStartOfDay(zone))
        val existing = store.jobs.map { it.id }.toSet()
        var added = 0
        var page: String? = null
        do {
            val b = "$API/calendars/primary/events".toHttpUrl().newBuilder()
                .addQueryParameter("timeMin", min).addQueryParameter("timeMax", max)
                .addQueryParameter("singleEvents", "true").addQueryParameter("orderBy", "startTime")
                .addQueryParameter("maxResults", "250")
            if (page != null) b.addQueryParameter("pageToken", page)
            val r = req(token, "GET", b.build().toString())
            if (r.code !in 200..299) fail(r)
            val o = JSONObject(r.body)
            val items = o.optJSONArray("items")
            for (i in 0 until (items?.length() ?: 0)) {
                val e = items!!.getJSONObject(i)
                if (e.optString("status") == "cancelled") continue
                val st = e.optJSONObject("start") ?: continue
                val en = e.optJSONObject("end")
                val allDay = st.has("date")
                val start = (if (allDay) st.optString("date") else st.optString("dateTime").take(10))
                    .takeIf { it.length == 10 }?.let { LocalDate.parse(it) } ?: continue
                var days = 1.0
                if (allDay && en != null) {
                    val endEx = LocalDate.parse(en.optString("date", start.plusDays(1).toString()))
                    var n = 0; var d = start
                    while (d.isBefore(endEx)) { if (Planner.isWorkday(d)) n++; d = d.plusDays(1) }
                    days = n.coerceAtLeast(1).toDouble()
                }
                val title = e.optString("summary").ifBlank { "Wpis z kalendarza" }
                val desc = e.optString("description")
                val id = java.util.UUID.nameUUIDFromBytes(("gcal:" + e.optString("id")).toByteArray()).toString()
                if (id in existing) continue
                store.save(Job(
                    id = id,
                    address = e.optString("location"),
                    services = guessServices("$title $desc"),
                    scope = if (desc.isBlank()) title else "$title\n$desc",
                    start = start,
                    days = days,
                    status = Status.UMOWIONE,
                ))
                added++
            }
            page = o.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return added
    }
}
