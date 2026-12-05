package com.lostnfound.api.ratelimit

import com.lostnfound.api.error.RateLimitedException
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.servlet.HandlerInterceptor
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil
import kotlin.math.min

/** Up to [capacity] requests at once, refilled evenly over [period]. */
data class Limit(val capacity: Int, val period: Duration)

@ConfigurationProperties("app.rate-limits")
data class RateLimitProperties(
    val enabled: Boolean = true,
    /** Browsing: the feed, item pages and photos. Slows scraping; a person scrolling never meets it. */
    val reads: Limit = Limit(300, Duration.ofMinutes(1)),
    /** Posting, claiming, reporting, deciding. */
    val writes: Limit = Limit(30, Duration.ofMinutes(1)),
    /** Photo uploads: each one costs ~100 MB of memory to decode (decision 0012). */
    val uploads: Limit = Limit(20, Duration.ofHours(1)),
)

enum class RequestKind { READ, WRITE, UPLOAD }

/**
 * Token buckets, one per user per kind of request (decision 0022). A bucket holds up to
 * `capacity` tokens and refills at `capacity / period`; each request takes one. So a user can
 * burst up to the capacity, then gets the steady rate.
 *
 * In memory: enough for one server (plan.md defers Redis). A restart forgets the counts, and two
 * servers would each allow the full rate.
 */
@Component
class RateLimiter(private val props: RateLimitProperties, private val clock: Clock) {

    private class Bucket(var tokens: Double, var updatedAt: Long)

    private val buckets = ConcurrentHashMap<Pair<String, RequestKind>, Bucket>()
    private val calls = AtomicInteger()

    /** Takes a token. Returns 0 if allowed, or the seconds to wait before trying again. */
    fun tryTake(user: String, kind: RequestKind): Long {
        val limit = limitFor(kind)
        val perMilli = limit.capacity.toDouble() / limit.period.toMillis()
        val now = clock.millis()
        if (calls.incrementAndGet() % SWEEP_EVERY == 0) sweep(now)

        val bucket = buckets.computeIfAbsent(user to kind) { Bucket(limit.capacity.toDouble(), now) }
        // One user's requests are rare enough that locking their own bucket costs nothing.
        synchronized(bucket) {
            bucket.tokens = min(limit.capacity.toDouble(), bucket.tokens + (now - bucket.updatedAt) * perMilli)
            bucket.updatedAt = now
            if (bucket.tokens >= 1) {
                bucket.tokens -= 1
                return 0
            }
            // Seconds until the next whole token. The small margin stops floating-point error turning
            // an exact 3600.0000001 into 3601.
            return ceil((1 - bucket.tokens) / perMilli / 1000 - 1e-6).toLong().coerceAtLeast(1)
        }
    }

    fun reset() = buckets.clear()

    private fun limitFor(kind: RequestKind) = when (kind) {
        RequestKind.READ -> props.reads
        RequestKind.WRITE -> props.writes
        RequestKind.UPLOAD -> props.uploads
    }

    /** A bucket untouched for a whole period is full again, the same as no bucket: drop it. */
    private fun sweep(now: Long) {
        buckets.entries.removeIf { (key, bucket) -> now - bucket.updatedAt > limitFor(key.second).period.toMillis() }
    }

    private companion object {
        const val SWEEP_EVERY = 1000
    }
}

/**
 * Runs after Spring Security has checked the token, so every request here has a user. Limits are
 * per user, not per IP address: on campus Wi-Fi hundreds of students share one address.
 * Requests without a valid token are rejected before this, cheaply, by the token check.
 */
@Component
class RateLimitInterceptor(private val limiter: RateLimiter, private val props: RateLimitProperties) : HandlerInterceptor {

    override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
        if (!props.enabled) return true
        val user = SecurityContextHolder.getContext().authentication?.name ?: return true
        val kind = kindOf(request)
        val wait = limiter.tryTake(user, kind)
        if (wait > 0) {
            throw RateLimitedException(
                wait,
                when (kind) {
                    RequestKind.UPLOAD -> "Too many photo uploads. Try again in ${minutes(wait)}."
                    else -> "Too many requests. Try again in ${minutes(wait)}."
                },
            )
        }
        return true
    }

    private fun kindOf(request: HttpServletRequest): RequestKind = when {
        request.method == "GET" || request.method == "HEAD" -> RequestKind.READ
        request.method == "POST" && UPLOAD_PATH.matches(request.requestURI) -> RequestKind.UPLOAD
        else -> RequestKind.WRITE
    }

    private fun minutes(seconds: Long) = if (seconds < 60) "a minute" else "${ceil(seconds / 60.0).toLong()} minutes"

    private companion object {
        val UPLOAD_PATH = Regex("^/api/items/[^/]+/photos/?$")
    }
}
