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
    private fun lastDay(start: LocalDate, days: Double): LocalDate {
        var left = Math.ceil(days).toInt().coerceAtLeast(1)
        var d = start
        while (true) {
            if (Planner.isWorkday(d)) left--
            if (left <= 0) return d
            d = d.plusDays(1)
        }
    }

    private fun eventId(jobId: String) = "mdp" + jobId.replace("-", "").lowercase()

    private fun event(store: Store, j: Job): JSONObject {
        val last = lastDay(j.start!!, j.days)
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
}
