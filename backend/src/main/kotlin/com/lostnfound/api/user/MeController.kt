package com.lostnfound.api.user

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.RestController

data class MeResponse(val email: String, val displayName: String?, val role: Role)

@RestController
@Tag(name = "Me", description = "The signed-in user")
@RequestMapping("/api/me")
class MeController {

    /** The app calls this right after sign-in: it creates the user on first use and returns the profile. */
    @Operation(summary = "Your profile. The first call creates your account.")
    @GetMapping
    fun me(user: AppUser) = MeResponse(user.email, user.displayName, user.role)
}
