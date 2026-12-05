package com.lostnfound.api.config

import com.lostnfound.api.ratelimit.RateLimitInterceptor
import com.lostnfound.api.user.CurrentUserArgumentResolver
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import java.time.Clock

@Configuration
class WebConfig(
    private val currentUserResolver: CurrentUserArgumentResolver,
    private val rateLimits: RateLimitInterceptor,
) : WebMvcConfigurer {

    /** Per-user request limits on the API (decision 0022). */
    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(rateLimits).addPathPatterns("/api/**")
    }

    /** Lets controllers take an `AppUser` parameter for the signed-in user. */
    override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
        resolvers.add(currentUserResolver)
    }
}

/**
 * One clock for "now", so tests could fix the time if needed. In its own class, not WebConfig:
 * the rate limiter needs the clock, and WebConfig needs the rate limiter.
 */
@Configuration
class ClockConfig {
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}
