package dev.garmincoach.app.web

import dev.garmincoach.core.home.HomeService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** ADR 0009 section 7: the whole home in one read, assembled by [HomeService] with one `today`. */
@RestController
@RequestMapping("/api")
class HomeController(private val service: HomeService) {

    @GetMapping("/home")
    fun home(http: HttpServletRequest): HomeResponse = service.home(http.userId()).toResponse()
}
