package com.attendanceio.api.controller.placement

import com.attendanceio.api.model.placement.PlacementMailRequest
import com.attendanceio.api.service.PlacementMailIntakeService
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * Where the Google script posts placement mails. It proves itself with the identity token Google signs for it, so
 * there is no password to keep: the token must be for the configured account and made by that very script. Off (404)
 * until both are configured.
 */
@RestController
@RequestMapping("/api/placement-mails")
class PlacementMailController(
    private val intake: PlacementMailIntakeService,
    @Value("\${app.placements.mail-account:}") private val account: String,
    @Value("\${app.placements.mail-script-client-id:}") private val scriptClientId: String
) {
    private val log = LoggerFactory.getLogger(PlacementMailController::class.java)
    internal var decoder: JwtDecoder = NimbusJwtDecoder.withJwkSetUri("https://www.googleapis.com/oauth2/v3/certs").build()

    @PostMapping("/intake")
    fun intake(@RequestHeader("X-Script-Identity", required = false) token: String?, @RequestBody mail: PlacementMailRequest): ResponseEntity<Map<String, String>> {
        if (account.isBlank() || scriptClientId.isBlank()) return ResponseEntity.notFound().build()
        if (!fromScript(token)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
        val status = intake.take(mail)
        return ResponseEntity.status(if (status == "REFUSED") HttpStatus.BAD_REQUEST else HttpStatus.OK).body(mapOf("status" to status))
    }

    private fun fromScript(token: String?): Boolean {
        // The decoder checks the signature and expiry
        val jwt: Jwt = token?.takeIf { it.isNotBlank() }?.let { runCatching { decoder.decode(it) }.getOrNull() } ?: return false
        val ok = jwt.getClaimAsString("iss") in setOf("https://accounts.google.com", "accounts.google.com") &&
            jwt.audience.orEmpty().contains(scriptClientId) &&
            jwt.getClaimAsBoolean("email_verified") == true && jwt.getClaimAsString("email").equals(account.trim(), ignoreCase = true)
        if (!ok) log.warn("Placement mail refused: the token is for another account or script")
        return ok
    }
}
