package com.lostnfound.api.config

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtClaimNames
import org.springframework.security.oauth2.jwt.JwtClaimValidator
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.web.SecurityFilterChain

/**
 * The app signs users in with Firebase Auth. Every API request carries the user's
 * Firebase ID token as "Authorization: Bearer <token>", and this API checks it itself:
 * signature (Google's public keys), expiry, issuer and audience. See decision 0009.
 */
@Configuration
class SecurityConfig {

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        @Value("\${springdoc.api-docs.enabled:false}") apiDocsEnabled: Boolean,
    ): SecurityFilterChain {
        http {
            // No cookies or sessions: each request is authenticated by its token,
            // so CSRF protection (which defends cookie-based sessions) isn't needed.
            csrf { disable() }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            authorizeHttpRequests {
                authorize("/actuator/health", permitAll)
                authorize("/actuator/health/**", permitAll)
                // The docs pages are public only when they're switched on (local development).
                // Calling an endpoint from them still needs a sign-in token.
                if (apiDocsEnabled) {
                    authorize("/v3/api-docs/**", permitAll)
                    authorize("/swagger-ui/**", permitAll)
                    authorize("/swagger-ui.html", permitAll)
                }
                authorize(anyRequest, authenticated)
            }
            oauth2ResourceServer { jwt { } }
        }
        return http.build()
    }

    @Bean
    fun jwtDecoder(props: AuthProperties): JwtDecoder {
        // Keys are fetched from Google on first use and cached, not at startup.
        val decoder = NimbusJwtDecoder.withJwkSetUri(props.jwkSetUri).build()
        decoder.setJwtValidator(firebaseTokenValidator(props.firebaseProjectId))
        return decoder
    }
}

/**
 * Checks a decoded Firebase ID token, following Firebase's rules for verifying tokens
 * with a third-party JWT library: issuer and audience must name our project, and the
 * subject (the user's Firebase UID) must be present. Expiry is checked by the defaults.
 */
fun firebaseTokenValidator(projectId: String): OAuth2TokenValidator<Jwt> =
    DelegatingOAuth2TokenValidator(
        JwtValidators.createDefaultWithIssuer("https://securetoken.google.com/$projectId"),
        JwtClaimValidator<List<String>>(JwtClaimNames.AUD) { aud ->
            projectId.isNotBlank() && aud != null && projectId in aud
        },
        JwtClaimValidator<String>(JwtClaimNames.SUB) { sub -> !sub.isNullOrBlank() },
    )
