package dev.opencoach.mobile.i18n

/**
 * The words of "Je gegevens downloaden" and "Account verwijderen": ADR 0049 section 1.5, copied verbatim, key by key. `{n}` is the only
 * placeholder. `OwnDataWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one character or one
 * key; `export.started` is the web's line (a browser download) and is not in the app. The backend sends codes only; these are the words.
 */
class OwnDataDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test and the snapshots. */
    operator fun get(key: String): String = words[key] ?: error("missing own-data word: $key")
    val keys: Set<String> get() = words.keys

    /** [key] with every `{name}` replaced by its value. */
    fun fill(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { text, (name, value) -> text.replace("{$name}", value) }
}

val Lang.ownData: OwnDataDict get() = if (this == Lang.NL) NlOwnData else EnOwnData

val NlOwnData = OwnDataDict(
    mapOf(
        "account.password" to "Je wachtwoord",
        "account.wrongPassword" to "Het wachtwoord klopt niet.",
        "account.tooMany" to "Te veel pogingen. Probeer het over {n} minuten opnieuw.",
        "account.tooManyOne" to "Te veel pogingen. Probeer het over 1 minuut opnieuw.",
        "account.unreachable" to "Kan de server niet bereiken. Probeer het zo nog eens.",
        "account.failed" to "Er ging iets mis. Probeer het zo nog eens.",
        "account.oldServer" to "Je server kent dit nog niet. Werk hem eerst bij.",
        "export.title" to "Je gegevens downloaden",
        "export.intro" to "Je krijgt één zipbestand met je gegevens op deze server: metingen, trainingen, dagboek, eten, gesprekken met je coach en instellingen. Je trainingsbestanden van Garmin zitten er ook in.",
        "export.note" to "Niet in het bestand: wachtwoorden, sleutels en de apparaten waarop je bent ingelogd. Wel alles over je gezondheid: bewaar het op een veilige plek.",
        "export.submit" to "Downloaden",
        "export.fetching" to "Bezig met downloaden. Laat deze pagina open.",
        "export.ready" to "Je bestand is klaar.",
        "export.failed" to "Het downloaden is niet gelukt. Probeer het opnieuw.",
        "err.EXPORT_BUSY" to "Er loopt al een download. Wacht tot die klaar is.",
        "err.EXPORT_LIMIT" to "Je kunt vijf keer per 24 uur downloaden. Probeer het later opnieuw.",
        "delete.title" to "Account verwijderen",
        "delete.intro" to "Je account en al je gegevens op deze server worden meteen verwijderd: metingen, trainingen, dagboek, eten, gesprekken met je coach en instellingen. Wat bij Garmin staat, blijft daar.",
        "delete.backups" to "In oudere back-ups van de server staan je gegevens nog. De beheerder bepaalt hoe lang die blijven.",
        "delete.feedback" to "Feedback die je stuurde, kan op GitHub staan en blijft daar.",
        "delete.downloadFirst" to "Eerst je gegevens downloaden",
        "delete.submit" to "Account verwijderen",
        "delete.confirm" to "Verwijdert je account en AL je gegevens. Dit kan niet ongedaan worden.",
        "delete.confirmVerb" to "Verwijderen",
        "delete.done" to "Je account is verwijderd.",
        "delete.owner" to "Jij bent de eigenaar van deze server. Dat account kan niet worden verwijderd.",
        "delete.lastAdmin" to "Jij bent de enige beheerder. Laat eerst iemand anders beheerder worden.",
    ),
)

val EnOwnData = OwnDataDict(
    mapOf(
        "account.password" to "Your password",
        "account.wrongPassword" to "The password is wrong.",
        "account.tooMany" to "Too many attempts. Try again in {n} minutes.",
        "account.tooManyOne" to "Too many attempts. Try again in 1 minute.",
        "account.unreachable" to "Cannot reach the server. Try again in a moment.",
        "account.failed" to "Something went wrong. Try again in a moment.",
        "account.oldServer" to "Your server does not know this yet. Update it first.",
        "export.title" to "Download your data",
        "export.intro" to "You get one zip file with your data on this server: measurements, workouts, journal, food, chats with your coach and settings. Your workout files from Garmin are in it too.",
        "export.note" to "Not in the file: passwords, keys and the devices you are logged in on. Everything about your health is in it: keep it in a safe place.",
        "export.submit" to "Download",
        "export.fetching" to "Downloading. Keep this page open.",
        "export.ready" to "Your file is ready.",
        "export.failed" to "The download did not work. Try again.",
        "err.EXPORT_BUSY" to "A download is already running. Wait until it is done.",
        "err.EXPORT_LIMIT" to "You can download five times in 24 hours. Try again later.",
        "delete.title" to "Delete account",
        "delete.intro" to "Your account and all your data on this server are deleted at once: measurements, workouts, journal, food, chats with your coach and settings. What Garmin holds stays there.",
        "delete.backups" to "Older backups of the server still hold your data. The admin decides how long they are kept.",
        "delete.feedback" to "Feedback you sent may be on GitHub and stays there.",
        "delete.downloadFirst" to "Download your data first",
        "delete.submit" to "Delete account",
        "delete.confirm" to "Deletes your account and ALL your data. This cannot be undone.",
        "delete.confirmVerb" to "Delete",
        "delete.done" to "Your account has been deleted.",
        "delete.owner" to "You are the owner of this server. That account cannot be deleted.",
        "delete.lastAdmin" to "You are the only admin. Make someone else an admin first.",
    ),
)
