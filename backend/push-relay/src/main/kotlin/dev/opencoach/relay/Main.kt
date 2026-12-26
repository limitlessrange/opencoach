package dev.opencoach.relay

import java.io.IOException
import java.time.Clock
import java.time.Duration
import kotlin.system.exitProcess

/** How long a request may take to arrive: a sender that is slower can't hold a thread longer (JDK `sun.net.httpserver.maxReqTime`, in seconds). */
internal const val MAX_REQUEST_SECONDS = 3

/** The most connections the JDK server keeps open at once (`jdk.httpserver.maxConnections`); it closes a new one over that. */
internal const val MAX_CONNECTIONS = 500

/** The most bytes the JDK server reads of one request's headers (`sun.net.httpserver.maxReqHeaderSize`); a request with more is refused. */
internal const val MAX_REQUEST_HEADER_BYTES = 16_384

/** A call to Apple does not start with less than this left of the 7 seconds: the answer would come too late and the push twice. */
internal val MINIMUM_LEFT: Duration = Duration.ofMillis(500)

/** How long SIGTERM waits for requests that are running. */
internal const val STOP_SECONDS = 10

/**
 * Starts the relay (ADR 0050 §3). Settings come from the environment: `RELAY_APNS_KEY_FILE`, `RELAY_APNS_KEY_ID`, `RELAY_APNS_TEAM_ID`,
 * `RELAY_APNS_TOPIC` (all four required), `RELAY_APNS_HOST` (default Apple's production origin), `RELAY_CLIENT_ADDRESS_HEADER`,
 * `RELAY_BIND` (127.0.0.1; the image sets 0.0.0.0), `RELAY_PORT` (8095). A missing or wrong one stops the start with a line that names it.
 */
fun main() {
    // Before the first HttpServer: the JDK reads this once, when its server classes load.
    System.setProperty("sun.net.httpserver.maxReqTime", MAX_REQUEST_SECONDS.toString())
    System.setProperty("jdk.httpserver.maxConnections", MAX_CONNECTIONS.toString())
    System.setProperty("sun.net.httpserver.maxReqHeaderSize", MAX_REQUEST_HEADER_BYTES.toString())
    val clock = Clock.systemUTC()
    val log = RelayLog(clock)
    val settings = try {
        RelaySettings.parse(System.getenv())
    } catch (e: SettingsException) {
        System.err.println("push-relay: ${e.message}")
        exitProcess(2)
    }
    val tokens = ProviderTokens(settings.keyId, settings.teamId, clock, settings.key::sign)
    val server = try {
        RelayServer(
            settings.bind, settings.port, AppleClient(settings.appleOrigin, settings.topic, tokens, clock, minimumLeft = MINIMUM_LEFT, say = log::info),
            tokens::canSign, Limits(clock), clock, log, settings.clientAddressHeader,
        ).start()
    } catch (_: IOException) {
        System.err.println("push-relay: cannot listen on RELAY_BIND and RELAY_PORT")
        exitProcess(2)
    }
    Runtime.getRuntime().addShutdownHook(Thread { server.stop(STOP_SECONDS) })
    log.info("push relay listening on ${settings.bind}:${server.port}, Apple at ${settings.appleOrigin}")
}
