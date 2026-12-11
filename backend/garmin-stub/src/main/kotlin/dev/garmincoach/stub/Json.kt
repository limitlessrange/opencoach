package dev.garmincoach.stub

import com.fasterxml.jackson.annotation.JsonFormat
import com.fasterxml.jackson.annotation.JsonInclude
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.time.LocalDateTime

/**
 * Serializes the generated Garmin models the way Garmin sends them (the client's Jackson configuration plus the
 * deviations of ADR 0003): date-times without an offset as `yyyy-MM-dd'T'HH:mm:ss.S` (D1), string dates, and no
 * property for a null field. Epoch-millisecond sleep timestamps (D2) and D3-D6 come out of the generated types.
 */
internal object Json {
    const val LOCAL_DATE_TIME_PATTERN = "yyyy-MM-dd'T'HH:mm:ss.S"

    private val mapper: JsonMapper = JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .changeDefaultPropertyInclusion { it.withValueInclusion(JsonInclude.Include.NON_NULL) }
        .withConfigOverride(LocalDateTime::class.java) { it.format = JsonFormat.Value.forPattern(LOCAL_DATE_TIME_PATTERN) }
        .build()

    fun bytes(value: Any): ByteArray = mapper.writeValueAsBytes(value)
}
