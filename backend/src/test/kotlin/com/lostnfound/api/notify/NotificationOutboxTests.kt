package com.lostnfound.api.notify

import com.lostnfound.api.ApiTest
import com.lostnfound.api.RecordingPushSender
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.util.UUID

/** The notification outbox job (decision 0019) against real PostgreSQL, with a recording push sender. */
@ApiTest
class NotificationOutboxTests {

    @Autowired lateinit var jdbc: JdbcClient
    @Autowired lateinit var sender: RecordingPushSender
    @Autowired lateinit var outbox: NotificationOutbox
    @Autowired lateinit var job: NotificationOutboxJob
    @Autowired lateinit var props: OutboxProperties
    @Autowired lateinit var tx: TransactionTemplate

    lateinit var user: UUID

    @BeforeEach
    fun setUp() {
        jdbc.sql("DELETE FROM items").update()
        jdbc.sql("DELETE FROM users").update()
        sender.reset()
        user = jdbc.sql("INSERT INTO users (firebase_uid, email) VALUES ('u1', 'u1@campus.test') RETURNING id")
            .query(UUID::class.java).single()
    }

    private fun device(fid: String) {
        jdbc.sql("INSERT INTO devices (user_id, fid) VALUES (:u, :fid)").param("u", user).param("fid", fid).update()
    }

    private fun enqueue(): UUID = tx.execute {
        outbox.enqueue(user, NotificationType.CLAIM_RECEIVED, "New claim", "Someone says it's theirs.", mapOf("itemId" to "i1"))
    }!!

    private fun row(id: UUID): Map<String, Any?> =
        jdbc.sql("SELECT push_status, attempts, next_try_at > now() AS waiting, last_error FROM notifications WHERE id = :id")
            .param("id", id).query().singleRow()

    private fun makeDue() {
        jdbc.sql("UPDATE notifications SET next_try_at = now() - interval '1 second' WHERE push_status = 'PENDING'").update()
    }

    @Test
    fun `sends to every device once, with the notification ID for de-duplication`() {
        device("phone")
        device("tablet")
        val id = enqueue()

        assertThat(job.run().sent).isEqualTo(1)
        assertThat(sender.sent.map { it.first }).containsExactlyInAnyOrder("phone", "tablet")
        assertThat(sender.sent.first().second.data)
            .containsEntry("notificationId", id.toString())
            .containsEntry("type", "CLAIM_RECEIVED")
            .containsEntry("itemId", "i1")
        // The tag makes Android replace, not repeat, a notification that arrives twice
        assertThat(sender.sent.map { it.second.tag }.toSet()).containsExactly(id.toString())
        assertThat(row(id)["push_status"]).isEqualTo("SENT")

        assertThat(job.run().total).isEqualTo(0)
        assertThat(sender.sent).hasSize(2)
    }

    @Test
    fun `a user with no phone registered isn't retried`() {
        val id = enqueue()
        assertThat(job.run().noDevice).isEqualTo(1)
        assertThat(row(id)["push_status"]).isEqualTo("NO_DEVICE")
    }

    @Test
    fun `failures are retried later, not straight away`() {
        device("phone")
        sender.failingFids += "phone"
        val id = enqueue()

        assertThat(job.run().retrying).isEqualTo(1)
        assertThat(row(id)).containsEntry("attempts", 1).containsEntry("waiting", true).containsEntry("last_error", "UNAVAILABLE")
        assertThat(job.run().total).isEqualTo(0) // not due yet

        sender.failingFids.clear()
        makeDue()
        assertThat(job.run().sent).isEqualTo(1)
        assertThat(row(id)).containsEntry("push_status", "SENT").containsEntry("attempts", 2)
    }

    @Test
    fun `gives up after the last attempt`() {
        device("phone")
        sender.failingFids += "phone"
        val id = enqueue()
        repeat(props.maxAttempts) { makeDue(); job.run() }
        assertThat(row(id)).containsEntry("push_status", "FAILED").containsEntry("attempts", props.maxAttempts)
    }

    @Test
    fun `uninstalled apps are forgotten`() {
        device("old-phone")
        sender.goneFids += "old-phone"
        val id = enqueue()
        assertThat(job.run().noDevice).isEqualTo(1)
        assertThat(row(id)["push_status"]).isEqualTo("NO_DEVICE")
        assertThat(jdbc.sql("SELECT count(*) FROM devices").query(Int::class.java).single()).isEqualTo(0)
    }

    @Test
    fun `with notifications off, rows wait without using up attempts`() {
        device("phone")
        sender.enabled = false
        val id = enqueue()
        assertThat(job.run().total).isEqualTo(0)
        assertThat(row(id)).containsEntry("push_status", "PENDING").containsEntry("attempts", 0)
    }

    @Test
    fun `a notification can't be saved outside the transaction of its event`() {
        assertThrows<IllegalTransactionStateException> {
            outbox.enqueue(user, NotificationType.CLAIM_APPROVED, "t", "b", emptyMap())
        }
    }

    @Test
    fun `the gap between retries doubles, up to a cap`() {
        assertThat(job.retryDelay(1)).isEqualTo(Duration.ofSeconds(30))
        assertThat(job.retryDelay(2)).isEqualTo(Duration.ofSeconds(60))
        assertThat(job.retryDelay(3)).isEqualTo(Duration.ofSeconds(120))
        assertThat(job.retryDelay(30)).isEqualTo(Duration.ofHours(1))
    }
}
