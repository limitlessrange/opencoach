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
 * (a duration, not a time) and making a system [Clock], which the configuration has to do once.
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
