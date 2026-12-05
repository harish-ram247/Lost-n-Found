package com.lostnfound.api.cleanup

import com.lostnfound.api.config.CleanupProperties
import com.lostnfound.api.item.ItemRepository
import com.lostnfound.api.notify.NotificationInboxRepository
import com.lostnfound.api.photo.PhotoService
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration

/**
 * Deletes items (and their photos) 7 days after they expire (decision 0014).
 * Works in small batches, each in its own transaction, so locks are held only briefly.
 */
@Component
class ExpiredItemCleanup(
    private val items: ItemRepository,
    private val photos: PhotoService,
    private val tx: TransactionTemplate,
    private val props: CleanupProperties,
    private val clock: Clock,
    private val notifications: NotificationInboxRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    data class Result(val items: Int, val photos: Int)

    @Scheduled(cron = "\${app.cleanup.cron}", zone = "\${app.cleanup.zone}")
    fun scheduledRun() {
        val result = run()
        log.info("Expired-item cleanup deleted {} items and {} photos", result.items, result.photos)
        log.info("Deleted {} notifications older than {} days", deleteOldNotifications(), props.notificationDays)
    }

    /**
     * Notifications are kept [CleanupProperties.notificationDays] days (decision 0020): long enough to
     * read after a holiday, short enough not to keep a history of everyone's claims.
     */
    fun deleteOldNotifications(): Int =
        notifications.deleteCreatedBefore(clock.instant().minus(Duration.ofDays(props.notificationDays)))

    fun run(batchSize: Int = props.batchSize): Result {
        val cutoff = clock.instant().minus(Duration.ofDays(props.graceDays))
        var total = Result(0, 0)
        while (true) {
            // TransactionTemplate, not @Transactional: a call from inside this class would skip
            // Spring's proxy, so the annotation would silently do nothing.
            val batch = tx.execute { deleteBatch(cutoff, batchSize) } ?: break
            total = Result(total.items + batch.items, total.photos + batch.photos)
            // A short batch means nothing is left (or another server holds the rest)
            if (batch.items < batchSize) break
        }
        return total
    }

    private fun deleteBatch(cutoff: java.time.Instant, size: Int): Result {
        val ids = items.lockExpiredIds(cutoff, size)
        if (ids.isEmpty()) return Result(0, 0)
        val photoIds = photos.photosFor(ids).values.flatten().map { it.id }
        items.deleteAll(ids) // photo rows go too (ON DELETE CASCADE)
        photos.deleteFilesAfterCommit(photoIds)
        return Result(ids.size, photoIds.size)
    }
}

/**
 * Turns on @Scheduled jobs (this cleanup and the notification outbox). Tests switch it off with
 * app.jobs.enabled=false and call each job's run() directly, so nothing runs behind their back.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty("app.jobs.enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfig
