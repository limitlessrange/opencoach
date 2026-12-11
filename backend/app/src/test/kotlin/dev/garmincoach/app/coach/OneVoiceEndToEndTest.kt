package dev.garmincoach.app.coach

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import dev.garmincoach.app.config.CoachProperties
import dev.garmincoach.app.persistence.JdbcWeekPlanRepository
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.support.testUser
import dev.garmincoach.core.call.CallLevel
import dev.garmincoach.core.planner.AdjustService
import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.PlanContent
import dev.garmincoach.core.planner.PlanSource
import dev.garmincoach.core.planner.PlanWorkout
import dev.garmincoach.core.planner.PlannedKind
import dev.garmincoach.core.planner.PlannerSignalSource
import dev.garmincoach.core.planner.PlannerSignals
import dev.garmincoach.core.planner.Proposal
import dev.garmincoach.core.planner.ProposalChange
import dev.garmincoach.core.planner.ProposalStatus
import dev.garmincoach.core.planner.ProposalTrigger
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource
import org.springframework.core.io.ClassPathResource
import org.springframework.boot.env.YamlPropertySourceLoader
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** Monday 2026-11-30 08:00 UTC. */
private val NOW: Instant = Instant.parse("2026-11-30T08:00:00Z")

/**
 * ADR 0021 R43 (backlog B12) on real Postgres: with the flag on, a GO day with an open "make it easier" card for today's session
 * stores EASIER_THAN_CALL once and logs one line with only the kind and the trigger; the flag is bound from
 * `GARMINCOACH_ONE_VOICE_CHECK` and is off by default.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.coach.provider=none",
        "garmincoach.coach.one-voice-check=true",
    ],
)
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, OneVoiceEndToEndTest.TestConfig::class)
class OneVoiceEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)

        /** Today's call is GO: the verdict Vandaag would show. */
        @Bean
        @Primary
        fun goDay(): PlannerSignalSource = PlannerSignalSource {
            PlannerSignals(LocalDate.parse("2026-11-30"), CallLevel.GO, emptyList(), null, null, null, null, null, emptyList(), emptyList(), emptyList())
        }
    }

    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var plans: JdbcWeekPlanRepository
    @Autowired lateinit var adjust: AdjustService

    @Test
    fun `the one-voice log line holds only the kind and the trigger, once, and the column holds the code`() {
        val owner = testUser()
        val monday = LocalDate.parse("2026-11-30")
        val planId = checkNotNull(plans.createGenerating(owner, monday, NOW.minusSeconds(60)))
        plans.complete(
            owner, planId,
            PlanContent(
                PlanSource.MODEL, null, "f",
                listOf(PlanWorkout(date = monday, kind = PlannedKind.RUN, title = "Secret Title Duurloop", intensity = Intensity.HARD, start = LocalTime.of(18, 30), minutes = 45, why = "x")),
                emptyList(),
            ),
            NOW.minusSeconds(60),
        )
        plans.accept(owner, planId, NOW.minusSeconds(60))
        val workoutId = plans.workouts(owner, planId).single().id
        val cardId = checkNotNull(
            plans.insertProposal(
                owner, Proposal(0, planId, workoutId, ProposalTrigger.CHAT, ProposalStatus.OPEN, PlanSource.MODEL, ProposalChange(intensity = Intensity.EASY), "Waarom: mijn knie", NOW),
            ),
        )

        val logger = LoggerFactory.getLogger(AdjustService::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().also { it.start() }
        val previous = logger.level
        logger.level = Level.INFO
        logger.addAppender(appender)
        try {
            adjust.evaluate(owner)
            adjust.evaluate(owner)
        } finally {
            logger.detachAppender(appender)
            logger.level = previous
        }

        assertThat(postgres.owner.queryForObject("SELECT one_voice FROM coach_proposal WHERE id = ?", String::class.java, cardId)).isEqualTo("EASIER_THAN_CALL")
        val lines = appender.list.filter { it.formattedMessage.startsWith("one-voice") }
        assertThat(lines.map { it.formattedMessage }).describedAs("one line, newly set once").containsExactly("one-voice: an open card disagrees with today's call (kind=EASIER_THAN_CALL, trigger=CHAT)")
        assertThat(lines.single().level).isEqualTo(Level.INFO)
        // Nothing else about the day goes into the line or any other line of the service: no user id, plan title, why text or level.
        val all = appender.list.joinToString("\n") { it.formattedMessage }
        assertThat(all).doesNotContain("Secret Title", "mijn knie", "GO", "HARD", "2026-11-30", "user")
    }

    @Test
    fun `the flag is bound from GARMINCOACH_ONE_VOICE_CHECK, written out in application yml and off by default`(@Autowired bound: CoachProperties) {
        assertThat(bound.oneVoiceCheck).describedAs("this test class sets it on").isTrue()
        assertThat(CoachProperties().oneVoiceCheck).isFalse()

        val yml = YamlPropertySourceLoader().load("application", ClassPathResource("application.yml")).first()
        fun bind(env: Map<String, String>): CoachProperties {
            val environment = StandardEnvironment()
            environment.propertySources.replace(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, env),
            )
            environment.propertySources.addLast(yml)
            return Binder.get(environment).bind("garmincoach.coach", CoachProperties::class.java).get()
        }
        assertThat(bind(emptyMap()).oneVoiceCheck).describedAs("unset").isFalse()
        assertThat(bind(mapOf("GARMINCOACH_ONE_VOICE_CHECK" to "true")).oneVoiceCheck).isTrue()
        assertThat(bind(mapOf("GARMINCOACH_ONE_VOICE_CHECK" to "false")).oneVoiceCheck).isFalse()
        assertThat(Binder(MapConfigurationPropertySource(mapOf("garmincoach.coach.one-voice-check" to "true"))).bind("garmincoach.coach", CoachProperties::class.java).get().oneVoiceCheck).isTrue()
    }
}
