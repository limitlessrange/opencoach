// User management and the first-login password change (ADR 0019 sections 6-7, rulings U8/U9). The words marked
// "Words" are copied verbatim from the ADR table (tests/adminWordsParity.test.tsx keeps them equal); `extra` is ours.
export const admin = {
  users: {
    title: "Gebruikers",
    col: {
      username: "Gebruikersnaam",
      role: "Rol",
      created: "Aangemaakt",
      status: "Status",
      garmin: "Garmin-sleutel",
      lastSync: "Laatst opgehaald",
    },
    role: { ADMIN: "Beheerder", USER: "Gebruiker" },
    status: { active: "Actief", disabled: "Uitgeschakeld" },
    garmin: { linked: "Gekoppeld", none: "Niet gekoppeld" },
    lastSyncNever: "Nog nooit",
    mustChangeBadge: "Heeft het beginwachtwoord nog niet gewijzigd",
    add: {
      title: "Gebruiker toevoegen",
      password: "Beginwachtwoord",
      usernameHint: "3-40 tekens: kleine letters, cijfers en . _ -",
      submit: "Aanmaken",
      done: (name: string) => `Geef ${name} het beginwachtwoord. Bij de eerste keer inloggen kiest ${name} een eigen wachtwoord.`,
    },
    disable: "Uitschakelen",
    enable: "Inschakelen",
    disableConfirm: (name: string) => `${name} kan niet meer inloggen en wordt niet meer opgehaald.`,
    delete: "Verwijderen",
    deleteConfirm: (name: string) => `Verwijdert ${name} en AL diens gegevens. Dit kan niet ongedaan worden.`,
    resetPassword: "Nieuw beginwachtwoord",
    resetPasswordDone: (name: string) => `${name} is overal uitgelogd en kiest bij de volgende keer inloggen een eigen wachtwoord.`,
    extra: {
      you: "jij",
      cancel: "Annuleren",
      actions: "Acties",
      empty: "Er zijn nog geen gebruikers.",
    },
  },
  err: {
    INVALID_USERNAME: "Gebruik 3-40 tekens: kleine letters, cijfers en . _ -",
    USERNAME_TAKEN: "Die gebruikersnaam bestaat al.",
    INVALID_USER: "Controleer de gegevens en probeer het opnieuw.",
    CANNOT_CHANGE_SELF: "Dit kan niet bij je eigen account.",
    LAST_ADMIN: "Er moet minstens één actieve beheerder blijven.",
    OWNER_PROTECTED: "De eigenaar van deze server kan niet worden uitgeschakeld of verwijderd.",
    USER_NOT_FOUND: "Deze gebruiker bestaat niet meer.",
    ADMIN_REQUIRED: "Alleen een beheerder kan dit.",
    PASSWORD_UNCHANGED: "Kies een ander wachtwoord dan je huidige.",
  },
  password: {
    title: "Kies een nieuw wachtwoord",
    intro: "Je wachtwoord is ingesteld door de beheerder. Kies er nu zelf een.",
    current: "Beginwachtwoord",
    new: "Nieuw wachtwoord",
    repeat: "Nieuw wachtwoord herhalen",
    mismatch: "De twee nieuwe wachtwoorden zijn niet gelijk.",
    wrongInitial: "Het beginwachtwoord klopt niet.",
  },
  // ADR 0046 section 5 "Words": copied verbatim; {date}, {n} and {version} are filled in by the page.
  security: {
    title: "Veiligheid",
    intro:
      "Wat deze server over zijn eigen veiligheid kan zien, en wat je kunt doen. Wat hij niet kan zien, staat hier niet, zoals of de schijf versleuteld is: zie deploy/README.md, het stuk \"Encrypt the server's disk\".",
    state: { ok: "In orde", act: "Actie nodig", unknown: "Onbekend", notAvailable: "Nog niet in OpenCoach" },
    unknownState: "Deze versie van de app kent dit antwoord van de server nog niet. Werk de app bij.",
    https: {
      title: "Verbinding",
      ok: "Je verbinding met deze server is versleuteld (https).",
      act: "Je verbinding met deze server is niet versleuteld: wie op hetzelfde netwerk zit, kan je wachtwoord en gegevens meelezen. Zet er een reverse proxy met https voor en gebruik daarna het adres met https://. Zie deploy/README.md, het stuk \"One-time setup\", stap 2.",
      unknown: "Je opent OpenCoach op de server zelf. Of anderen het via https bereiken, is hier niet te zien.",
    },
    loginRole: {
      title: "Rechten in de database",
      ok: "De server werkt met een eigen databaserol die alleen gegevens mag lezen en schrijven.",
      act: "De server werkt met de rechten van de eigenaar van de database. Start hem met het image van OpenCoach, zonder eigen startcommando. Zie deploy/README.md, het stuk \"The app's rights in the database\".",
      unknown: "De server kon zijn eigen rechten in de database niet nagaan. Zie deploy/README.md, het stuk \"The app's rights in the database\".",
    },
    backup: {
      title: "Back-up",
      ok: "De laatste versleutelde back-up is van {date}, gemeld door backup.sh. Of dat bestand en je herstelsleutel er nog zijn, kan de server niet zien.",
      act: "De laatste versleutelde back-up is van {date}, meer dan twee dagen geleden. Kijk of backup.sh nog elke nacht draait. Zie deploy/README.md, het stuk \"Backups\".",
      unknown: "Deze server heeft nog geen versleutelde back-up gemeld gekregen. Maak je nog geen back-ups, of gebruik je een oudere backup.sh die dit niet meldt? Zie deploy/README.md, het stuk \"Backups\".",
    },
    secondFactor: {
      title: "Tweede stap bij inloggen",
      notAvailable: "OpenCoach kent nog geen tweede stap bij inloggen. Beheerders op deze server: {n}. Zij loggen in met alleen een wachtwoord: geef elk een lang wachtwoord dat nergens anders wordt gebruikt, en maak niet meer beheerders dan nodig.",
    },
    version: {
      title: "Versie",
      text: "{version}. De server kijkt niet zelf of er een nieuwere is. Bijwerken: zie deploy/README.md, het stuk \"Day to day\".",
    },
  },
};
