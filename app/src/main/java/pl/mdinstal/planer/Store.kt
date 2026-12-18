package pl.mdinstal.planer

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.time.LocalDate

/** Każdy klient i zlecenie w osobnym pliku JSON, pod przyszłą synchronizację z Dyskiem. */
class Store(context: Context) {
    private val jobDir = File(context.filesDir, "data/jobs").apply { mkdirs() }
    private val clientDir = File(context.filesDir, "data/clients").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Motyw: "light", "dark" albo "system". */
    var theme by mutableStateOf(prefs.getString("theme", "system").orEmpty().ifBlank { "system" })
        private set
    fun chooseTheme(value: String) { theme = value; prefs.edit().putString("theme", value).apply() }

    /** Kto korzysta z tego telefonu: "Marcin" albo "Daniel" (bez hasła). */
    var user by mutableStateOf(prefs.getString("user", "").orEmpty())
        private set
    fun chooseUser(value: String) { user = value; prefs.edit().putString("user", value).apply() }

    /** Wywoływane po każdej zmianie danych (np. synchronizacja z Dyskiem). */
    var onChanged: (() -> Unit)? = null

    val jobs = mutableStateListOf<Job>()
    val clients = mutableStateListOf<Client>()

    init {
        jobs.addAll(read(jobDir, ::jobFrom).filter { !it.deleted })
        clients.addAll(read(clientDir, ::clientFrom).filter { !it.deleted })
    }

    private fun <T> read(dir: File, parse: (JSONObject) -> T): List<T> =
        dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
            runCatching { parse(JSONObject(AtomicFile(f).readFully().decodeToString())) }.getOrNull()
        }

    private fun write(file: File, json: JSONObject) {
        val atomic = AtomicFile(file)
        val out = atomic.startWrite()
        try {
            out.write(json.toString().encodeToByteArray())
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
    }

    fun save(job: Job) {
        val j = job.copy(updatedAt = System.currentTimeMillis(), updatedBy = user, createdBy = job.createdBy.ifBlank { user })
        write(File(jobDir, "${j.id}.json"), toJson(j))
        jobs.removeAll { it.id == j.id }
        if (!j.deleted) jobs.add(j)
        onChanged?.invoke()
    }

    fun save(client: Client) {
        val c = client.copy(updatedAt = System.currentTimeMillis())
        write(File(clientDir, "${c.id}.json"), toJson(c))
        clients.removeAll { it.id == c.id }
        if (!c.deleted) clients.add(c)
        onChanged?.invoke()
    }

    fun getPref(key: String): String = prefs.getString(key, "").orEmpty()
    fun setPref(key: String, value: String) = prefs.edit().putString(key, value).apply()

    private fun rawAll(dir: File): List<JSONObject> =
        dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
            runCatching { JSONObject(AtomicFile(f).readFully().decodeToString()) }.getOrNull()
        }

    /** Scala dane z Dysku z lokalnymi (wygrywa nowszy updatedAt, usunięte też się synchronizują). Zwraca scalony JSON. */
    fun mergeRemote(remote: JSONObject?): JSONObject {
        val result = JSONObject()
        for ((key, dir) in listOf("jobs" to jobDir, "clients" to clientDir)) {
            val byId = linkedMapOf<String, JSONObject>()
            rawAll(dir).forEach { byId[it.getString("id")] = it }
            val arr = remote?.optJSONArray(key)
            for (i in 0 until (arr?.length() ?: 0)) {
                val r = arr!!.getJSONObject(i)
                val id = r.getString("id")
                val l = byId[id]
                if (l == null || r.optLong("updatedAt") > l.optLong("updatedAt")) {
                    byId[id] = r
                    write(File(dir, "$id.json"), r)
                }
            }
            val out = JSONArray()
            byId.values.forEach { out.put(it) }
            result.put(key, out)
        }
        return result
    }

    /** Ponowne wczytanie z plików (po scaleniu z Dyskiem). */
    fun reload() {
        val j = read(jobDir, ::jobFrom).filter { !it.deleted }
        val c = read(clientDir, ::clientFrom).filter { !it.deleted }
        jobs.clear(); jobs.addAll(j)
        clients.clear(); clients.addAll(c)
    }

    /** Kogo dotyczy zlecenie: klient, a przy oględzinach wpisany kontakt. */
    fun who(job: Job): String =
        client(job.clientId)?.name?.takeIf { it.isNotBlank() } ?: job.contactName.ifBlank { "Bez klienta" }

    fun client(id: String) = clients.firstOrNull { it.id == id }

    /** Adres osoby od faktur i nazwa nabywcy do maila z prośbą o FS. */
    var fsEmail: String
        get() = prefs.getString("fs_email", "").orEmpty()
        set(v) = prefs.edit().putString("fs_email", v.trim()).apply()
    var fsBuyer: String
        get() = prefs.getString("fs_buyer", "GeoEco").orEmpty()
        set(v) = prefs.edit().putString("fs_buyer", v).apply()

    fun phone(helper: Helper): String = prefs.getString("phone_${helper.name}", "").orEmpty()
    fun setPhone(helper: Helper, phone: String) =
        prefs.edit().putString("phone_${helper.name}", phone).apply()

    private fun toJson(c: Client) = JSONObject()
        .put("id", c.id).put("name", c.name).put("phone", c.phone).put("address", c.address)
        .put("notes", c.notes).put("updatedAt", c.updatedAt).put("deleted", c.deleted)

    private fun clientFrom(o: JSONObject) = Client(
        o.getString("id"), o.optString("name"), o.optString("phone"), o.optString("address"),
        o.optString("notes"), o.optLong("updatedAt"), o.optBoolean("deleted"),
    )

    private fun toJson(j: Job) = JSONObject()
        .put("id", j.id).put("clientId", j.clientId).put("address", j.address)
        .put("services", j.services.joinToString(",") { it.name })
        .put("done", j.done.joinToString(",") { it.name })
        .put("scope", j.scope).put("start", j.start?.toString() ?: "").put("days", j.days)
        .put("status", j.status.name).put("priceNet", j.priceNet ?: -1L).put("settled", j.settled)
        .put("materials", j.materials).put("materialsOrdered", j.materialsOrdered)
        .put("createdBy", j.createdBy).put("updatedBy", j.updatedBy)
        .put("doneBy", j.doneBy.entries.joinToString(",") { "${it.key}=${it.value}" })
        .put("contactName", j.contactName).put("contactPhone", j.contactPhone).put("saturday", j.saturday).put("lat", j.lat?.toString() ?: "").put("lon", j.lon?.toString() ?: "")
        .put("helpers", JSONObject().also { h -> j.helpers.forEach { h.put(it.key.name, it.value) } })
        .put("finishedOn", j.finishedOn?.toString() ?: "")
        .put("updatedAt", j.updatedAt).put("deleted", j.deleted)

    private fun services(s: String) =
        s.split(",").filter { it.isNotEmpty() }.mapNotNull { runCatching { Service.valueOf(it) }.getOrNull() }.toSet()

    private fun date(s: String) = s.takeIf { it.isNotEmpty() }?.let(LocalDate::parse)

    private fun jobFrom(o: JSONObject): Job {
        val helpers = o.optJSONObject("helpers") ?: JSONObject()
        return Job(
            id = o.getString("id"),
            clientId = o.optString("clientId"),
            address = o.optString("address"),
            services = services(o.optString("services")),
            done = services(o.optString("done")),
            scope = o.optString("scope"),
            start = date(o.optString("start")),
            days = o.optDouble("days", 1.0),
            status = Status.valueOf(o.getString("status")),
            priceNet = o.optLong("priceNet", -1).takeIf { it >= 0 },
            settled = o.optBoolean("settled"),
            materials = o.optString("materials"),
            materialsOrdered = o.optBoolean("materialsOrdered"),
            createdBy = o.optString("createdBy"),
            updatedBy = o.optString("updatedBy"),
            doneBy = o.optString("doneBy").split(",").filter { it.contains("=") }
                .associate { it.substringBefore("=") to it.substringAfter("=") },
            saturday = o.optBoolean("saturday"),
            contactName = o.optString("contactName"),
            contactPhone = o.optString("contactPhone"),
            lat = o.optString("lat").toDoubleOrNull(),
            lon = o.optString("lon").toDoubleOrNull(),
            helpers = Helper.entries.filter { helpers.has(it.name) }
                .associateWith { helpers.getBoolean(it.name) },
            finishedOn = date(o.optString("finishedOn")),
            updatedAt = o.optLong("updatedAt"),
            deleted = o.optBoolean("deleted"),
        )
    }
}
