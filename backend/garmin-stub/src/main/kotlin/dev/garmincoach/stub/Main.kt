package dev.garmincoach.stub

import java.time.Clock
import java.time.DateTimeException
import java.time.ZoneId
import kotlin.system.exitProcess

/** Default seed: any fixed number; the data is the same on every start unless `STUB_SEED` says otherwise. */
internal const val DEFAULT_SEED = 20_260_101L
private const val DEFAULT_PORT = 8090
private const val DEFAULT_BIND = "127.0.0.1"

/** The settings of one start. [parse] rejects an invalid value instead of silently using the default. */
internal data class StubSettings(val bind: String, val port: Int, val seed: Long, val zone: ZoneId, val scenario: StubScenario = StubScenario.DEFAULT) {
    companion object {
        /** @throws IllegalArgumentException with a message naming the variable and the value. */
        fun parse(env: Map<String, String>): StubSettings {
            fun value(name: String) = env[name]?.takeIf { it.isNotBlank() }
            val port = value("STUB_PORT")?.let {
                it.toIntOrNull()?.takeIf { p -> p in 0..65_535 } ?: throw IllegalArgumentException("STUB_PORT must be a port number (0-65535), got '$it'")
            } ?: DEFAULT_PORT
            val seed = value("STUB_SEED")?.let {
                it.toLongOrNull() ?: throw IllegalArgumentException("STUB_SEED must be a whole number, got '$it'")
            } ?: DEFAULT_SEED
            val zone = value("STUB_ZONE")?.let {
                try {
                    ZoneId.of(it)
                } catch (_: DateTimeException) {
                    throw IllegalArgumentException("STUB_ZONE must be a time zone id such as Europe/Amsterdam, got '$it'")
                }
            } ?: ZoneId.systemDefault()
            val scenario = value("STUB_SCENARIO")?.let { name ->
                StubScenario.entries.firstOrNull { it.id == name }
                    ?: throw IllegalArgumentException("STUB_SCENARIO must be one of ${StubScenario.entries.joinToString { it.id }}, got '$name'")
            } ?: StubScenario.DEFAULT
            return StubSettings(value("STUB_BIND") ?: DEFAULT_BIND, port, seed, zone, scenario)
        }
    }
}

/**
 * Starts the stub (ADR 0006). Settings come from the environment:
 * `STUB_PORT` (8090), `STUB_BIND` (127.0.0.1; the container sets 0.0.0.0), `STUB_SEED` (fixed), `STUB_ZONE` (system zone), `STUB_SCENARIO` (default | rest-paid-off | good-day | night-pending | new | no-training, ADR 0014 section 7; fitter | watch | early-watch, ADR 0020 section 9; long-day, B5 proposal section 10).
 * An invalid value stops the start with a message.
 */
fun main() {
    val settings = try {
        StubSettings.parse(System.getenv())
    } catch (e: IllegalArgumentException) {
        System.err.println("garmin-stub: ${e.message}")
        exitProcess(2)
    }
    val server = StubServer(settings.seed, settings.zone, Clock.systemUTC(), settings.bind, settings.port, settings.scenario).start()
    Runtime.getRuntime().addShutdownHook(Thread { server.close() })
    println("Synthetic Garmin stub listening on ${settings.bind}:${server.port} (seed ${settings.seed}, zone ${settings.zone}, scenario ${settings.scenario.id}). All data is made up.")
}
