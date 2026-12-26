package dev.opencoach.app.account

import org.slf4j.LoggerFactory
import tools.jackson.databind.json.JsonMapper
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** What `account.json` says of the person; `role` is `ADMIN` or `USER`. */
data class AccountInfo(val id: Long, val username: String, val role: String, val createdAt: Instant) {
    override fun toString() = "AccountInfo(redacted)"
}

enum class ExportLanguage {
    NL, EN;

    companion object {
        /** `lang` missing or unknown is Dutch (ADR 0049 section 1.3). */
        fun of(value: Any?): ExportLanguage = if (value == "en") EN else NL
    }
}

/**
 * The export stopped halfway. The message names the class of the failure and nothing else (a driver message can hold a value of a row), and
 * there is no cause and no stack trace to log: what the exception carries is safe to print.
 */
class ExportAbortedException(failure: Throwable) : RuntimeException("The export stopped: ${failure.javaClass.simpleName}", null, false, false)

/**
 * Writes the person's own data as a ZIP (ADR 0049 section 1.2), on the caller's thread, straight to [OwnData] reads and the sink: one table, one
 * FIT file or one screenshot in memory at a time, no temporary file.
 *
 * An error halfway never ends the ZIP: the central directory would make the half a valid-looking archive. The sink is sealed, the archive is
 * released into the sealed sink, and [ExportAbortedException] leaves the caller to end the connection.
 */
class AccountExporter(
    private val data: OwnData,
    private val clock: Clock,
    private val zone: ZoneId,
    private val serverVersion: String,
) {
    /** `opencoach-<yyyy-mm-dd>.zip`, the date in the server's zone. */
    fun fileName(): String = "opencoach-${today()}.zip"

    fun export(user: AccountInfo, language: ExportLanguage, sink: OutputStream) {
        val guarded = GuardedOut(sink)
        val zip = ZipOutputStream(guarded)
        val counts = Counts()
        try {
            data.snapshot(user.id) { reader -> write(zip, reader, user, language, counts) }
            zip.close()
            guarded.flush()
        } catch (e: Throwable) { // also an Error (OutOfMemoryError on a huge FIT file): the connection must end, never look whole
            guarded.sealed = true
            runCatching { zip.close() }
            log.warn("Export of user {} stopped after {} tables, {} bytes: {}", user.id, counts.tables, guarded.bytes, e.javaClass.simpleName)
            throw ExportAbortedException(e)
        }
        log.info(
            "Exported user {}: {} tables, {} FIT files, {} screenshots, {} bytes",
            user.id, counts.tables, counts.fit, counts.screenshots, guarded.bytes,
        )
    }

    private fun write(zip: ZipOutputStream, reader: OwnDataReader, user: AccountInfo, language: ExportLanguage, counts: Counts) {
        val exportedAt = clock.instant()
        entry(zip, if (language == ExportLanguage.EN) "README.txt" else "LEESMIJ.txt") { it.write(readme(user, language).toByteArray(Charsets.UTF_8)) }
        entry(zip, "account.json") {
            val json = linkedMapOf(
                "username" to user.username,
                "role" to user.role,
                "createdAt" to user.createdAt.toString(),
                "exportedAt" to exportedAt.toString(),
                "server" to serverVersion,
            )
            it.write(JSON.writeValueAsBytes(json))
        }
        for (table in OwnTables.EXPORTED) {
            entry(zip, "data/${table.name}.json") { out ->
                out.write('['.code)
                var first = true
                reader.rows(table) { row ->
                    if (!first) out.write(','.code)
                    first = false
                    out.write(row.toByteArray(Charsets.UTF_8))
                }
                out.write(']'.code)
            }
            counts.tables++
        }
        for (id in reader.fitActivityIds()) {
            val bytes = reader.fit(id) ?: continue
            entry(zip, "fit/$id.fit") { it.write(bytes) }
            counts.fit++
        }
        for (id in reader.screenshotIds()) {
            val bytes = reader.screenshot(id) ?: continue
            entry(zip, "feedback/$id.jpg") { it.write(bytes) }
            counts.screenshots++
        }
    }

    private fun entry(zip: ZipOutputStream, name: String, body: (OutputStream) -> Unit) {
        val entry = ZipEntry(name)
        entry.time = clock.millis()
        zip.putNextEntry(entry)
        val out = BufferedOutputStream(zip, BUFFER)
        body(out)
        out.flush()
        zip.closeEntry()
    }

    private fun readme(user: AccountInfo, language: ExportLanguage): String {
        val lines = if (language == ExportLanguage.EN) README_EN else README_NL
        return lines.joinToString("\n", postfix = "\n") {
            it.replace("{name}", user.username).replace("{date}", today().toString()).replace("{server}", serverVersion)
        }
    }

    private fun today(): LocalDate = LocalDate.now(clock.withZone(zone))

    private class Counts {
        var tables = 0
        var fit = 0
        var screenshots = 0
    }

    /** Passes bytes on until [sealed]; counts what went out. [close] leaves the response open: the response is not ours to close. */
    private class GuardedOut(private val target: OutputStream) : OutputStream() {
        @Volatile var sealed = false
        var bytes = 0L
            private set

        override fun write(b: Int) {
            if (sealed) return
            target.write(b)
            bytes++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (sealed) return
            target.write(b, off, len)
            bytes += len
        }

        override fun flush() {
            if (!sealed) target.flush()
        }
    }

    private companion object {
        const val BUFFER = 16 * 1024
        val log = LoggerFactory.getLogger(AccountExporter::class.java)
        val JSON: JsonMapper = JsonMapper.builder().build()

        // ADR 0049 section 1.5 (zip.1 to zip.5).
        val README_NL = listOf(
            "Dit zijn de gegevens van {name} op de OpenCoach-server, gemaakt op {date} met versie {server}.",
            "data: per onderwerp een bestand met je gegevens, in JSON. Tijden zijn in UTC.",
            "fit: de trainingsbestanden van je horloge, voor zover de server ze nog heeft. Andere sportapps kunnen ze openen.",
            "feedback: schermafbeeldingen die je bij feedback stuurde.",
            "Niet in dit bestand: wachtwoorden, sleutels, de geheime links van je agenda's, de apparaten waarop je bent ingelogd en de adressen voor je meldingen.",
        )
        val README_EN = listOf(
            "This is the data of {name} on the OpenCoach server, made on {date} with version {server}.",
            "data: one file per subject with your data, in JSON. Times are in UTC.",
            "fit: the workout files of your watch, as far as the server still has them. Other sports apps can open them.",
            "feedback: screenshots you sent with feedback.",
            "Not in this file: passwords, keys, the secret links of your calendars, the devices you are logged in on and the addresses for your notifications.",
        )
    }
}
