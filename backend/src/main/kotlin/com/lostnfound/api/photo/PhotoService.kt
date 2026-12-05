package com.lostnfound.api.photo

import com.lostnfound.api.error.BadRequestException
import com.lostnfound.api.error.ConflictException
import com.lostnfound.api.error.ForbiddenException
import com.lostnfound.api.error.NotFoundException
import com.lostnfound.api.item.ItemRepository
import com.lostnfound.api.user.AppUser
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.util.UUID

enum class PhotoSize(val fileName: String) { LARGE("large.jpg"), THUMB("thumb.jpg") }

@Service
class PhotoService(
    private val items: ItemRepository,
    private val photos: PhotoRepository,
    private val storage: PhotoStorage,
    private val processor: PhotoProcessor,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun add(user: AppUser, itemId: UUID, upload: ByteArray): Photo {
        user.requireNotBlocked()
        val item = items.findById(itemId) ?: throw NotFoundException("Item not found.")
        if (item.reporterId != user.id && !user.isStaffOrAdmin) {
            throw ForbiddenException("Only the person who reported this item can add photos.")
        }
        val processed = processor.process(upload)

        // Files first, then the row: if the row fails, remove the files again.
        // (The reverse order could leave a row pointing at a missing file.)
        val id = UUID.randomUUID()
        storage.save(key(id, PhotoSize.LARGE), processed.large)
        storage.save(key(id, PhotoSize.THUMB), processed.thumb)
        try {
            val position = photos.insertInFreeSlot(id, itemId, processed.width, processed.height)
                ?: throw ConflictException("An item can have at most 3 photos. Delete one first.")
            return Photo(id, itemId, position, processed.width, processed.height)
        } catch (e: Exception) {
            deleteFiles(listOf(id))
            throw when (e) {
                is DuplicateKeyException -> ConflictException("Another photo was added at the same moment. Try again.")
                // The item was deleted between our check and the insert
                is DataIntegrityViolationException -> NotFoundException("Item not found.")
                else -> e
            }
        }
    }

    fun load(photoId: UUID, size: PhotoSize): ByteArray {
        // Look up the row first, so files whose photo was deleted are never served
        photos.findById(photoId) ?: throw NotFoundException("Photo not found.")
        return storage.load(key(photoId, size)) ?: throw NotFoundException("Photo not found.")
    }

    @Transactional
    fun delete(user: AppUser, photoId: UUID) {
        val photo = photos.findById(photoId) ?: throw NotFoundException("Photo not found.")
        val item = items.findById(photo.itemId) ?: throw NotFoundException("Photo not found.")
        if (item.reporterId != user.id && !user.isStaffOrAdmin) {
            throw ForbiddenException("Only the person who reported this item can delete its photos.")
        }
        photos.delete(photoId)
        deleteFilesAfterCommit(listOf(photoId))
    }

    fun photosFor(itemIds: Collection<UUID>): Map<UUID, List<Photo>> =
        photos.findByItemIds(itemIds).groupBy(Photo::itemId)

    /**
     * Deletes files only once the database change is committed. If the transaction rolled back,
     * the rows would still exist and must keep their files.
     */
    fun deleteFilesAfterCommit(photoIds: List<UUID>) {
        if (photoIds.isEmpty()) return
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCommit() = deleteFiles(photoIds)
            })
        } else {
            deleteFiles(photoIds)
        }
    }

    private fun deleteFiles(photoIds: List<UUID>) {
        for (id in photoIds) {
            for (size in PhotoSize.entries) {
                // A file left behind only wastes space; it must not fail the user's request
                runCatching { storage.delete(key(id, size)) }
                    .onFailure { log.warn("Couldn't delete photo file {} ({})", id, size, it) }
            }
        }
    }

    private fun key(id: UUID, size: PhotoSize) = "$id/${size.fileName}"

    companion object {
        fun parseSize(value: String): PhotoSize =
            PhotoSize.entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
                ?: throw BadRequestException("size must be large or thumb.")
    }
}
