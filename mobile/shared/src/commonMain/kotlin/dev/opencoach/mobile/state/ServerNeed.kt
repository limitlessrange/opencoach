package dev.opencoach.mobile.state

/** What the app needs of a server: [api] is the integer of `server.api` in the session answer, [version] the first server version that has it. */
data class ServerNeed(val api: Int, val version: String)

/** Where "Hoe je je server bijwerkt" leads: the update steps in the public repo (ADR 0044 section 4). */
const val SERVER_UPDATE_URL = "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#day-to-day"

// The guides under the Veiligheid page's items (ADR 0046 section 5, 2026-12-21): the public README at the part the sentence used to name.
// Literals, one per guide: SafariLinksLintTest reads each page's safari link against `ExternalPages.hosts`.
const val SECURITY_GUIDE_DISK_URL = "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#encrypt-the-servers-disk"
const val SECURITY_GUIDE_HTTPS_URL = "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#one-time-setup"
const val SECURITY_GUIDE_LOGIN_ROLE_URL = "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#the-apps-rights-in-the-database"
const val SECURITY_GUIDE_BACKUP_URL = "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#backups"
const val SECURITY_GUIDE_VERSION_URL = "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md#day-to-day"

/**
 * The lowest server `api` this app needs and the first server version that has it; the two are raised together (ADR 0044 section 4,
 * BL-005). A real session answer below [ServerNeed.api] (an absent `server` counts as 0) shows the "Werk je server bij" screen and nothing else.
 * `(0, "0.1.0")` turns no server away yet.
 */
val MIN_SERVER = ServerNeed(api = 0, version = "0.1.0")
