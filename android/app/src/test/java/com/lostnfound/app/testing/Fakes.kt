package com.lostnfound.app.testing

import com.lostnfound.app.data.AppNotification
import com.lostnfound.app.data.Category
import com.lostnfound.app.data.NotificationList
import com.lostnfound.app.data.NotificationRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.lostnfound.app.data.Claim
import com.lostnfound.app.data.ClaimRepository
import com.lostnfound.app.data.ClaimStatus
import com.lostnfound.app.data.ItemClaims
import com.lostnfound.app.data.CreateItemRequest
import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.Item
import com.lostnfound.app.data.ItemPage
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.data.Me
import com.lostnfound.app.data.PhotoCompressor
import com.lostnfound.app.data.PhotoRef
import com.lostnfound.app.data.PhotoUploader
import com.lostnfound.app.data.ProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.IOException

/**
 * ViewModels launch on Dispatchers.Main, which only exists on a real device.
 * This rule swaps in a test dispatcher that the test controls (advanceUntilIdle runs queued work).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = StandardTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

fun item(
    id: String,
    type: ItemType = ItemType.LOST,
    mine: Boolean = false,
    custody: Custody? = if (type == ItemType.FOUND) Custody.WITH_FINDER else null,
    status: String = "OPEN",
) = Item(
    id = id,
    type = type,
    title = "Item $id",
    description = "A test item",
    category = Category.OTHER,
    placeNote = "Library",
    eventTime = "2026-12-01T10:00:00Z",
    custody = custody,
    status = status,
    createdAt = "2026-12-01T10:00:00Z",
    expiresAt = "2026-12-31T10:00:00Z",
    mine = mine,
)

/** An in-memory ItemRepository that records calls and can be told to fail. */
class FakeItemRepository(var all: List<Item> = emptyList(), private val pageSize: Int = 2) : ItemRepository {

    var failNext: Exception? = null
    val feedCalls = mutableListOf<Pair<ItemType?, String?>>()
    val created = mutableListOf<CreateItemRequest>()
    val deleted = mutableListOf<String>()
    /** itemId to uploaded bytes, in upload order */
    val uploads = mutableListOf<Pair<String, ByteArray>>()
    /** Uploads of these exact bytes fail, to test partial failure. */
    val failUploadsOf = mutableSetOf<String>()
    override val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private fun maybeFail() {
        failNext?.let { failNext = null; throw it }
    }

    /** The cursor is just the index of the next item: enough to test paging. */
    override suspend fun feed(type: ItemType?, cursor: String?, limit: Int): ItemPage {
        feedCalls += type to cursor
        maybeFail()
        val matching = all.filter { type == null || it.type == type }
        val start = cursor?.toInt() ?: 0
        val end = minOf(start + pageSize, matching.size)
        return ItemPage(matching.subList(start, end), if (end < matching.size) end.toString() else null)
    }

    override suspend fun mine(cursor: String?, limit: Int): ItemPage {
        feedCalls += null to cursor
        maybeFail()
        val matching = all.filter { it.mine }
        val start = cursor?.toInt() ?: 0
        val end = minOf(start + pageSize, matching.size)
        return ItemPage(matching.subList(start, end), if (end < matching.size) end.toString() else null)
    }

    override suspend fun item(id: String): Item {
        maybeFail()
        return all.firstOrNull { it.id == id } ?: throw IOException("not found")
    }

    override suspend fun create(request: CreateItemRequest): Item {
        maybeFail()
        created += request
        return item("new-${created.size}", request.type, mine = true)
    }

    override suspend fun addPhoto(itemId: String, jpeg: ByteArray): PhotoRef {
        if (String(jpeg) in failUploadsOf) throw IOException("upload failed")
        uploads += itemId to jpeg
        val photo = PhotoRef("p${uploads.size}", 100, 100)
        all = all.map { if (it.id == itemId) it.copy(photos = it.photos + photo) else it }
        return photo
    }

    override suspend fun deletePhoto(photoId: String) {
        all = all.map { item -> item.copy(photos = item.photos.filterNot { it.id == photoId }) }
    }

    val custodyChanges = mutableListOf<Pair<String, Custody>>()

    override suspend fun setCustody(id: String, custody: Custody): Item {
        maybeFail()
        custodyChanges += id to custody
        all = all.map { if (it.id == id) it.copy(custody = custody) else it }
        return item(id)
    }

    override suspend fun delete(id: String) {
        maybeFail()
        deleted += id
        all = all.filterNot { it.id == id }
    }
}

/** "Compresses" a photo by returning its address as bytes, so tests can see which photo was sent. */
class FakePhotoCompressor : PhotoCompressor {
    override suspend fun compress(uri: String): ByteArray = uri.toByteArray()
}

fun uploader(repo: FakeItemRepository) = PhotoUploader(FakePhotoCompressor(), repo)

/** Answers /api/me with the given role; [failing] simulates no connection. */
class FakeProfileRepository(var role: String = "MEMBER", var failing: Boolean = false) : ProfileRepository {
    override suspend fun me(): Me {
        if (failing) throw IOException("offline")
        return Me(email = "test@campus.test", role = role)
    }
}

fun claim(
    id: String,
    itemId: String,
    status: ClaimStatus = ClaimStatus.PENDING,
    mine: Boolean = false,
    answer: String = "A cat sticker on the lid",
) = Claim(
    id = id,
    itemId = itemId,
    itemTitle = "Item $itemId",
    status = status,
    question = "What's on it?",
    answer = answer,
    createdAt = "2026-12-01T11:00:00Z",
    mine = mine,
)

/**
 * An in-memory ClaimRepository. [canDecide] says which items this user decides, the way the
 * server would answer; claims are kept per item, newest first.
 */
class FakeClaimRepository(
    var claims: List<Claim> = emptyList(),
    var canDecide: Set<String> = emptySet(),
) : ClaimRepository {

    var failNext: Exception? = null
    /** Every call, e.g. "claim:found:my answer", "approve:c1". */
    val calls = mutableListOf<String>()
    override val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private fun maybeFail() {
        failNext?.let { failNext = null; throw it }
    }

    private fun set(id: String, status: ClaimStatus): Claim {
        claims = claims.map { if (it.id == id) it.copy(status = status) else it }
        changes.tryEmit(Unit)
        return claims.first { it.id == id }
    }

    override suspend fun claim(itemId: String, answer: String): Claim {
        calls += "claim:$itemId:$answer"
        maybeFail()
        val new = claim("c${claims.size + 1}", itemId, mine = true, answer = answer)
        claims = listOf(new) + claims
        changes.tryEmit(Unit)
        return new
    }

    override suspend fun claimsOn(itemId: String): ItemClaims {
        maybeFail()
        val decides = itemId in canDecide
        return ItemClaims(decides, claims.filter { it.itemId == itemId && (decides || it.mine) })
    }

    override suspend fun mine(): List<Claim> {
        calls += "mine"
        maybeFail()
        return claims.filter { it.mine }
    }

    override suspend fun approve(claimId: String): Claim {
        calls += "approve:$claimId"
        maybeFail()
        return set(claimId, ClaimStatus.APPROVED)
    }

    override suspend fun reject(claimId: String, note: String?): Claim {
        calls += "reject:$claimId:${note.orEmpty()}"
        maybeFail()
        return set(claimId, ClaimStatus.REJECTED)
    }

    override suspend fun withdraw(claimId: String): Claim {
        calls += "withdraw:$claimId"
        maybeFail()
        return set(claimId, ClaimStatus.WITHDRAWN)
    }
}

fun notification(id: String, read: Boolean = false, itemId: String? = "item-1") = AppNotification(
    id = id,
    type = "CLAIM_RECEIVED",
    title = "New claim",
    body = "Someone says it's theirs.",
    data = itemId?.let { mapOf("itemId" to it) } ?: emptyMap(),
    createdAt = "2026-12-05T10:00:00Z",
    read = read,
)

/** An in-memory NotificationRepository: a list the server would return, and the read marks it gets. */
class FakeNotificationRepository(var all: List<AppNotification> = emptyList()) : NotificationRepository {

    var failNext: Exception? = null
    var failMarkRead = false
    val markedRead = mutableListOf<List<String>>()
    private val _unread = MutableStateFlow(0)
    override val unreadCount: StateFlow<Int> = _unread

    private fun count() = all.distinctBy { it.id }.count { !it.read }

    override suspend fun list(): NotificationList {
        failNext?.let { failNext = null; throw it }
        return NotificationList(count(), all).also { _unread.value = it.unreadCount }
    }

    override suspend fun markRead(ids: List<String>) {
        if (failMarkRead) throw IOException("offline")
        if (ids.isEmpty()) return
        markedRead += ids
        all = all.map { if (it.id in ids) it.copy(read = true) else it }
        _unread.value = count()
    }

    override suspend fun refreshUnread() {
        _unread.value = count()
    }

    override fun clear() {
        _unread.value = 0
    }
}
