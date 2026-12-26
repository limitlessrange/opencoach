package dev.opencoach.app.settings

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * `garmincoach.routes.*` (ADR 0046 section 2.3). [bootstrapUserOn] (env `OPENCOACH_ROUTES_BOOTSTRAPUSERON`, off by default): the user the start creates
 * (the environment admin, the placeholder owner) begins with routes ON. The synthetic stub stack sets it, so the design stack still draws a map; demo mode
 * implies it, because its database is built again every night and its one shared user can never switch routes on (the demo refuses the PUT). A real
 * install leaves it off: routes are opt in.
 */
@ConfigurationProperties("garmincoach.routes")
class RoutesProperties(
    val bootstrapUserOn: Boolean = false,
)
