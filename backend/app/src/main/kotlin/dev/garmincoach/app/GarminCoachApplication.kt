package dev.garmincoach.app

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class GarminCoachApplication

fun main(args: Array<String>) {
    runApplication<GarminCoachApplication>(*args)
}
