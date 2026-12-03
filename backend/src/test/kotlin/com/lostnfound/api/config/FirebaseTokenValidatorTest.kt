package com.lostnfound.api.config

import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.jwt.Jwt
import java.time.Instant
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The claim checks Firebase requires, without needing Google's keys. */
class FirebaseTokenValidatorTest {

    private val validator = firebaseTokenValidator("lostnfound-test")

    private fun token(
        issuer: String = "https://securetoken.google.com/lostnfound-test",
        audience: String = "lostnfound-test",
        subject: String = "uid-123",
        expiresAt: Instant = Instant.now().plusSeconds(3600),
    ): Jwt = Jwt.withTokenValue("token")
        .header("alg", "RS256")
        .issuer(issuer)
        .audience(listOf(audience))
        .subject(subject)
        .issuedAt(expiresAt.minusSeconds(3600))
        .expiresAt(expiresAt)
        .build()

    @Test
    fun `accepts a token for our project`() {
        assertFalse(validator.validate(token()).hasErrors())
    }

    @Test
    fun `rejects a token from another Firebase project`() {
        assertTrue(validator.validate(token(issuer = "https://securetoken.google.com/other")).hasErrors())
        assertTrue(validator.validate(token(audience = "other")).hasErrors())
    }

    @Test
    fun `rejects an expired token`() {
        assertTrue(validator.validate(token(expiresAt = Instant.now().minusSeconds(600))).hasErrors())
    }

    @Test
    fun `rejects every token when no project is configured`() {
        val unconfigured = firebaseTokenValidator("")
        val t = token(issuer = "https://securetoken.google.com/", audience = "")
        assertTrue(unconfigured.validate(t).hasErrors())
    }
}
