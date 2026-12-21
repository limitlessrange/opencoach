package dev.opencoach.core.body

import dev.opencoach.core.model.BodyPart
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.ObjectMapper
import java.nio.file.Files
import java.nio.file.Path

/** ADR 0009 section 1: the enum equals docs/adr/0009-body-parts.json (id, region, view, side), in order. */
class BodyPartCatalogueTest {
    private data class Entry(val id: String, val region: String, val view: String, val side: String?)

    @Test
    fun `body parts equal the catalogue json in order, including region view and side`() {
        val parts = ObjectMapper().readTree(Files.readString(Path.of("../../docs/adr/0009-body-parts.json")))["parts"].toList()
        val json = parts.map { p ->
            Entry(p["id"].asString(), p["region"].asString(), p["view"].asString(), p["side"].takeUnless { it.isNull }?.asString())
        }
        assertThat(json).isNotEmpty()
        val code = BodyPart.entries.map { Entry(it.id, it.region, it.view.name.lowercase(), it.side?.name?.lowercase()) }
        assertThat(code).isEqualTo(json)
    }
}
