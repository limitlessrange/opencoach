// ADR 0049 section 1.5: your own data (download) and deleting your account. Copied verbatim from the table; `{n}` is filled by the page.
// `fetching` and `ready` are the app's (the web goes to a plain link); the README (`zip.*`) is the server's.
export const account = {
  password: "Je wachtwoord",
  wrongPassword: "Het wachtwoord klopt niet.",
  tooMany: "Te veel pogingen. Probeer het over {n} minuten opnieuw.",
  tooManyOne: "Te veel pogingen. Probeer het over 1 minuut opnieuw.",
  unreachable: "Kan de server niet bereiken. Probeer het zo nog eens.",
  failed: "Er ging iets mis. Probeer het zo nog eens.",
  oldServer: "Je server kent dit nog niet. Werk hem eerst bij.",
  export: {
    title: "Je gegevens downloaden",
    intro:
      "Je krijgt één zipbestand met je gegevens op deze server: metingen, trainingen, dagboek, eten, gesprekken met je coach en instellingen. Je trainingsbestanden van Garmin zitten er ook in.",
    note: "Niet in het bestand: wachtwoorden, sleutels en de apparaten waarop je bent ingelogd. Wel alles over je gezondheid: bewaar het op een veilige plek.",
    submit: "Downloaden",
    started: "Het downloaden is begonnen. Je browser laat zien wanneer het klaar is.",
    fetching: "Bezig met downloaden. Laat deze pagina open.",
    ready: "Je bestand is klaar.",
    failed: "Het downloaden is niet gelukt. Probeer het opnieuw.",
  },
  err: {
    EXPORT_BUSY: "Er loopt al een download. Wacht tot die klaar is.",
    EXPORT_LIMIT: "Je kunt vijf keer per 24 uur downloaden. Probeer het later opnieuw.",
  },
  delete: {
    title: "Account verwijderen",
    intro:
      "Je account en al je gegevens op deze server worden meteen verwijderd: metingen, trainingen, dagboek, eten, gesprekken met je coach en instellingen. Wat bij Garmin staat, blijft daar.",
    backups: "In oudere back-ups van de server staan je gegevens nog. De beheerder bepaalt hoe lang die blijven.",
    feedback: "Feedback die je stuurde, kan op GitHub staan en blijft daar.",
    downloadFirst: "Eerst je gegevens downloaden",
    submit: "Account verwijderen",
    confirm: "Verwijdert je account en AL je gegevens. Dit kan niet ongedaan worden.",
    confirmVerb: "Verwijderen",
    done: "Je account is verwijderd.",
    owner: "Jij bent de eigenaar van deze server. Dat account kan niet worden verwijderd.",
    lastAdmin: "Jij bent de enige beheerder. Laat eerst iemand anders beheerder worden.",
  },
};
