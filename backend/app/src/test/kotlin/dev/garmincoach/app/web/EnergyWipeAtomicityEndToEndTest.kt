package dev.garmincoach.app.web

import dev.garmincoach.app.persistence.JdbcDisplayRepository
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.core.energy.StartScreen
import dev.garmincoach.core.energy.StoredDisplay
import dev.garmincoach.core.energy.AccentTheme
import dev.garmincoach.core.energy.ColourMode
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.DisplayRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.delete
import java.time.Instant

/**
 * ADR 0034 section 2.3: "Wis mijn energiegegevens" is ONE transaction. The display repository is a double that fails on the last step of the wipe
 * (`resetEnergyStartScreen`); the earlier steps (delete the Energie rows, switch Energie off) must then be rolled back. Own context (own wiring).
 */
@Import(EnergyWipeAtomicityEndToEndTest.FailingReset::class)
class EnergyWipeAtomicityEndToEndTest : OnboardingWebTestBase() {

    @TestConfiguration(proxyBeanMethods = false)
    class FailingReset {
        @Bean
        @Primary
        fun failingDisplay(real: JdbcDisplayRepository): DisplayRepository = object : DisplayRepository {
            override fun find(userId: UserId): StoredDisplay? = real.find(userId)

            override fun save(userId: UserId, largeText: Boolean, startScreen: StartScreen, colourMode: ColourMode, accent: AccentTheme, at: Instant) =
                real.save(userId, largeText, startScreen, colourMode, accent, at)

            override fun resetEnergyStartScreen(userId: UserId, at: Instant) {
                throw IllegalStateException("the last step of the wipe fails")
            }
        }
    }

    @AfterEach
    fun clean() {
        db.update("DELETE FROM energy_settings")
        db.update("DELETE FROM user_display")
    }

    @Test
    fun `a wipe that fails on its last step changes nothing, so the delete is one transaction`() {
        post("/api/energy/consent", """{"version":"energie-2"}""").andExpect { status { isOk() } }
        put("/api/functions/energy", """{"on":true}""").andExpect { status { isOk() } }
        put("/api/energy/settings", """{"heartRateMedication":true,"threshold":40}""").andExpect { status { isOk() } }
        put("/api/display", """{"largeText":true,"startScreen":"ENERGY"}""").andExpect { status { isOk() } }

        mvc.delete("/api/energy") {
            header("Origin", ALLOWED_ORIGIN)
            contentType = MediaType.APPLICATION_JSON
        }.andExpect { status { isInternalServerError() } }

        assertThat(count("energy_settings")).describedAs("the settings row is still there").isEqualTo(1)
        assertThat(db.queryForObject("SELECT threshold FROM energy_settings WHERE user_id = ?", Int::class.java, owner)).isEqualTo(40)
        assertThat(db.queryForMap("SELECT energy_on, energy_chosen FROM user_functions WHERE user_id = ?", owner).values).containsExactly(true, true)
        assertThat(db.queryForMap("SELECT large_text, start_screen FROM user_display WHERE user_id = ?", owner).values).containsExactly(true, "ENERGY")
    }
}
