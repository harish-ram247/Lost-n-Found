package com.lostnfound.api

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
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

    @Autowired
    lateinit var context: WebApplicationContext

    /** With default settings (as on a deployed server) the API docs are not published. */
    @Test
    fun `API docs are off by default`() {
        val mvc = MockMvcBuilders.webAppContextSetup(context).apply<DefaultMockMvcBuilder>(springSecurity()).build()
        mvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized)
        mvc.perform(get("/swagger-ui.html")).andExpect(status().isUnauthorized)
    }
}
