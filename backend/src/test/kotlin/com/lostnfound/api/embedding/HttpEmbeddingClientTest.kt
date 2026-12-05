package com.lostnfound.api.embedding

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper

/** The HTTP conversation with the ML service's /embed (ml/app/main.py), against a fake server. */
class HttpEmbeddingClientTest {

    private val builder = RestClient.builder().baseUrl("http://ml:8000")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val client = HttpEmbeddingClient(builder.build(), JsonMapper.builder().build())

    @Test
    fun `posts the texts and reads one vector per text and the model`() {
        server.expect(requestTo("http://ml:8000/embed"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.texts[0]").value("Black wallet. Leather"))
            .andExpect(jsonPath("$.texts[1]").value("Keys. Bike keys"))
            .andRespond(
                withSuccess(
                    """{"model":"m1","dimensions":2,"vectors":[[0.5,-0.25],[1.0,0.0]]}""",
                    MediaType.APPLICATION_JSON,
                ),
            )

        val result = client.embed(listOf("Black wallet. Leather", "Keys. Bike keys"))

        assertThat(result.model).isEqualTo("m1")
        assertThat(result.vectors.map { it.toList() }).containsExactly(listOf(0.5f, -0.25f), listOf(1.0f, 0.0f))
        server.verify()
    }

    @Test
    fun `an error answer or a missing vector throws, so the job saves nothing`() {
        server.expect(requestTo("http://ml:8000/embed")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE))
        assertThrows<Exception> { client.embed(listOf("a")) }

        server.reset()
        server.expect(requestTo("http://ml:8000/embed"))
            .andRespond(withSuccess("""{"model":"m1","dimensions":2,"vectors":[[0.5,0.5]]}""", MediaType.APPLICATION_JSON))
        assertThrows<IllegalStateException> { client.embed(listOf("a", "b")) }
    }
}
