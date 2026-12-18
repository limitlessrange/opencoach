package dev.opencoach.app

import dev.opencoach.app.config.DatabaseSetup
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class OpenCoachApplication

/** `migrate` as the first argument: only [DatabaseSetup], then the end (the image's start.sh, ADR 0046 §1.4). */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "migrate") {
        DatabaseSetup.run(*args.drop(1).toTypedArray())
    } else {
        runApplication<OpenCoachApplication>(*args)
    }
}
