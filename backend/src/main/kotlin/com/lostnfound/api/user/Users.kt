package com.lostnfound.api.user

import com.lostnfound.api.config.AuthProperties
import com.lostnfound.api.error.ForbiddenException
import org.springframework.core.MethodParameter
import org.springframework.jdbc.core.RowMapper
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
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

enum class Role { MEMBER, STAFF, ADMIN }

/** A signed-in user of this app, stored in our own `users` table. */
data class AppUser(
    val id: UUID,
    val firebaseUid: String,
    val email: String,
    val displayName: String?,
    val role: Role,
    /** Set only while a block is in force (decision 0022): a past block loads as null. */
    val blockedUntil: Instant? = null,
    val blockedReason: String? = null,
    /** Rejected claims before this don't count towards the claim pause; staff set it to lift a pause. */
    val claimsResetAt: Instant? = null,
) {
    val isStaffOrAdmin: Boolean get() = role == Role.STAFF || role == Role.ADMIN

    /**
     * Stops the request with 403 if this user is blocked. Blocked users can still browse and follow
     * their own claims; posting, claiming, uploading and reporting call this first.
     */
    fun requireNotBlocked() {
        val until = blockedUntil ?: return
        val why = blockedReason?.let { ": $it" } ?: ""
        throw ForbiddenException(
            "Your account is blocked until ${BLOCK_DATE.format(until)}$why. If this is a mistake, visit the security desk.",
        )
    }

    /**
     * Stops the request with 403 unless this user is staff or admin. The role is read from
     * the database on every request, so removing someone's role takes effect at once.
     */
    fun requireStaff(message: String) {
        if (!isStaffOrAdmin) throw ForbiddenException(message)
    }

    private companion object {
        val BLOCK_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneId.of("Asia/Kolkata"))
    }
}

@Repository
class UserRepository(private val jdbc: JdbcClient) {

    // A block that has ended loads as null, so "is blocked" is just "blockedUntil != null".
    private val select = """
        SELECT id, firebase_uid, email, display_name, role, claims_reset_at,
               CASE WHEN blocked_until > now() THEN blocked_until END AS blocked_until,
               CASE WHEN blocked_until > now() THEN blocked_reason END AS blocked_reason
        FROM users
    """.trimIndent()

    private val mapper = RowMapper { rs, _ ->
        AppUser(
            id = rs.getObject("id", UUID::class.java),
            firebaseUid = rs.getString("firebase_uid"),
            email = rs.getString("email"),
            displayName = rs.getString("display_name"),
            role = Role.valueOf(rs.getString("role")),
            blockedUntil = rs.getObject("blocked_until", OffsetDateTime::class.java)?.toInstant(),
            blockedReason = rs.getString("blocked_reason"),
            claimsResetAt = rs.getObject("claims_reset_at", OffsetDateTime::class.java)?.toInstant(),
        )
    }

    fun findByFirebaseUid(uid: String): AppUser? =
        jdbc.sql("$select WHERE firebase_uid = :uid").param("uid", uid).query(mapper).optional().orElse(null)

    fun findById(id: UUID): AppUser? =
        jdbc.sql("$select WHERE id = :id").param("id", id).query(mapper).optional().orElse(null)

    fun findByIdForUpdate(id: UUID): AppUser? =
        jdbc.sql("$select WHERE id = :id FOR NO KEY UPDATE").param("id", id).query(mapper).optional().orElse(null)

    /** Staff only (decision 0022). Pass null [until] to unblock. */
    fun setBlock(id: UUID, until: Instant?, reason: String?) {
        jdbc.sql("UPDATE users SET blocked_until = :until, blocked_reason = :reason WHERE id = :id")
            .param("until", until?.atOffset(ZoneOffset.UTC))
            .param("reason", reason)
            .param("id", id)
            .update()
    }

    fun setClaimsReset(id: UUID, at: Instant) {
        jdbc.sql("UPDATE users SET claims_reset_at = :at WHERE id = :id")
            .param("at", at.atOffset(ZoneOffset.UTC)).param("id", id).update()
    }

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
