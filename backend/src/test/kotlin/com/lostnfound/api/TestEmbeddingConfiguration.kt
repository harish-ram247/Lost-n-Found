package com.lostnfound.api

import com.lostnfound.api.embedding.EmbeddingClient
import com.lostnfound.api.embedding.Embeddings
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.util.concurrent.CopyOnWriteArrayList

/** Replaces the ML service in API tests: no model, no network. */
@TestConfiguration(proxyBeanMethods = false)
class TestEmbeddingConfiguration {
    @Bean
    @Primary
    fun fakeEmbeddingClient() = FakeEmbeddingClient()
}

/**
 * Answers like the ML service with made-up vectors: the same text always gives the same vector.
 * Tests can make it fail (the service is down) or claim to run another model.
 */
class FakeEmbeddingClient : EmbeddingClient {
    override var enabled = true
    var down = false
    var model = "sentence-transformers/all-MiniLM-L6-v2"
    var dimensions = 384
    val requests = CopyOnWriteArrayList<List<String>>()

    override fun embed(texts: List<String>): Embeddings {
        if (down) throw java.net.ConnectException("Connection refused")
        requests += texts
        return Embeddings(model, texts.map { t -> FloatArray(dimensions) { i -> ((t.hashCode() + i) % 7) / 7f } })
    }

    fun reset() {
        enabled = true
        down = false
        model = "sentence-transformers/all-MiniLM-L6-v2"
        dimensions = 384
        requests.clear()
    }
}
