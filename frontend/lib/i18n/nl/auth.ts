// Login and account (ADR 0018). Informal Dutch ("je"). The same wording for an unknown user and a wrong password.
export const auth = {
  login: {
    title: "Inloggen",
    // People type their Garmin Connect password here otherwise (design review, same line as the app).
    intro: "Met je OpenCoach\u2011account, niet je Garmin\u2011account.", // non-breaking hyphens: no "account." alone on a line
    username: "Gebruikersnaam",
    password: "Wachtwoord",
    submit: "Inloggen",
    submitting: "Inloggen…",
    invalidCredentials: "Gebruikersnaam of wachtwoord klopt niet.",
    refused: "De server weigert dit verzoek (instelling). Vraag de beheerder het adres toe te staan.",
    tooManyAttempts: (minutes: number) =>
      `Te veel pogingen. Probeer het over ${minutes} ${minutes === 1 ? "minuut" : "minuten"} opnieuw.`,
    tooManyAttemptsNoTime: "Te veel pogingen. Probeer het over een poosje opnieuw.",
    unreachable: "Kan de server niet bereiken. Controleer je verbinding en probeer het opnieuw.",
    somethingWrong: "Er ging iets mis. Probeer het zo nog eens.",
  },
  // The public demo server (ADR 0044 section 5.1 D11, D12; words in 5.2). Only shown when the session answer has a demo block.
  demo: {
    try: "Probeer de demo",
    note: "Dit is de demo. Iedereen deelt dit account en alles wordt elke nacht gewist. Vul niets persoonlijks in.",
    readOnly: "Niet beschikbaar in de demo.",
    unreachable: "De demo is nu niet bereikbaar. Probeer het later opnieuw.",
  },
  account: {
    title: "Account",
    signedInAs: (username: string) => `Ingelogd als ${username}`,
    changeTitle: "Wachtwoord wijzigen",
    current: "Huidig wachtwoord",
    newPassword: "Nieuw wachtwoord",
    repeat: "Nieuw wachtwoord herhalen",
    hint: (min: number) => `Minstens ${min} tekens.`,
    submit: "Opslaan",
    saving: "Opslaan…",
    mismatch: "De twee nieuwe wachtwoorden zijn niet gelijk.",
    tooShort: (min: number) => `Het nieuwe wachtwoord is te kort. Gebruik minstens ${min} tekens.`,
    tooLong: "Het nieuwe wachtwoord is te lang. Gebruik hoogstens 72 tekens (minder met accenten of emoji).",
    tooMany: (min: number) => `Te veel verkeerde pogingen. Probeer het over ${min} ${min === 1 ? "minuut" : "minuten"} opnieuw.`,
    tooManyNoTime: "Te veel verkeerde pogingen. Probeer het over een poosje opnieuw.",
    wrongCurrent: "Het huidige wachtwoord klopt niet.",
    refused: "De server weigert dit verzoek (instelling). Vraag de beheerder het adres toe te staan.",
    changed: "Wachtwoord gewijzigd. Op je andere apparaten ben je uitgelogd.",
    unreachable: "Kan de server niet bereiken. Probeer het zo nog eens.",
    somethingWrong: "Er ging iets mis. Probeer het zo nog eens.",
    logout: "Uitloggen",
    logoutAll: "Overal uitloggen",
    logoutAllNote: "Je logt uit op al je apparaten, ook op dit apparaat.",
    logoutFailed: "Uitloggen is niet gelukt. Probeer het zo nog eens.",
  },
};
