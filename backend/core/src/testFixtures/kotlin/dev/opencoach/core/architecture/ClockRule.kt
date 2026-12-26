package dev.opencoach.core.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaCall
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import java.time.Clock
import java.util.Date

/**
 * agent-os/standards/backend/time-and-clock.md: the time comes from the injected [Clock], never from the system. Covers
 * every `now` of java.time without a [Clock], `System.currentTimeMillis()` and `Date()`. Not covered: `System.nanoTime()`
 * (a duration, not a time). Making a system [Clock] is the job of [noSystemClockOutside] (the configuration makes the one bean).
 */
val TIME_COMES_FROM_THE_INJECTED_CLOCK: ArchRule = noClasses()
    .should().callMethod(System::class.java, "currentTimeMillis")
    .orShould().callConstructor(Date::class.java)
    .orShould().callCodeUnitWhere(
        object : DescribedPredicate<JavaCall<*>>("read the system time with now()") {
            override fun test(call: JavaCall<*>): Boolean = call.target.name == "now" &&
                call.target.owner.packageName.startsWith("java.time") &&
                call.target.rawParameterTypes.none { it.isEquivalentTo(Clock::class.java) }
        },
    )
    .`as`("no class reads the system time: inject java.time.Clock and call now(clock)")

/** The [Clock] factories that read the system clock. */
private val SYSTEM_CLOCK_FACTORIES = setOf("system", "systemUTC", "systemDefaultZone", "tickMillis", "tickSeconds", "tickMinutes")

/**
 * No class makes a system [Clock] (`system`, `systemUTC`, `systemDefaultZone`, `tickMillis`, `tickSeconds`, `tickMinutes`),
 * except the classes in [allowedPackages] (the configuration that makes the one bean; none for `core`). A Kotlin default
 * argument (`clock: Clock = Clock.systemUTC()`) counts: it compiles into a synthetic member of the same class.
 */
fun noSystemClockOutside(vararg allowedPackages: String): ArchRule {
    val predicate = object : DescribedPredicate<JavaCall<*>>("make a system Clock") {
        override fun test(call: JavaCall<*>): Boolean = call.target.owner.isEquivalentTo(Clock::class.java) &&
            call.target.name in SYSTEM_CLOCK_FACTORIES
    }
    val rule = if (allowedPackages.isEmpty()) {
        noClasses().should().callCodeUnitWhere(predicate)
    } else {
        noClasses().that().resideOutsideOfPackages(*allowedPackages).should().callCodeUnitWhere(predicate)
    }
    return rule
        .`as`("no class makes a system Clock outside ${allowedPackages.toList().ifEmpty { "nowhere" }}: take the Clock bean by constructor")
}
