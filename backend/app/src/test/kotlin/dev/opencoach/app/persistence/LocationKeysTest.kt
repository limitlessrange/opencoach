package dev.opencoach.app.persistence

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper

/** ADR 0046 section 2.3: every key that names a latitude or longitude, and `locationName`, at any depth; nothing else. */
class LocationKeysTest {

    private val json = JsonMapper.builder().build()

    @Test
    fun `start and end coordinates, the place name and the same keys inside summaryDTO and every split are taken out`() {
        val raw = """
            {"activityId":7,"startLatitude":52.1,"startLongitude":5.2,"endLatitude":52.2,"endLongitude":5.3,"locationName":"Utrecht","distance":5000.5,
             "summaryDTO":{"startLatitude":52.1,"startLongitude":5.2,"duration":1800,"LocationName":"x"},
             "splitSummaries":[{"startLatitude":1.0,"endLongitude":2.0,"distance":1000},{"noteLATITUDE":3,"distance":2000}],
             "metadataDTO":{"deep":{"deeper":[{"beginLongitudeE7":1,"keep":true}]}}}
        """.trimIndent()

        val stripped = json.readTree(LocationKeys.strip(raw))

        assertThat(stripped.toString().lowercase()).doesNotContain("latitude", "longitude", "locationname")
        assertThat(stripped.path("activityId").asInt()).isEqualTo(7)
        assertThat(stripped.path("distance").asDouble()).isEqualTo(5000.5)
        assertThat(stripped.path("summaryDTO").path("duration").asInt()).isEqualTo(1800)
        assertThat((0..1).map { stripped.path("splitSummaries")[it].path("distance").asInt() }).containsExactly(1000, 2000)
        assertThat(stripped.path("metadataDTO").path("deep").path("deeper")[0].path("keep").asBoolean()).isTrue()
    }

    @Test
    fun `a document without such a key is returned as the very same text, and a value that only mentions one is left alone`() {
        val plain = """{"activityId":7,"distance": 5000.50,"name":"Evening run"}"""
        val mention = """{"description":"my latitude and longitude, locationName","distance": 1.50}"""

        assertThat(LocationKeys.strip(plain)).isSameAs(plain)
        assertThat(LocationKeys.strip(mention)).isSameAs(mention)
        assertThat(LocationKeys.strip("not json at all, latitude")).isEqualTo("not json at all, latitude")
    }
}
