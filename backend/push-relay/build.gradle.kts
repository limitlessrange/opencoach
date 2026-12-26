// The push relay (ADR 0050 §3): takes an encrypted Web Push body from an OpenCoach server and forwards it to Apple (APNs).
// JDK only at run time, like `garmin-stub`: `HttpServer` on virtual threads, `HttpClient` with HTTP/2. No Spring, no database,
// and no dependency on `core`, `app` or `garmin-client` (nothing depends on this module either).

plugins {
    application
}

application {
    mainClass.set("dev.opencoach.relay.MainKt")
}
