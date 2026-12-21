package dev.opencoach.core.architecture

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class PackageCyclesTest {

    @Test
    fun `a chain without a way back has no cyclic dependency`() {
        assertThat(PackageCycles.cyclic(mapOf("web" to setOf("food"), "food" to setOf("model"), "model" to emptySet()))).isEmpty()
    }

    @Test
    fun `two packages that use each other are both reported`() {
        assertThat(PackageCycles.cyclic(mapOf("coach" to setOf("food"), "food" to setOf("coach")))).containsExactly("coach -> food", "food -> coach")
    }

    @Test
    fun `a cycle through a third package is reported, the dependency that leads into it is not`() {
        val dependencies = mapOf("a" to setOf("b"), "b" to setOf("c"), "c" to setOf("a"), "web" to setOf("a"))

        assertThat(PackageCycles.cyclic(dependencies)).containsExactly("a -> b", "b -> c", "c -> a")
    }

    @Test
    fun `the ratchet reports a new violation and a solved one, and nothing when the list is exact`() {
        assertThat(Ratchet.problem(setOf("a -> b"), setOf("a -> b"), "fix")).isNull()
        assertThat(Ratchet.problem(setOf("a -> b", "b -> c"), setOf("a -> b"), "Turn it around.")).contains("NEW", "Turn it around.", "b -> c").doesNotContain("a -> b", "SOLVED")
        assertThat(Ratchet.problem(emptySet(), setOf("a -> b"), "fix")).contains("SOLVED", "a -> b").doesNotContain("NEW")
    }
}
