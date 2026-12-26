package dev.opencoach.mobile.i18n

/**
 * The words of "Apparaten" and "Tweede stap" (ADR 0049 section 3.7, copied verbatim, key by key; `{name}` is a placeholder). `SecondWordsParityTest`
 * parses the ADR table and fails (never skips) when this file and the ADR differ by one character or one key. Keys marked app-only below are the
 * ADR's two special sentences under the table (one code left, none left) and today and yesterday of `{when}`. The backend sends codes only.
 */
class SecondDict(private val words: Map<String, String>) {
    operator fun get(key: String): String = words[key] ?: error("missing second-step word: $key")
    val keys: Set<String> get() = words.keys

    /** [key] with every `{name}` replaced by its value. */
    fun fill(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { text, (name, value) -> text.replace("{$name}", value) }

    companion object {
        /** Keys of the app that are not rows of the table (the sentences under it and today / yesterday). */
        val APP_ONLY = setOf("second.codesOne", "second.codesNone", "devices.today", "devices.yesterday")
    }
}

val Lang.second: SecondDict get() = if (this == Lang.NL) NlSecond else EnSecond

val NlSecond = SecondDict(
    mapOf(
        "second.title" to "Tweede stap",
        "second.on" to "Aan",
        "second.off" to "Uit",
        "second.intro" to "Met een tweede stap heb je bij het inloggen ook een code van je telefoon nodig. Wie alleen je wachtwoord weet, komt er dan niet in.",
        "second.oldApps" to "Werk eerst de app bij op je andere apparaten. Vraagt een oudere versie niet om de code? Typ die dan direct achter je wachtwoord.",
        "second.start" to "Tweede stap instellen",
        "second.scan" to "Scan deze code met je wachtwoord-app, bijvoorbeeld Wachtwoorden op de iPhone.",
        "second.qrAlt" to "QR-code voor je wachtwoord-app. Hieronder staat dezelfde sleutel als tekst.",
        "second.openApp" to "Openen in je wachtwoord-app",
        "second.noApp" to "Er is geen app die dit kan openen. Vul de sleutel zelf in.",
        "second.keyLabel" to "Of vul deze sleutel in",
        "second.copy" to "Kopiëren",
        "second.copied" to "Gekopieerd",
        "second.code" to "Code van 6 cijfers",
        "second.turnOn" to "Aanzetten",
        "second.clock" to "Klopt de code steeds niet? Dan loopt de klok van je telefoon of van de server niet gelijk.",
        "second.codesTitle" to "Je herstelcodes",
        "second.codesIntro" to "Ben je je telefoon kwijt, dan log je in met een van deze codes. Elke code werkt één keer. Bewaar ze ergens anders dan op je telefoon. Je ziet ze alleen nu.",
        "second.saveFile" to "Opslaan als bestand",
        "second.codesDone" to "Ik heb ze bewaard",
        "second.codesLeave" to "Heb je de codes bewaard? Je ziet ze niet nog een keer.",
        "second.codesUnseen" to "Je herstelcodes zijn niet aangekomen. Maak nieuwe voordat je er een nodig hebt.",
        "second.codesStay" to "Terug naar de codes",
        "second.onSince" to "De tweede stap staat aan sinds {date}.",
        "second.codesLeft" to "Nog {n} herstelcodes over.",
        "second.codesFew" to "Nog {n} herstelcodes over. Maak nieuwe.",
        "second.newCodes" to "Nieuwe herstelcodes maken",
        "second.newCodesNote" to "Je oude codes werken dan niet meer.",
        "second.turnOff" to "Tweede stap uitzetten",
        "second.turnOffConfirm" to "Daarna log je in met alleen je wachtwoord. Je herstelcodes vervallen.",
        "second.turnOffVerb" to "Uitzetten",
        "second.loginTitle" to "Vul je code in",
        "second.useRecovery" to "Herstelcode gebruiken",
        "second.usePhone" to "Code van je telefoon gebruiken",
        "second.recoveryCode" to "Herstelcode",
        "second.back" to "Terug",
        "second.empty" to "Vul de code in.",
        "second.wrong" to "Deze code klopt niet of is al gebruikt. Wacht op de volgende code en probeer het opnieuw.",
        "second.wrongRecovery" to "Deze herstelcode klopt niet of is al gebruikt.",
        "second.serverKey" to "De server kan de code nu niet controleren. Gebruik een herstelcode of vraag de beheerder.",
        "second.noKey" to "Deze server kan geen geheimen bewaren. Vraag de beheerder ernaar te kijken.",
        "second.expired" to "Dat duurde te lang. Begin opnieuw.",
        "second.adminOn" to "Tweede stap aan",
        "second.adminReset" to "Tweede stap uitzetten",
        "second.adminResetConfirm" to "{name} wordt overal uitgelogd en logt daarna in met alleen het wachtwoord. Doe dit alleen als {name} er zelf om vraagt.",
        "devices.title" to "Apparaten",
        "devices.intro" to "Hier ben je ingelogd. Zie je iets dat je niet kent, log het dan uit en wijzig je wachtwoord.",
        "devices.this" to "dit apparaat",
        "devices.web" to "Browser",
        "devices.app" to "App",
        "devices.seen" to "Laatst gebruikt: {when}",
        "devices.since" to "Ingelogd sinds {date}",
        "devices.end" to "Uitloggen",
        "devices.endConfirm" to "{device} wordt uitgelogd.",
        "devices.endOthers" to "Alle andere apparaten uitloggen",
        "devices.endOthersConfirm" to "Alleen op dit apparaat blijf je ingelogd.",
        "devices.onlyThis" to "Je bent alleen op dit apparaat ingelogd.",
        "security.secondFactor.ok" to "Alle beheerders op deze server ({n}) loggen in met een tweede stap.",
        "security.secondFactor.act" to "Beheerders zonder tweede stap: {without} van de {n}. Wie hun wachtwoord weet, kan bij alles. Ieder zet hem zelf aan bij Instellingen, Account, Tweede stap.",
        // app-only: the sentences under the ADR's table, and today / yesterday of {when}
        "second.codesOne" to "Nog 1 herstelcode over. Maak nieuwe.",
        "second.codesNone" to "Je hebt geen herstelcodes meer. Maak nieuwe.",
        "devices.today" to "vandaag",
        "devices.yesterday" to "gisteren",
    ),
)

val EnSecond = SecondDict(
    mapOf(
        "second.title" to "Second step",
        "second.on" to "On",
        "second.off" to "Off",
        "second.intro" to "With a second step you also need a code from your phone to log in. Someone who only knows your password then cannot get in.",
        "second.oldApps" to "Update the app on your other devices first. Does an older version not ask for the code? Then type it directly after your password.",
        "second.start" to "Set up second step",
        "second.scan" to "Scan this code with your password app, for example Passwords on the iPhone.",
        "second.qrAlt" to "QR code for your password app. The same key is below as text.",
        "second.openApp" to "Open in your password app",
        "second.noApp" to "No app can open this. Enter the key yourself.",
        "second.keyLabel" to "Or enter this key",
        "second.copy" to "Copy",
        "second.copied" to "Copied",
        "second.code" to "6-digit code",
        "second.turnOn" to "Turn on",
        "second.clock" to "Is the code wrong every time? Then the clock of your phone or of the server is off.",
        "second.codesTitle" to "Your recovery codes",
        "second.codesIntro" to "If you lose your phone, you log in with one of these codes. Each code works once. Keep them somewhere other than your phone. You only see them now.",
        "second.saveFile" to "Save as file",
        "second.codesDone" to "I have saved them",
        "second.codesLeave" to "Have you saved the codes? You will not see them again.",
        "second.codesUnseen" to "Your recovery codes did not arrive. Make new ones before you need one.",
        "second.codesStay" to "Back to the codes",
        "second.onSince" to "The second step has been on since {date}.",
        "second.codesLeft" to "{n} recovery codes left.",
        "second.codesFew" to "{n} recovery codes left. Make new ones.",
        "second.newCodes" to "Make new recovery codes",
        "second.newCodesNote" to "Your old codes then stop working.",
        "second.turnOff" to "Turn off second step",
        "second.turnOffConfirm" to "After that you log in with only your password. Your recovery codes expire.",
        "second.turnOffVerb" to "Turn off",
        "second.loginTitle" to "Enter your code",
        "second.useRecovery" to "Use a recovery code",
        "second.usePhone" to "Use the code from your phone",
        "second.recoveryCode" to "Recovery code",
        "second.back" to "Back",
        "second.empty" to "Enter the code.",
        "second.wrong" to "This code is wrong or has been used. Wait for the next code and try again.",
        "second.wrongRecovery" to "This recovery code is wrong or has been used.",
        "second.serverKey" to "The server cannot check the code right now. Use a recovery code or ask the admin.",
        "second.noKey" to "This server cannot store secrets. Ask the admin to look into it.",
        "second.expired" to "That took too long. Start again.",
        "second.adminOn" to "Second step on",
        "second.adminReset" to "Turn off second step",
        "second.adminResetConfirm" to "{name} is logged out everywhere and then logs in with only the password. Do this only when {name} asks for it.",
        "devices.title" to "Devices",
        "devices.intro" to "You are logged in here. If you see something you do not know, log it out and change your password.",
        "devices.this" to "this device",
        "devices.web" to "Browser",
        "devices.app" to "App",
        "devices.seen" to "Last used: {when}",
        "devices.since" to "Logged in since {date}",
        "devices.end" to "Log out",
        "devices.endConfirm" to "{device} will be logged out.",
        "devices.endOthers" to "Log out all other devices",
        "devices.endOthersConfirm" to "You stay logged in on this device only.",
        "devices.onlyThis" to "You are logged in on this device only.",
        "security.secondFactor.ok" to "All admins on this server ({n}) log in with a second step.",
        "security.secondFactor.act" to "Admins without a second step: {without} of {n}. Whoever knows their password can reach everything. Each turns it on at Settings, Account, Second step.",
        "second.codesOne" to "1 recovery code left. Make new ones.",
        "second.codesNone" to "You have no recovery codes left. Make new ones.",
        "devices.today" to "today",
        "devices.yesterday" to "yesterday",
    ),
)
