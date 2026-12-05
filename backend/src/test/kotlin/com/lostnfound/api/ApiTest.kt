package com.lostnfound.api

import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import

/**
 * Settings shared by every API test class. Spring reuses one running app (and one database
 * container) for all classes with identical settings, so keeping them in one place keeps the
 * suite fast; a class with even one different property would start a second app.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@SpringBootTest(
    properties = [
        "app.auth.firebase-project-id=lostnfound-test",
        "app.auth.allowed-email-domains=campus.test",
        "app.photos.dir=build/test-photos",
        // Tests call the jobs (cleanup, notification outbox) directly instead of waiting for their schedules
        "app.jobs.enabled=false",
        "springdoc.api-docs.enabled=true",
        // Many test classes share users like "finder" in one app; RateLimitTests checks the limiter itself
        "app.rate-limits.enabled=false",
    ],
)
@Import(TestcontainersConfiguration::class, TestPushConfiguration::class, TestEmbeddingConfiguration::class)
annotation class ApiTest
