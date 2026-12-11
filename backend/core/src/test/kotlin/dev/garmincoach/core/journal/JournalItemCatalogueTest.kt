package dev.garmincoach.core.journal

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.ObjectMapper
import java.nio.file.Files
import java.nio.file.Path

/** ADR 0010 section 1: the enum and the moment label options equal docs/adr/0010-journal-items.json. */
class JournalItemCatalogueTest {
    private val json = ObjectMapper().readTree(Files.readString(Path.of("../../docs/adr/0010-journal-items.json")))

    @Test
    fun `journal items equal the catalogue json in order with group and body-part capability`() {
        val expected = json["items"].toList().map { Triple(it["id"].asString(), it["group"].asString(), it["bodyParts"].asBoolean()) }
        assertThat(expected).isNotEmpty()
        assertThat(JournalItem.entries.map { Triple(it.name, it.group.name, it.bodyParts) }).isEqualTo(expected)
    }

    @Test
    fun `journal groups equal the catalogue json in order`() {
        assertThat(JournalGroup.entries.map { it.name }).isEqualTo(json["groups"].toList().map { it["id"].asString() })
    }

    @Test
    fun `moment label options equal the catalogue json per kind`() {
        val options = json["momentLabelOptions"]
        MomentKind.entries.forEach { kind ->
            assertThat(MomentRules.LABEL_OPTIONS.getValue(kind).map { it.name })
                .describedAs(kind.name).isEqualTo(options[kind.name].toList().map { it.asString() })
        }
        assertThat(options.propertyNames().asSequence().toList()).hasSize(MomentKind.entries.size)
    }
}
