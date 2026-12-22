package com.attendanceio.api.controller.placement

import com.attendanceio.api.model.placement.PlacementMailRequest
import com.attendanceio.api.service.PlacementMailIntakeService
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import kotlin.test.assertEquals

class PlacementMailControllerTest {
    private val mail = PlacementMailRequest(messageId = "m1")
    private val intake = mock(PlacementMailIntakeService::class.java).also { `when`(it.take(mail)).thenReturn("PENDING") }

    private fun controller(account: String = "me@dau.ac.in", client: String = "script") = PlacementMailController(intake, account, client).apply {
        decoder = JwtDecoder { t ->
            if (t == "forged") throw BadJwtException("bad signature")
            val (aud, email, verified, iss) = t.split(",")
            Jwt.withTokenValue(t).header("alg", "RS256").claim("iss", iss).audience(listOf(aud)).claim("email", email).claim("email_verified", verified == "true").build()
        }
    }

    @Test
    fun `only this script in this account gets in`() {
        val g = "https://accounts.google.com"
        for (bad in listOf(null, "", "forged", "other,me@dau.ac.in,true,$g", "script,you@dau.ac.in,true,$g", "script,me@dau.ac.in,false,$g", "script,me@dau.ac.in,true,https://evil.example"))
            assertEquals(401, controller().intake(bad, mail).statusCode.value(), "$bad")
        verifyNoInteractions(intake)
        assertEquals(mapOf("status" to "PENDING"), controller().intake("script,me@dau.ac.in,true,$g", mail).body)
    }

    @Test
    fun `off until configured`() {
        assertEquals(404, controller(account = "").intake("x", mail).statusCode.value())
        assertEquals(404, controller(client = "").intake("x", mail).statusCode.value())
    }
}
