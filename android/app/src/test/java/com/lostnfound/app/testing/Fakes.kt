package com.lostnfound.app.testing

import com.lostnfound.app.data.Category
import com.lostnfound.app.data.CreateItemRequest
import com.lostnfound.app.data.Item
import com.lostnfound.app.data.ItemPage
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.ItemType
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
) = Item(
    id = id,
    type = type,
    title = "Item $id",
    description = "A test item",
    category = Category.OTHER,
    placeNote = "Library",
    eventTime = "2026-12-01T10:00:00Z",
    custody = null,
    status = "OPEN",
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

    override suspend fun delete(id: String) {
        maybeFail()
        deleted += id
        all = all.filterNot { it.id == id }
    }
}
