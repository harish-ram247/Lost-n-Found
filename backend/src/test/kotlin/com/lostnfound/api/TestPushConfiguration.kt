package com.lostnfound.api

import com.lostnfound.api.push.PushMessage
import com.lostnfound.api.push.PushSender
import com.lostnfound.api.push.SendResult
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.util.concurrent.CopyOnWriteArrayList

/** Replaces the real FCM sender in API tests: nothing leaves the machine. */
@TestConfiguration(proxyBeanMethods = false)
class TestPushConfiguration {
    @Bean
    @Primary
    fun recordingPushSender() = RecordingPushSender()
}

/** Records every send. Tests choose the answer for each device and can switch notifications off. */
class RecordingPushSender : PushSender {
    override var enabled = true
    val sent = CopyOnWriteArrayList<Pair<String, PushMessage>>()
    /** Installs FCM should report as gone (uninstalled app, signed out). */
    val goneFids = mutableSetOf<String>()
    val failingFids = mutableSetOf<String>()

    override fun send(fid: String, message: PushMessage): SendResult = when (fid) {
        in goneFids -> SendResult.Gone
        in failingFids -> SendResult.Failed("UNAVAILABLE")
        else -> SendResult.Sent.also { sent += fid to message }
    }

    fun reset() {
        enabled = true
        sent.clear()
        goneFids.clear()
        failingFids.clear()
    }
}
