package dev.opencoach.app.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml
import java.nio.file.Files
import java.nio.file.Path

/**
 * ADR 0046 §1.1 and §1.3 against the real `deploy/compose.yml`: what someone who self-hosts gets without doing anything.
 * The compose file is the lead's; this test only reads it.
 */
class ServerComposeTest {
    private val compose: Path = Path.of("../../deploy/compose.yml")

    @Suppress("UNCHECKED_CAST")
    private val yaml = Yaml().load<Map<String, Any?>>(Files.readString(compose))

    @Suppress("UNCHECKED_CAST")
    private val services = yaml["services"] as Map<String, Map<String, Any?>>

    private fun service(name: String): Map<String, Any?> = checkNotNull(services[name]) { "no service $name" }

    private fun Map<String, Any?>.strings(key: String): List<String> = (this[key] as? List<*>).orEmpty().map { it.toString() }

    @Test
    fun `every published port answers on this machine only unless the host sets an address`() {
        val ports = services.mapValues { (_, service) -> service.strings("ports") }.filterValues { it.isNotEmpty() }

        assertThat(ports).isEqualTo(
            mapOf(
                "backend" to listOf("\${OPENCOACH_BACKEND_BIND:-127.0.0.1}:30234:8080"),
                "frontend" to listOf("\${OPENCOACH_BIND:-127.0.0.1}:30233:3000"),
            ),
        )
        assertThat(services.filterValues { "network_mode" in it }).isEmpty()
    }

    @Test
    fun `the database shares a network with the backend only and that network has no way out`() {
        assertThat(service("postgres").strings("networks")).containsExactly("db")
        assertThat(services.filterValues { "db" in it.strings("networks") }.keys).containsExactlyInAnyOrder("postgres", "backend")
        // The backend still needs the other one: Garmin, the model and Mealie are outside.
        assertThat(service("backend").strings("networks")).containsExactlyInAnyOrder("default", "db")
        assertThat(((yaml["networks"] as Map<*, *>)["db"] as Map<*, *>)["internal"]).isEqualTo(true)
    }

    @Test
    fun `backend and frontend run read-only, without capabilities and without new privileges`() {
        for (name in listOf("backend", "frontend")) {
            val service = service(name)
            assertThat(service["read_only"]).describedAs("$name read_only").isEqualTo(true)
            assertThat(service.strings("tmpfs")).describedAs("$name tmpfs").containsExactly("/tmp")
            assertThat(service.strings("cap_drop")).describedAs("$name cap_drop").containsExactly("ALL")
            assertThat(service.strings("cap_add")).describedAs("$name cap_add").isEmpty()
            assertThat(service.strings("security_opt")).describedAs("$name security_opt").containsExactly("no-new-privileges:true")
            assertThat(service["privileged"]).describedAs("$name privileged").isNull()
        }
    }
}
