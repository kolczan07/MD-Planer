package pl.mdinstal.planer

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDate

/** Protokół odbioru prac jako PDF (do podpisu i wysłania klientowi). */
object Protocol {
    private const val W = 595
    private const val H = 842
    private const val M = 40f

    fun create(context: Context, store: Store, job: Job): File {
        val doc = PdfDocument()
        val normal = Paint().apply { textSize = 11f; isAntiAlias = true }
        val bold = Paint(normal).apply { typeface = Typeface.DEFAULT_BOLD }
        val title = Paint(bold).apply { textSize = 18f }
        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
        var y = M + 10

        fun newPageIfNeeded(need: Float) {
            if (y + need > H - M) {
                doc.finishPage(page)
                pageNo++
                page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
                y = M + 10
            }
        }
        fun line(text: String, paint: Paint = normal, gap: Float = 16f) {
            val width = W - 2 * M
            var rest = text
            if (rest.isEmpty()) { y += gap; return }
            while (rest.isNotEmpty()) {
                val n = paint.breakText(rest, true, width, null).coerceAtLeast(1)
                val cut = if (n < rest.length) (rest.lastIndexOf(' ', n - 1).takeIf { it > 0 } ?: n) else n
                newPageIfNeeded(gap)
                page.canvas.drawText(rest.substring(0, cut).trimEnd(), M, y, paint)
                y += gap
                rest = rest.substring(cut).trimStart()
            }
        }

        val client = store.client(job.clientId)
        line("Protokół odbioru prac", title, 28f)
        line("MD-INSTAL Marcin Kołak Daniel Ostolski s.c.")
        line("Data: ${(job.finishedOn ?: LocalDate.now()).pl()}")
        line("")
        line("Zleceniodawca: ${client?.name ?: "-"}", bold)
        if (!client?.phone.isNullOrBlank()) line("Telefon: ${client?.phone}")
        line("Adres obiektu: ${job.address.ifBlank { client?.address.orEmpty() }.ifBlank { "-" }}")
        line("")
        line("Zakres prac", bold)
        job.services.sortedBy { it.ordinal }.forEach {
            line("${if (it in job.done) "[x]" else "[ ]"} ${it.label}")
        }
        if (job.scope.isNotBlank()) { line(""); line(job.scope) }

        job.services.sortedBy { it.ordinal }.forEach { service ->
            val items = CHECKLISTS[service].orEmpty()
            if (items.isNotEmpty()) {
                line("")
                line("${service.label} - lista kontrolna", bold)
                items.forEach { line("${if (checkKey(service, it) in job.checks) "[x]" else "[ ]"} ${it.text}") }
            }
        }
        job.priceNet?.let { line(""); line("Uzgodniona cena netto: ${money(it)}", bold) }
        line("")
        line("Uwagi: ______________________________________________")
        line("")
        newPageIfNeeded(80f)
        y += 40
        page.canvas.drawLine(M, y, M + 200, y, normal)
        page.canvas.drawLine(W - M - 200, y, W - M, y, normal)
        y += 14
        page.canvas.drawText("Wykonawca", M, y, normal)
        page.canvas.drawText("Zleceniodawca", W - M - 200, y, normal)
        doc.finishPage(page)

        val dir = File(context.cacheDir, "protocols").apply { mkdirs() }
        val name = "Protokol-${(client?.name ?: "zlecenie").replace(Regex("[^A-Za-z0-9ĄąĆćĘęŁłŃńÓóŚśŹźŻż]+"), "_")}.pdf"
        val file = File(dir, name)
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        return file
    }

    fun share(context: Context, store: Store, job: Job) {
        val file = create(context, store, job)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(Intent.createChooser(send, "Protokół odbioru").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
