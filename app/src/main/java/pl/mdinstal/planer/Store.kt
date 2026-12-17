package pl.mdinstal.planer

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** Każdy klient i zlecenie w osobnym pliku JSON, pod przyszłą synchronizację z Dyskiem. */
class Store(context: Context) {
    private val jobDir = File(context.filesDir, "data/jobs").apply { mkdirs() }
    private val clientDir = File(context.filesDir, "data/clients").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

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
        val j = job.copy(updatedAt = System.currentTimeMillis())
        write(File(jobDir, "${j.id}.json"), toJson(j))
        jobs.removeAll { it.id == j.id }
        if (!j.deleted) jobs.add(j)
    }

    fun save(client: Client) {
        val c = client.copy(updatedAt = System.currentTimeMillis())
        write(File(clientDir, "${c.id}.json"), toJson(c))
        clients.removeAll { it.id == c.id }
        if (!c.deleted) clients.add(c)
    }

    fun client(id: String) = clients.firstOrNull { it.id == id }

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
        .put("helpers", JSONObject().also { h -> j.helpers.forEach { h.put(it.key.name, it.value) } })
        .put("finishedOn", j.finishedOn?.toString() ?: "")
        .put("updatedAt", j.updatedAt).put("deleted", j.deleted)

    private fun services(s: String) =
        s.split(",").filter { it.isNotEmpty() }.map { Service.valueOf(it) }.toSet()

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
            helpers = Helper.entries.filter { helpers.has(it.name) }
                .associateWith { helpers.getBoolean(it.name) },
            finishedOn = date(o.optString("finishedOn")),
            updatedAt = o.optLong("updatedAt"),
            deleted = o.optBoolean("deleted"),
        )
    }
}
