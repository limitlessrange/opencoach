package dev.opencoach.app

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class OpenCoachApplication

fun main(args: Array<String>) {
    runApplication<OpenCoachApplication>(*args)
}
