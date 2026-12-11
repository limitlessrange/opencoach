package dev.garmincoach.app.support

import dev.garmincoach.app.persistence.UserScope
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/** The test-support scope: the owner by default, none for a test (or class) that opts out with [NoOwnerScope]. */
@PersistenceTest
class OwnerScopeExtensionTest {
    @Autowired lateinit var database: TestDatabase

    @Test
    fun `a persistence test runs in the owner's scope`() {
        assertThat(UserScope.currentUserId()).isEqualTo(database.ownerId())
    }

    @Test
    @NoOwnerScope
    fun `a test marked NoOwnerScope runs without a user scope`() {
        assertThat(UserScope.currentUserId()).isNull()
    }

    @Nested
    @NoOwnerScope
    inner class OptedOutClass {
        @Test
        fun `every test of a class marked NoOwnerScope runs without a user scope`() {
            assertThat(UserScope.currentUserId()).isNull()
        }
    }
}
