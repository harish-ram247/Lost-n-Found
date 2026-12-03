package com.lostnfound.api.config

import com.lostnfound.api.user.CurrentUserArgumentResolver
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import java.time.Clock

@Configuration
class WebConfig(private val currentUserResolver: CurrentUserArgumentResolver) : WebMvcConfigurer {

    /** Lets controllers take an `AppUser` parameter for the signed-in user. */
    override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
        resolvers.add(currentUserResolver)
    }

    /** One clock for "now", so tests could fix the time if needed. */
    @Bean
    fun clock(): Clock = Clock.systemUTC()
}
