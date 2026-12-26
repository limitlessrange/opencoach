package dev.opencoach.mobile.i18n

import dev.opencoach.mobile.state.LoginError

/**
 * Words of the login screen and "Uitloggen" in Settings (ADR 0018 section 7). The wrong-password wording is the web's
 * and the same for an unknown user (no user enumeration). Informal "je", glossary: "server", "inloggen".
 */
data class AuthDict(
    val title: String,
    val intro: String,
    val server: String,
    val username: String,
    val password: String,
    val logIn: String,
    val loggingIn: String,
    val retry: String,
    /** "Verbinden met localhost:13300…" (host without scheme). */
    val checking: (host: String) -> String,
    /** The checking frame when the server did not answer: "Kan localhost:13300 niet bereiken." */
    val unreachable: (host: String) -> String,
    val unreachableHint: String,
    /** The Secondary that opens the address editor (glossary: server). */
    val otherAddress: String,
    val saveAddress: String,
    val invalidCredentials: String,
    val tooManyAttempts: (minutes: Int) -> String,
    val tooManyAttemptsNoTime: String,
    val network: String,
    val invalidUrl: String,
    val failed: String,
    val empty: String,
    val account: String,
    val loggedInAs: String,
    val logOut: String,
    val logOutNote: String,
    /** ADR 0019 word `app.mustChange.logout` (the first-login form's bar cancel): copied verbatim from the ADR table. */
    val mustChangeLogout: String,
    /** ADR 0044 section 5.2 words (`demo.try`, `demo.sub`, `demo.unreachable`, `server.placeholder`, `demo.readOnly`); `demo.note` is web-only. */
    val demoTry: String,
    val demoSub: String,
    val demoUnreachable: String,
    val serverPlaceholder: String,
    val demoReadOnly: String,
    /** `server.empty`: the server field is empty (ADR 0044 D16). */
    val serverEmpty: String,
    /** ADR 0044 section 4 words (`serverOld.*`): the server is below the app's minimum. */
    val serverOldTitle: String,
    val serverOldBody: (version: String, minimum: String) -> String,
    val serverOldBodyUnknown: (minimum: String) -> String,
    val serverOldHow: String,
    val serverOldNotYours: String,
) {
    /** The body of the "Werk je server bij" screen: the version when the server told it, else the "older version" form. */
    fun serverOld(version: String?, minimum: String): String =
        if (version.isNullOrBlank()) serverOldBodyUnknown(minimum) else serverOldBody(version.trim(), minimum)

    fun error(e: LoginError): String = when (e.kind) {
        LoginError.Kind.INVALID_CREDENTIALS -> invalidCredentials
        LoginError.Kind.TOO_MANY_ATTEMPTS -> if (e.minutes <= 0) tooManyAttemptsNoTime else tooManyAttempts(e.minutes)
        LoginError.Kind.NETWORK -> network
        LoginError.Kind.INVALID_URL -> invalidUrl
        LoginError.Kind.FAILED -> failed
        LoginError.Kind.EMPTY -> empty
        LoginError.Kind.SERVER_EMPTY -> serverEmpty
        // The second step's own words are the login step's (`second.*`, LoginStep); these never reach the result line.
        LoginError.Kind.SECOND_REQUIRED, LoginError.Kind.SECOND_INVALID, LoginError.Kind.SECOND_KEY_MISSING -> failed
    }
}

val NlAuth = AuthDict(
    title = "Inloggen",
    intro = "Met je OpenCoach-account, niet je Garmin-account.",
    server = "Server",
    username = "Gebruikersnaam",
    password = "Wachtwoord",
    logIn = "Inloggen",
    loggingIn = "Inloggen…",
    retry = "Opnieuw proberen",
    checking = { h -> "Verbinden met $h…" },
    unreachable = { h -> "Kan $h niet bereiken." },
    unreachableHint = "Controleer of je op hetzelfde netwerk zit als de server, of vul een ander adres in.",
    otherAddress = "Ander adres",
    saveAddress = "Opslaan",
    invalidCredentials = "Gebruikersnaam of wachtwoord klopt niet.",
    tooManyAttempts = { m -> "Te veel pogingen. Probeer het over ${if (m == 1) "1 minuut" else "$m minuten"} opnieuw." },
    tooManyAttemptsNoTime = "Te veel pogingen. Probeer het over een poosje opnieuw.",
    network = "Kan de server niet bereiken. Controleer het adres en je verbinding.",
    invalidUrl = "Dat is geen geldig adres. Bijvoorbeeld: https://opencoach.example.nl.",
    failed = "Inloggen lukt nu niet. Probeer het later opnieuw.",
    empty = "Vul je gebruikersnaam en wachtwoord in.",
    account = "Account",
    loggedInAs = "Ingelogd als",
    logOut = "Uitloggen",
    logOutNote = "Daarna log je hier opnieuw in. Je andere apparaten blijven ingelogd.",
    mustChangeLogout = "Uitloggen",
    demoTry = "Probeer de demo",
    demoSub = "Gedeeld account, verzonnen gegevens, elke nacht gewist.",
    demoUnreachable = "De demo is nu niet bereikbaar. Probeer het later opnieuw.",
    serverPlaceholder = "https://opencoach.example.nl",
    demoReadOnly = "Niet beschikbaar in de demo.",
    serverEmpty = "Vul het adres van je server in.",
    serverOldTitle = "Werk je server bij",
    serverOldBody = { v, m -> "Je server draait OpenCoach $v. Deze app heeft $m of nieuwer nodig." },
    serverOldBodyUnknown = { m -> "Je server draait een oudere versie van OpenCoach. Deze app heeft $m of nieuwer nodig." },
    serverOldHow = "Hoe je je server bijwerkt",
    serverOldNotYours = "Beheert iemand anders de server? Vraag het dan aan die persoon.",
)

val EnAuth = AuthDict(
    title = "Log in",
    intro = "With your OpenCoach account, not your Garmin account.",
    server = "Server",
    username = "Username",
    password = "Password",
    logIn = "Log in",
    loggingIn = "Logging in…",
    retry = "Try again",
    checking = { h -> "Connecting to $h…" },
    unreachable = { h -> "Cannot reach $h." },
    unreachableHint = "Check that you are on the same network as the server, or enter another address.",
    otherAddress = "Other address",
    saveAddress = "Save",
    invalidCredentials = "Username or password is wrong.",
    tooManyAttempts = { m -> "Too many attempts. Try again in ${if (m == 1) "1 minute" else "$m minutes"}." },
    tooManyAttemptsNoTime = "Too many attempts. Try again in a while.",
    network = "Cannot reach the server. Check the address and your connection.",
    invalidUrl = "That is not a valid address. For example: https://opencoach.example.nl.",
    failed = "Logging in does not work right now. Try again later.",
    empty = "Enter your username and password.",
    account = "Account",
    loggedInAs = "Logged in as",
    logOut = "Log out",
    logOutNote = "You log in again here. Your other devices stay logged in.",
    mustChangeLogout = "Log out",
    demoTry = "Try the demo",
    demoSub = "Shared account, made-up data, wiped every night.",
    demoUnreachable = "The demo can't be reached right now. Try again later.",
    serverPlaceholder = "https://opencoach.example.nl",
    demoReadOnly = "Not available in the demo.",
    serverEmpty = "Enter your server's address.",
    serverOldTitle = "Update your server",
    serverOldBody = { v, m -> "Your server runs OpenCoach $v. This app needs $m or newer." },
    serverOldBodyUnknown = { m -> "Your server runs an older version of OpenCoach. This app needs $m or newer." },
    serverOldHow = "How to update your server",
    serverOldNotYours = "Does someone else run the server? Then ask them.",
)

val Lang.auth: AuthDict get() = if (this == Lang.NL) NlAuth else EnAuth
