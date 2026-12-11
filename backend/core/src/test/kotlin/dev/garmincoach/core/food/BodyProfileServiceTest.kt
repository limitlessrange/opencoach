package dev.garmincoach.core.food

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.manual.FakeBodyProfiles
import dev.garmincoach.core.planner.clockAt
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0033 sections 5.4 and 9: the ranges of the body data, the check order and the under-18 refusal. */
class BodyProfileServiceTest {
    private val today = LocalDate.of(2026, 12, 5)
    private val profiles = FakeBodyProfiles()
    private val service = BodyProfileService(profiles, clockAt(today, "09:00"), ZoneOffset.UTC)
    private val valid = BodyDraft(178, 1988, "UNSAID", "SITTING")

    private fun field(draft: BodyDraft): BodyField? = try {
        service.save(TEST_USER, draft)
        null
    } catch (e: InvalidBodyException) {
        e.field
    }

    @Test
    fun `a valid form is stored and returned`() {
        val saved = service.save(TEST_USER, valid)

        assertThat(saved.heightCm).isEqualTo(178)
        assertThat(saved.birthYear).isEqualTo(1988)
        assertThat(saved.sex).isEqualTo(BodySex.UNSAID)
        assertThat(saved.activity).isEqualTo(BodyActivity.SITTING)
        assertThat(service.find(TEST_USER)).isEqualTo(saved)
    }

    @Test
    fun `height is 120 to 230 cm`() {
        assertThat(field(valid.copy(heightCm = 119))).isEqualTo(BodyField.HEIGHT_CM)
        assertThat(field(valid.copy(heightCm = 120))).isNull()
        assertThat(field(valid.copy(heightCm = 230))).isNull()
        assertThat(field(valid.copy(heightCm = 231))).isEqualTo(BodyField.HEIGHT_CM)
        assertThat(field(valid.copy(heightCm = null))).isEqualTo(BodyField.HEIGHT_CM)
    }

    @Test
    fun `the birth year gives an age up to 100, and a year in the future is invalid`() {
        assertThat(field(valid.copy(birthYear = 1926))).isNull()
        assertThat(field(valid.copy(birthYear = 1925))).isEqualTo(BodyField.BIRTH_YEAR)
        assertThat(field(valid.copy(birthYear = 2027))).isEqualTo(BodyField.BIRTH_YEAR)
        assertThat(field(valid.copy(birthYear = null))).isEqualTo(BodyField.BIRTH_YEAR)
    }

    @Test
    fun `sex and activity are one of their values, all four are required`() {
        assertThat(field(valid.copy(sex = null))).isEqualTo(BodyField.SEX)
        assertThat(field(valid.copy(sex = "unsaid"))).isEqualTo(BodyField.SEX)
        assertThat(field(valid.copy(activity = null))).isEqualTo(BodyField.ACTIVITY)
        assertThat(field(valid.copy(activity = "LYING"))).isEqualTo(BodyField.ACTIVITY)
    }

    @Test
    fun `fields are checked in the order heightCm, birthYear, sex, activity`() {
        assertThat(field(BodyDraft(null, null, null, null))).isEqualTo(BodyField.HEIGHT_CM)
        assertThat(field(BodyDraft(178, null, null, null))).isEqualTo(BodyField.BIRTH_YEAR)
        assertThat(field(BodyDraft(178, 1988, null, null))).isEqualTo(BodyField.SEX)
        assertThat(field(BodyDraft(178, 1988, "MALE", null))).isEqualTo(BodyField.ACTIVITY)
    }

    @Test
    fun `under 18 by the formula's age is refused after the fields, and nothing is stored`() {
        assertThatThrownBy { service.save(TEST_USER, valid.copy(birthYear = 2009)) }.isInstanceOf(BodyUnder18Exception::class.java)
        assertThatThrownBy { service.save(TEST_USER, valid.copy(birthYear = 2026)) }.isInstanceOf(BodyUnder18Exception::class.java)
        assertThat(field(valid.copy(birthYear = 2009, activity = null))).isEqualTo(BodyField.ACTIVITY)
        assertThat(profiles.rows).isEmpty()
        // 2026 - 2008 = 18
        assertThat(field(valid.copy(birthYear = 2008))).isNull()
    }

    @Test
    fun `a refusal names the field, never the value`() {
        val invalid = runCatching { service.save(TEST_USER, valid.copy(heightCm = 999)) }.exceptionOrNull()
        val minor = runCatching { service.save(TEST_USER, valid.copy(birthYear = 2013)) }.exceptionOrNull()

        assertThat(invalid?.message).contains("heightCm").doesNotContain("999")
        assertThat(minor?.message).doesNotContain("2013")
    }

    @Test
    fun `delete removes the row and is a no-op without one`() {
        service.save(TEST_USER, valid)
        service.delete(TEST_USER)
        service.delete(TEST_USER)

        assertThat(service.find(TEST_USER)).isNull()
    }
}
