package dev.opencoach.mobile.i18n

/**
 * The words of the Veiligheid page: ADR 0046 section 5 (`### Words`), copied verbatim, key by key. `{date}`, `{n}` and `{version}`
 * are placeholders. `SecurityWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one
 * character or one key. The backend sends states only; these are the words.
 */
class SecurityDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test and the snapshots. */
    operator fun get(key: String): String = words[key] ?: error("missing security word: $key")
    val keys: Set<String> get() = words.keys

    /** [key] with every `{name}` replaced by its value. */
    fun fill(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { text, (name, value) -> text.replace("{$name}", value) }
}

val Lang.security: SecurityDict get() = if (this == Lang.NL) NlSecurity else EnSecurity

val NlSecurity = SecurityDict(
    mapOf(
        "security.title" to "Veiligheid",
        "security.intro" to "Wat deze server over zijn eigen veiligheid kan zien, en wat je kunt doen. Wat hij niet kan zien, staat hier niet, zoals of de schijf versleuteld is.",
        "security.guide.disk" to "Lees hoe je de schijf versleutelt",
        "security.guide.https" to "Lees hoe je https instelt",
        "security.guide.loginRole" to "Lees over de rechten in de database",
        "security.guide.backup" to "Lees hoe je back-ups maakt",
        "security.guide.version" to "Lees hoe je bijwerkt",
        "security.summary.ok" to "Alles wat hier staat, is in orde.",
        "security.summary.actOne" to "1 punt vraagt actie.",
        "security.summary.act" to "{n} punten vragen actie.",
        "security.summary.unknown" to "Geen punt vraagt actie, maar niet alles is te zien.",
        "security.state.ok" to "In orde",
        "security.state.act" to "Actie nodig",
        "security.state.unknown" to "Onbekend",
        "security.state.notAvailable" to "Nog niet in OpenCoach",
        "security.unknownState" to "Deze versie van de app kent dit antwoord van de server nog niet. Werk de app bij.",
        "security.https.title" to "Verbinding",
        "security.https.ok" to "Je verbinding met deze server is versleuteld (https).",
        "security.https.act" to "Je verbinding met deze server is niet versleuteld: wie op hetzelfde netwerk zit, kan je wachtwoord en gegevens meelezen. Zet er een reverse proxy met https voor en gebruik daarna het adres met https://.",
        "security.https.unknown" to "Je opent OpenCoach op de server zelf. Of anderen het via https bereiken, is hier niet te zien.",
        "security.loginRole.title" to "Rechten in de database",
        "security.loginRole.ok" to "De server werkt met een eigen databaserol die alleen gegevens mag lezen en schrijven.",
        "security.loginRole.act" to "De server werkt met de rechten van de eigenaar van de database. Start hem met het image van OpenCoach, zonder eigen startcommando.",
        "security.loginRole.unknown" to "De server kon zijn eigen rechten in de database niet nagaan.",
        "security.backup.title" to "Back-up",
        "security.backup.ok" to "De laatste versleutelde back-up is van {date}, gemeld door backup.sh. Of dat bestand en je herstelsleutel er nog zijn, kan de server niet zien.",
        "security.backup.act" to "De laatste versleutelde back-up is van {date}, meer dan twee dagen geleden. Kijk of backup.sh nog elke nacht draait.",
        "security.backup.unknown" to "Deze server heeft nog geen versleutelde back-up gemeld gekregen. Maak je nog geen back-ups, of gebruik je een oudere backup.sh die dit niet meldt?",
        "security.secondFactor.title" to "Tweede stap bij inloggen",
        "security.secondFactor.notAvailable" to "OpenCoach kent nog geen tweede stap bij inloggen. Beheerders op deze server: {n}. Zij loggen in met alleen een wachtwoord: geef elk een lang wachtwoord dat nergens anders wordt gebruikt, en maak niet meer beheerders dan nodig.",
        "security.version.title" to "Versie",
        "security.version.text" to "{version}. De server kijkt niet zelf of er een nieuwere is.",
    ),
)

val EnSecurity = SecurityDict(
    mapOf(
        "security.title" to "Security",
        "security.intro" to "What this server can see about its own safety, and what you can do. What it cannot see is not here, such as whether its disk is encrypted.",
        "security.guide.disk" to "Read how to encrypt the disk",
        "security.guide.https" to "Read how to set up https",
        "security.guide.loginRole" to "Read about the rights in the database",
        "security.guide.backup" to "Read how to make backups",
        "security.guide.version" to "Read how to update",
        "security.summary.ok" to "Everything shown here is OK.",
        "security.summary.actOne" to "1 item needs action.",
        "security.summary.act" to "{n} items need action.",
        "security.summary.unknown" to "No item needs action, but not everything can be seen.",
        "security.state.ok" to "OK",
        "security.state.act" to "Needs action",
        "security.state.unknown" to "Unknown",
        "security.state.notAvailable" to "Not in OpenCoach yet",
        "security.unknownState" to "This version of the app does not know this answer from the server yet. Update the app.",
        "security.https.title" to "Connection",
        "security.https.ok" to "Your connection to this server is encrypted (https).",
        "security.https.act" to "Your connection to this server is not encrypted: anyone on the same network can read your password and data. Put a reverse proxy with https in front of it and then use the address with https://.",
        "security.https.unknown" to "You are opening OpenCoach on the server itself. Whether others reach it over https cannot be seen here.",
        "security.loginRole.title" to "Rights in the database",
        "security.loginRole.ok" to "The server uses a database role of its own that may only read and write data.",
        "security.loginRole.act" to "The server runs with the rights of the database's owner. Start it with the OpenCoach image, without a start command of your own.",
        "security.loginRole.unknown" to "The server could not check its own rights in the database.",
        "security.backup.title" to "Backup",
        "security.backup.ok" to "The last encrypted backup is from {date}, as reported by backup.sh. Whether that file and your recovery key still exist, the server cannot see.",
        "security.backup.act" to "The last encrypted backup is from {date}, more than two days ago. Check that backup.sh still runs every night.",
        "security.backup.unknown" to "This server has not been told of an encrypted backup yet. Are you not making backups yet, or using an older backup.sh that does not report it?",
        "security.secondFactor.title" to "Second sign-in step",
        "security.secondFactor.notAvailable" to "OpenCoach has no second sign-in step yet. Admins on this server: {n}. They sign in with a password only: give each a long password used nowhere else, and make no more admins than needed.",
        "security.version.title" to "Version",
        "security.version.text" to "{version}. The server does not check for a newer one by itself.",
    ),
)
