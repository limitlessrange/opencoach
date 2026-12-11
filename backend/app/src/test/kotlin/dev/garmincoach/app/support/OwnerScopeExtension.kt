package dev.garmincoach.app.support

import dev.garmincoach.app.auth.AuthBootstrap
import dev.garmincoach.app.persistence.UserScope
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.InvocationInterceptor
import org.junit.jupiter.api.extension.ReflectiveInvocationContext
import org.junit.platform.commons.support.AnnotationSupport
import org.springframework.test.context.junit.jupiter.SpringExtension
import java.lang.reflect.Method

/**
 * Opts a test class or method out of [OwnerScopeExtension]: it runs without any user scope, as a real request thread
 * does before the UserScope filter. Use it for request-level tests (MockMvc, HTTP) that must prove the APP sets the
 * scope, such as the cross-user test of ADR 0019 U11.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class NoOwnerScope

/**
 * Runs each test method and its `@BeforeEach`/`@AfterEach` methods as the owner (ADR 0019 U1), the user every request
 * and sync acts as with auth off, so tests that call repositories or services directly still see and write data
 * under row-level security. A `@PersistenceTest` transaction is already open when the method runs, so this also
 * exercises the "already bound connection" path of [UserScope].
 *
 * A full application creates the owner itself ([AuthBootstrap]); a slice without it gets the same placeholder here.
 *
 * Request-level tests (MockMvc, which runs the filter chain on the test thread) must NOT rely on this scope: the
 * owner's scope is bound to the test thread around the request, so a path the UserScope filter does not cover would
 * still see the owner's rows and pass. Such tests should not use this extension, or be marked [NoOwnerScope].
 */
class OwnerScopeExtension : InvocationInterceptor {

    override fun interceptTestMethod(
        invocation: InvocationInterceptor.Invocation<Void?>,
        invocationContext: ReflectiveInvocationContext<Method>,
        extensionContext: ExtensionContext,
    ) = asOwner(invocation, extensionContext)

    override fun interceptBeforeEachMethod(
        invocation: InvocationInterceptor.Invocation<Void?>,
        invocationContext: ReflectiveInvocationContext<Method>,
        extensionContext: ExtensionContext,
    ) = asOwner(invocation, extensionContext)

    override fun interceptAfterEachMethod(
        invocation: InvocationInterceptor.Invocation<Void?>,
        invocationContext: ReflectiveInvocationContext<Method>,
        extensionContext: ExtensionContext,
    ) = asOwner(invocation, extensionContext)

    private fun asOwner(invocation: InvocationInterceptor.Invocation<Void?>, extensionContext: ExtensionContext) {
        if (optedOut(extensionContext)) {
            invocation.proceed()
            return
        }
        val context = SpringExtension.getApplicationContext(extensionContext)
        val database = context.getBean(TestDatabase::class.java)
        if (context.getBeanNamesForType(AuthBootstrap::class.java).isEmpty()) {
            database.owner.update(
                "INSERT INTO app_user (username, password_hash, role, created_at) " +
                    "SELECT 'owner', '!', 'ADMIN', now() WHERE NOT EXISTS (SELECT 1 FROM app_user)",
            )
        }
        UserScope.run(database.ownerId()) { invocation.proceed() }
    }

    /** The test method, its class or an enclosing class (for `@Nested`) carries [NoOwnerScope]. */
    private fun optedOut(extensionContext: ExtensionContext): Boolean {
        if (AnnotationSupport.isAnnotated(extensionContext.testMethod, NoOwnerScope::class.java)) return true
        var type: Class<*>? = extensionContext.testClass.orElse(null)
        while (type != null) {
            if (AnnotationSupport.isAnnotated(type, NoOwnerScope::class.java)) return true
            type = type.enclosingClass
        }
        return false
    }
}
