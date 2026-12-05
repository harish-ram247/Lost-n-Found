package com.lostnfound.api.user

import com.lostnfound.api.config.AuthProperties
import com.lostnfound.api.error.ForbiddenException
import org.springframework.core.MethodParameter
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.stereotype.Component
import org.springframework.stereotype.Repository
import org.springframework.stereotype.Service
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import java.util.UUID

enum class Role { MEMBER, STAFF, ADMIN }

/** A signed-in user of this app, stored in our own `users` table. */
data class AppUser(
    val id: UUID,
    val firebaseUid: String,
    val email: String,
    val displayName: String?,
    val role: Role,
) {
    val isStaffOrAdmin: Boolean get() = role == Role.STAFF || role == Role.ADMIN

    /**
     * Stops the request with 403 unless this user is staff or admin. The role is read from
     * the database on every request, so removing someone's role takes effect at once.
     */
    fun requireStaff(message: String) {
        if (!isStaffOrAdmin) throw ForbiddenException(message)
    }
}

@Repository
class UserRepository(private val jdbc: JdbcClient) {

    fun findByFirebaseUid(uid: String): AppUser? =
        jdbc.sql("SELECT id, firebase_uid, email, display_name, role FROM users WHERE firebase_uid = :uid")
            .param("uid", uid)
            .query { rs, _ ->
                AppUser(
                    id = rs.getObject("id", UUID::class.java),
                    firebaseUid = rs.getString("firebase_uid"),
                    email = rs.getString("email"),
                    displayName = rs.getString("display_name"),
                    role = Role.valueOf(rs.getString("role")),
                )
            }
            .optional()
            .orElse(null)

    /**
     * Locks the user's row until the transaction ends, so two requests by the same user that
     * count-then-insert (claim limits) run one after the other. NO KEY UPDATE, not UPDATE: it
     * doesn't block other transactions inserting rows that reference this user (they take KEY SHARE).
     */
    fun lock(id: UUID) {
        jdbc.sql("SELECT id FROM users WHERE id = :id FOR NO KEY UPDATE").param("id", id).query(UUID::class.java).optional()
    }

    /** Security desk staff and admins: they decide claims on items held at the desk. */
    fun staffIds(): List<UUID> =
        jdbc.sql("SELECT id FROM users WHERE role IN ('STAFF', 'ADMIN')").query(UUID::class.java).list().filterNotNull()

    /** Creates the user if missing. Safe if two requests race: the second insert does nothing. */
    fun insertIfMissing(uid: String, email: String, displayName: String?) {
        jdbc.sql(
            """
            INSERT INTO users (firebase_uid, email, display_name)
            VALUES (:uid, :email, :name)
            ON CONFLICT (firebase_uid) DO NOTHING
            """,
        )
            .param("uid", uid)
            .param("email", email)
            .param("name", displayName)
            .update()
    }
}

/**
 * Turns a valid Firebase token into an AppUser, enforcing who may use the app:
 * a verified email address on an allowed campus domain. This runs on the server,
 * so a modified app can't skip it.
 */
@Service
class UserService(private val users: UserRepository, private val props: AuthProperties) {

    fun resolve(token: Jwt): AppUser {
        val email = token.getClaimAsString("email")?.trim()?.lowercase()
            ?: throw ForbiddenException("Your account has no email address.")
        if (token.getClaimAsBoolean("email_verified") != true) {
            throw ForbiddenException("Verify your email address before using LostnFound.")
        }
        val domain = email.substringAfterLast('@')
        val allowed = props.allowedEmailDomains.map { it.trim().lowercase() }
        if (domain !in allowed) {
            throw ForbiddenException("Sign in with your campus email address.")
        }

        // The token validator already requires a subject; this keeps Kotlin's null-safety honest.
        val uid = token.subject ?: throw ForbiddenException("Sign-in token has no user ID.")
        return users.findByFirebaseUid(uid) ?: run {
            users.insertIfMissing(uid, email, token.getClaimAsString("name"))
            users.findByFirebaseUid(uid) ?: error("User $uid missing right after insert")
        }
    }
}

/** Supplies the signed-in AppUser to any controller method that declares one. */
@Component
class CurrentUserArgumentResolver(private val userService: UserService) : HandlerMethodArgumentResolver {

    override fun supportsParameter(parameter: MethodParameter): Boolean =
        parameter.parameterType == AppUser::class.java

    override fun resolveArgument(
        parameter: MethodParameter,
        mavContainer: ModelAndViewContainer?,
        webRequest: NativeWebRequest,
        binderFactory: WebDataBinderFactory?,
    ): AppUser {
        val auth = SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken
            ?: throw ForbiddenException("Sign in required.")
        return userService.resolve(auth.token)
    }
}
