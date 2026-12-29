package dev.opencoach.mobile

import dev.opencoach.mobile.push.PushTaps
import dev.opencoach.mobile.state.ActiveFunctions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0050 A6: the url of a notification to a page. The list is the same one `PushUrls` has in Swift (and what `PushWords.kt` can produce). */
class PushTapsTest {
    private val allOn = ActiveFunctions(week = true, food = true, weight = true, energy = true)

    private fun target(url: String?, functions: ActiveFunctions = allOn, known: Boolean = true) = PushTaps.target(url, functions, known)

    @Test
    fun every_url_of_the_list_opens_its_page() {
        assertEquals("weight", target("/gewicht"))
        assertEquals("journal:body", target("/body"))
        assertEquals("settings", target("/settings"))
        assertEquals("energy", target("/energie"))
        assertEquals("workouts", target("/workouts"))
        assertEquals("days", target("/verloop"))
        assertEquals("workout:123", target("/workouts/123"))
        assertEquals("workout:123", target("/workouts/123?feel=1"))
        assertEquals("workout:0", target("/workouts/0"))
    }

    @Test
    fun the_list_is_exactly_the_plain_urls_and_a_workout_with_a_number() {
        assertEquals(listOf("/gewicht", "/body", "/settings", "/energie", "/energie?check=1", "/workouts", "/verloop"), PushTaps.URLS)
        PushTaps.URLS.forEach { assertTrue(PushTaps.isListed(it), it) }
        assertTrue(PushTaps.isListed("/workouts/7?feel=1"))
    }

    @Test
    fun the_evening_reminder_url_opens_the_check_and_behaves_as_Energie_when_the_function_is_off_or_unknown() {
        assertEquals("energy:check", target("/energie?check=1"))
        assertEquals(PushTaps.TODAY, target("/energie?check=1", allOn.copy(energy = false)))
        assertEquals(PushTaps.WAIT, target("/energie?check=1", known = false))
        for (lookalike in listOf("/energie?check=2", "/energie?check=1&x=1", "/energie?check=", "/energie?check", "/energie/?check=1", "/energie#check=1")) {
            assertEquals(PushTaps.TODAY, target(lookalike), lookalike)
            assertFalse(PushTaps.isListed(lookalike), lookalike)
        }
    }

    @Test
    fun lookalikes_and_made_up_urls_open_Vandaag() {
        val lookalikes = listOf(
            "https://opencoach.nl/gewicht", "http://example.com", "javascript:alert(1)", "opencoach://settings", "//gewicht",
            "/settings/../x", "/settings/", "/gewicht/", "/gewicht?x=1", "/gewicht#a", " /gewicht", "/gewicht ", "/GEWICHT", "/Settings",
            "/workouts/1?feel=1&x=2", "/workouts/1?feel=2", "/workouts/1?feel=1?feel=1", "/workouts/abc", "/workouts/", "/workouts/?feel=1",
            "/workouts/-1", "/workouts/+1", "/workouts/1.5", "/workouts/1/2", "/workouts/1 ", "/workouts/\uFF11\uFF12",
            "/workouts/1234567890123456789", "/workouts?feel=1", "/workoutsx", "/unknown", "gewicht", "", "/",
        )
        lookalikes.forEach {
            assertEquals(PushTaps.TODAY, target(it), it)
            assertFalse(PushTaps.isListed(it), it)
        }
        assertEquals(PushTaps.TODAY, target(null))
        assertNull(PushTaps.workoutId("/workouts/1?feel=1&x=2"))
    }

    @Test
    fun a_function_that_is_off_opens_Vandaag_and_the_others_are_not_touched() {
        val noWeight = allOn.copy(weight = false)
        val noEnergy = allOn.copy(energy = false)
        assertEquals(PushTaps.TODAY, target("/gewicht", noWeight))
        assertEquals("energy", target("/energie", noWeight))
        assertEquals(PushTaps.TODAY, target("/energie", noEnergy))
        assertEquals("weight", target("/gewicht", noEnergy))
        for (url in listOf("/body", "/settings", "/workouts", "/verloop", "/workouts/5?feel=1")) {
            assertEquals(target(url), target(url, ActiveFunctions(week = false, food = false, weight = false, energy = false)), url)
        }
    }

    @Test
    fun before_the_functions_are_read_only_Gewicht_and_Energie_wait() {
        assertEquals(PushTaps.WAIT, target("/gewicht", known = false))
        assertEquals(PushTaps.WAIT, target("/energie", known = false))
        assertEquals("journal:body", target("/body", known = false))
        assertEquals("workout:9", target("/workouts/9?feel=1", known = false))
        assertEquals(PushTaps.TODAY, target(null, known = false))
        assertEquals(PushTaps.TODAY, target("/gewicht", allOn.copy(weight = false), known = true))
    }
}
