package dev.garmincoach.app.web

import dev.garmincoach.app.connection.GarminConnection
import dev.garmincoach.app.connection.GarminConnectionService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** `toString` hides the key, so that logging or debugging the request can never leak it. */
data class SaveKeyRequest(val apiKey: String?, val expiresOn: String? = null) {
    override fun toString() = "SaveKeyRequest(***)"
}

/** ADR 0002 section 5, for the CURRENT user's own key (ADR 0019 section 3). The key is write-only: no endpoint returns it. */
@RestController
@RequestMapping("/api/garmin")
class GarminConnectionController(private val service: GarminConnectionService) {

    @GetMapping("/connection")
    fun connection(request: HttpServletRequest): GarminConnection = service.connection(request.userId())

    @PutMapping("/key")
    fun saveKey(@RequestBody body: SaveKeyRequest, request: HttpServletRequest): GarminConnection =
        service.save(request.userId(), body.apiKey, body.expiresOn)

    @DeleteMapping("/key")
    fun deleteKey(request: HttpServletRequest): ResponseEntity<Void> {
        service.delete(request.userId())
        return ResponseEntity.noContent().build()
    }
}
