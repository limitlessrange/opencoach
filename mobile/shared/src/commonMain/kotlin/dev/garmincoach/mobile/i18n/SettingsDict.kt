package dev.garmincoach.mobile.i18n

import dev.garmincoach.mobile.api.ConnectionState

// Words of Instellingen in design v2 (system.md §3, mock final/settings.html). The Garmin key is never entered in the
// app (ADR 0012 §3): the Garmin group only names the state and links to the web page. Glossary: "synchroniseren",
// "sleutel", informal "je".

interface SettingsDict {
    val title: String
    val subtitle: String
    val language: String
    val languageNl: String
    val languageEn: String
    val server: String
    val serverLabel: String
    val serverHint: String
    val serverSave: String
    val serverSaved: String
    val serverInvalid: String
    val connected: String
    val unreachable: String
    val checking: String
    val sync: String
    val lastSynced: String
    val syncRunning: String
    val syncNever: String
    fun syncOff(reason: String): String
    fun lastRunFailed(status: String): String
    val syncNow: String
    val syncStarted: String
    val syncAlreadyRunning: String
    fun syncDisabled(reason: String?): String
    val syncFailed: String
    val garmin: String
    val garminKey: String
    fun keyState(state: ConnectionState): String?
    fun expiresIn(days: Long): String
    val about: String
    val font: String
    val fontLicence: String
    val fontCopyright: String
    val privacy: String
    fun today(time: String): String
}

object NlSettings : SettingsDict {
    override val title = "Instellingen"
    override val subtitle = "Taal, server en synchronisatie"
    override val language = "Taal"
    override val languageNl = "Nederlands"
    override val languageEn = "English"
    override val server = "Server"
    override val serverLabel = "Adres van je OpenCoach-server"
    override val serverHint = "Je eigen server: https://coach.jouwdomein.nl via je proxy, of thuis bijvoorbeeld http://192.168.1.20:8080."
    override val serverSave = "Opslaan"
    override val serverSaved = "Opgeslagen."
    override val serverInvalid = "Dat is geen geldig adres. Gebruik bijvoorbeeld http://192.168.1.20:8080."
    override val connected = "Verbonden"
    override val unreachable = "Niet bereikbaar"
    override val checking = "Verbinding controleren"
    override val sync = "Synchronisatie"
    override val lastSynced = "Laatst gesynchroniseerd"
    override val syncRunning = "Bezig met synchroniseren"
    override val syncNever = "nog niet"
    override fun syncOff(reason: String) = "Synchroniseren staat uit: $reason"
    override fun lastRunFailed(status: String) = "Laatste poging: ${status.lowercase()}"
    override val syncNow = "Nu synchroniseren"
    override val syncStarted = "Gestart. Nieuwe gegevens verschijnen zodra het klaar is."
    override val syncAlreadyRunning = "Er loopt al een synchronisatie."
    override fun syncDisabled(reason: String?) = if (reason == null) "Synchroniseren staat uit op je server." else "Synchroniseren staat uit: $reason"
    override val syncFailed = "Starten lukte niet. Probeer het zo opnieuw."
    override val garmin = "Garmin"
    override val garminKey = "Garmin-sleutel"
    override fun keyState(state: ConnectionState) = when (state) {
        ConnectionState.CONNECTED -> "ingesteld"
        ConnectionState.NOT_CONNECTED -> "niet ingesteld"
        ConnectionState.INVALID -> "geweigerd door Garmin"
        ConnectionState.EXPIRED -> "verlopen"
        ConnectionState.UNKNOWN -> null
    }
    override fun expiresIn(days: Long) = if (days == 1L) "verloopt over 1 dag" else "verloopt over $days dagen"
    override val about = "Over"
    override val font = "Lettertype"
    override val fontLicence = "Archivo · SIL Open Font License 1.1"
    override val fontCopyright = "Copyright 2020 The Archivo Project Authors."
    override val privacy = "Je gegevens staan op de server waar deze app draait, niet bij een bedrijf. Geen analyse, geen reclame. Staat de coach aan, dan gaat wat je hem vraagt, beschrijft of fotografeert, met een samenvatting van je gegevens, naar het taalmodel dat je bij Coach hebt gekozen. Zoekwoorden en barcodes gaan naar Open Food Facts."
    override fun today(time: String) = "vandaag $time"
}

object EnSettings : SettingsDict {
    override val title = "Settings"
    override val subtitle = "Language, server and sync"
    override val language = "Language"
    override val languageNl = "Nederlands"
    override val languageEn = "English"
    override val server = "Server"
    override val serverLabel = "Address of your OpenCoach server"
    override val serverHint = "Your own server: https://coach.yourdomain.com through your proxy, or at home for example http://192.168.1.20:8080."
    override val serverSave = "Save"
    override val serverSaved = "Saved."
    override val serverInvalid = "That is not a valid address. Use for example http://192.168.1.20:8080."
    override val connected = "Connected"
    override val unreachable = "Not reachable"
    override val checking = "Checking the connection"
    override val sync = "Sync"
    override val lastSynced = "Last synced"
    override val syncRunning = "Syncing"
    override val syncNever = "not yet"
    override fun syncOff(reason: String) = "Sync is off: $reason"
    override fun lastRunFailed(status: String) = "Last attempt: ${status.lowercase()}"
    override val syncNow = "Sync now"
    override val syncStarted = "Started. New data shows up once it is done."
    override val syncAlreadyRunning = "A sync is already running."
    override fun syncDisabled(reason: String?) = if (reason == null) "Sync is off on your server." else "Sync is off: $reason"
    override val syncFailed = "Could not start. Try again in a moment."
    override val garmin = "Garmin"
    override val garminKey = "Garmin key"
    override fun keyState(state: ConnectionState) = when (state) {
        ConnectionState.CONNECTED -> "set"
        ConnectionState.NOT_CONNECTED -> "not set"
        ConnectionState.INVALID -> "rejected by Garmin"
        ConnectionState.EXPIRED -> "expired"
        ConnectionState.UNKNOWN -> null
    }
    override fun expiresIn(days: Long) = if (days == 1L) "expires in 1 day" else "expires in $days days"
    override val about = "About"
    override val font = "Typeface"
    override val fontLicence = "Archivo · SIL Open Font License 1.1"
    override val fontCopyright = "Copyright 2020 The Archivo Project Authors."
    override val privacy = "Your data is on the server this app runs on, not at a company. No analytics, no ads. When the coach is on, what you ask, describe or photograph goes, with a summary of your data, to the language model you chose under Coach. Search words and barcodes go to Open Food Facts."
    override fun today(time: String) = "today $time"
}

/** The Instellingen words in [lang]. */
val Lang.settingsWords: SettingsDict get() = if (this == Lang.NL) NlSettings else EnSettings
