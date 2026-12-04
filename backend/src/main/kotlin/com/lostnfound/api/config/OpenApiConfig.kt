package com.lostnfound.api.config

import com.lostnfound.api.user.AppUser
import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springdoc.core.utils.SpringDocUtils
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * The OpenAPI description of the API (decision 0015). springdoc reads the controllers and
 * builds it at runtime, so it can't drift from the code.
 */
@Configuration
class OpenApiConfig {

    init {
        // AppUser is filled in from the sign-in token (CurrentUserArgumentResolver), not sent by
        // the client, so it must not appear as a request parameter in the docs.
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(AppUser::class.java)
    }

    @Bean
    fun openApi(): OpenAPI = OpenAPI()
        .info(
            Info()
                .title("LostnFound API")
                .version("v1")
                .description(
                    """
                    Campus lost-and-found. Every endpoint needs a Firebase ID token for a verified
                    campus email: click **Authorize** and paste the token (without "Bearer").
                    Errors use RFC 9457 problem details; `detail` is safe to show to users.
                    """.trimIndent(),
                ),
        )
        .components(
            Components().addSecuritySchemes(
                FIREBASE,
                SecurityScheme()
                    .type(SecurityScheme.Type.HTTP)
                    .scheme("bearer")
                    .bearerFormat("JWT")
                    .description("Firebase ID token. Lasts about an hour."),
            ),
        )
        // Applies to every endpoint
        .addSecurityItem(SecurityRequirement().addList(FIREBASE))

    companion object {
        const val FIREBASE = "firebase"
    }
}
