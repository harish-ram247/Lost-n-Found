package com.lostnfound.api

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import kotlin.test.assertNotNull

@SpringBootTest
@Import(TestcontainersConfiguration::class)
class LostnFoundApplicationTests {

    @Autowired
    lateinit var jdbc: JdbcTemplate

    @Test
    fun `flyway migration enables pgvector`() {
        val version = jdbc.queryForList(
            "SELECT extversion FROM pg_extension WHERE extname = 'vector'",
            String::class.java,
        ).firstOrNull()

        assertNotNull(version, "pgvector extension should be installed by migration V1")
    }
}
