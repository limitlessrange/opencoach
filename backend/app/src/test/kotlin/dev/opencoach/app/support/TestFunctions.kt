package dev.opencoach.app.support

import org.springframework.jdbc.core.JdbcTemplate

/**
 * ADR 0033 ruling E17: a user without a `user_functions` row gets the live defaults of their mode (PENDING and NONE: Eten and Gewicht
 * off). A test that means "everything on" (a test written before the switches, or about something else) gives the user this explicit
 * all-on row, as V46 and the bootstrap give every existing user. Run as the database owner (RLS does not apply).
 */
fun JdbcTemplate.allFunctionsOn(userId: Long) {
    update(
        "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at) VALUES (?, true, true, true, 'EXISTING', now(), now()) " +
            "ON CONFLICT (user_id) DO UPDATE SET week_on = true, food_on = true, weight_on = true",
        userId,
    )
}

/**
 * The one way a test empties data tables. `AuthBootstrap` gives the owner (the lowest user id: the placeholder, or the environment admin) a completed
 * EXISTING onboarding row and an all-on `user_functions` row once, at context start (ADR 0033 section 2.1). A TRUNCATE of those two tables deletes
 * them, and every later test class in the same cached Spring context would see the no-row defaults (ruling E17). So this truncates and then
 * [restoreBootstrapState]. A test about the no-row or new-user state deletes the rows after calling this. Run as the database owner.
 */
fun JdbcTemplate.truncateData(tables: Collection<String>, options: String = "RESTART IDENTITY CASCADE") {
    execute("TRUNCATE ${tables.joinToString()} $options")
    restoreBootstrapState()
}

/**
 * Writes what `AuthBootstrap` wrote for the owner at context start: the completed EXISTING onboarding row and the all-on `user_functions` row
 * (what `OnboardingService.markExisting` stores), replacing whatever the owner has now. Nothing happens in a database without users.
 */
fun JdbcTemplate.restoreBootstrapState() {
    update(
        "INSERT INTO user_onboarding (user_id, step, completed_at, completed_via, updated_at) " +
            "SELECT id, 'COACH', now(), 'EXISTING', now() FROM app_user WHERE id = (SELECT min(id) FROM app_user) " +
            "ON CONFLICT (user_id) DO UPDATE SET step = 'COACH', garmin_answer = NULL, completed_at = EXCLUDED.completed_at, " +
            "completed_via = 'EXISTING', updated_at = EXCLUDED.updated_at",
    )
    update(
        "INSERT INTO user_functions (user_id, week_on, food_on, weight_on, defaults_from, fixed_at, updated_at) " +
            "SELECT id, true, true, true, 'EXISTING', now(), now() FROM app_user WHERE id = (SELECT min(id) FROM app_user) " +
            "ON CONFLICT (user_id) DO UPDATE SET week_on = true, food_on = true, weight_on = true, week_chosen = false, food_chosen = false, " +
            "weight_chosen = false, defaults_from = 'EXISTING', updated_at = EXCLUDED.updated_at",
    )
    // V65 gave the owner (a person that existed when it ran) `routes = true`; a person added later has no row, which is off.
    update(
        "INSERT INTO route_settings (user_id, routes, updated_at) SELECT id, true, now() FROM app_user WHERE id = (SELECT min(id) FROM app_user) " +
            "ON CONFLICT (user_id) DO UPDATE SET routes = true, updated_at = EXCLUDED.updated_at",
    )
}
