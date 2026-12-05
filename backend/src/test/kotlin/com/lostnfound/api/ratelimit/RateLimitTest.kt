package com.lostnfound.api.ratelimit

import com.lostnfound.api.error.ApiExceptionHandler
import com.lostnfound.api.error.RateLimitedException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.authentication.TestingAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** The per-user token buckets (decision 0022), with a clock the test moves by hand. */
class RateLimitTest {

    private class MovableClock(var now: Instant = Instant.parse("2026-12-05T10:00:00Z")) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant() = now
        fun advance(d: Duration) { now = now.plus(d) }
    }

    private val clock = MovableClock()
    private val props = RateLimitProperties(
        reads = Limit(5, Duration.ofMinutes(1)),
        writes = Limit(2, Duration.ofMinutes(1)),
        uploads = Limit(1, Duration.ofHours(1)),
    )
    private val limiter = RateLimiter(props, clock)
    private val interceptor = RateLimitInterceptor(limiter, props)

    @AfterEach
    fun signOut() = SecurityContextHolder.clearContext()

    @Test
    fun `a full bucket allows a burst up to its capacity, then says how long to wait`() {
        repeat(5) { assertThat(limiter.tryTake("u1", RequestKind.READ)).isZero() }
        // 5 a minute is one token every 12 seconds
        assertThat(limiter.tryTake("u1", RequestKind.READ)).isEqualTo(12)
    }

    @Test
    fun `tokens come back at the steady rate`() {
        repeat(5) { limiter.tryTake("u1", RequestKind.READ) }
        clock.advance(Duration.ofSeconds(12))
        assertThat(limiter.tryTake("u1", RequestKind.READ)).isZero()
        assertThat(limiter.tryTake("u1", RequestKind.READ)).isGreaterThan(0)
    }

    @Test
    fun `a bucket never holds more than its capacity, however long you wait`() {
        clock.advance(Duration.ofDays(1))
        repeat(5) { assertThat(limiter.tryTake("u1", RequestKind.READ)).isZero() }
        assertThat(limiter.tryTake("u1", RequestKind.READ)).isGreaterThan(0)
    }

    @Test
    fun `each user and each kind of request has its own bucket`() {
        repeat(5) { limiter.tryTake("u1", RequestKind.READ) }
        assertThat(limiter.tryTake("u2", RequestKind.READ)).isZero()
        assertThat(limiter.tryTake("u1", RequestKind.WRITE)).isZero()
    }

    @Test
    fun `the interceptor sorts requests into reads, writes and photo uploads`() {
        signIn("u1")
        assertThat(interceptor.preHandle(request("POST", "/api/items/abc/photos"), MockHttpServletResponse(), Any())).isTrue
        // The one upload is used up, but writes and reads still have tokens
        assertThat(interceptor.preHandle(request("POST", "/api/items"), MockHttpServletResponse(), Any())).isTrue
        assertThat(interceptor.preHandle(request("GET", "/api/items"), MockHttpServletResponse(), Any())).isTrue

        val e = assertThrows<RateLimitedException> {
            interceptor.preHandle(request("POST", "/api/items/abc/photos"), MockHttpServletResponse(), Any())
        }
        assertThat(e.retryAfterSeconds).isEqualTo(3600)
        assertThat(e.message).isEqualTo("Too many photo uploads. Try again in 60 minutes.")
    }

    @Test
    fun `the 429 response carries a Retry-After header`() {
        val response = ApiExceptionHandler().handle(RateLimitedException(12, "Too many requests. Try again in a minute."))
        assertThat(response.statusCode.value()).isEqualTo(429)
        assertThat(response.headers.getFirst("Retry-After")).isEqualTo("12")
        assertThat(response.body!!.detail).isEqualTo("Too many requests. Try again in a minute.")
    }

    @Test
    fun `switched off, nothing is limited`() {
        val off = RateLimitInterceptor(limiter, props.copy(enabled = false))
        signIn("u1")
        repeat(10) { assertThat(off.preHandle(request("POST", "/api/items"), MockHttpServletResponse(), Any())).isTrue }
    }

    private fun signIn(uid: String) {
        SecurityContextHolder.getContext().authentication = TestingAuthenticationToken(uid, null)
    }

    private fun request(method: String, uri: String) = MockHttpServletRequest(method, uri)
}
