package com.lostnfound.app.ui.feed

import com.lostnfound.app.data.ItemType
import com.lostnfound.app.testing.FakeItemRepository
import com.lostnfound.app.testing.MainDispatcherRule
import com.lostnfound.app.testing.item
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.io.IOException

class FeedViewModelTest {

    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeItemRepository(
        all = listOf(item("1"), item("2", ItemType.FOUND), item("3"), item("4", ItemType.FOUND), item("5")),
        pageSize = 2,
    )

    @Test
    fun `loads the first page on start`() = runTest(main.dispatcher) {
        val vm = FeedViewModel(repo)
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(listOf("1", "2"), s.items.map { it.id })
        assertEquals("2", s.nextCursor)
        assertFalse(s.loading)
    }

    @Test
    fun `loadMore appends the next page and stops at the end`() = runTest(main.dispatcher) {
        val vm = FeedViewModel(repo)
        advanceUntilIdle()
        vm.loadMore(); advanceUntilIdle()
        vm.loadMore(); advanceUntilIdle()

        assertEquals(listOf("1", "2", "3", "4", "5"), vm.state.value.items.map { it.id })
        assertNull(vm.state.value.nextCursor)

        val callsBefore = repo.feedCalls.size
        vm.loadMore(); advanceUntilIdle()
        assertEquals("no request once the end is reached", callsBefore, repo.feedCalls.size)
    }

    @Test
    fun `changing the filter reloads from the first page`() = runTest(main.dispatcher) {
        val vm = FeedViewModel(repo)
        advanceUntilIdle()
        vm.setFilter(ItemType.FOUND); advanceUntilIdle()

        assertEquals(listOf("2", "4"), vm.state.value.items.map { it.id })
        assertEquals(ItemType.FOUND to null, repo.feedCalls.last())
    }

    @Test
    fun `a failed load shows a message and keeps the old items`() = runTest(main.dispatcher) {
        val vm = FeedViewModel(repo)
        advanceUntilIdle()
        repo.failNext = IOException("offline")
        vm.refresh(); advanceUntilIdle()

        assertEquals(2, vm.state.value.items.size)
        assertNotNull(vm.state.value.error)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun `reloads when an item is created or deleted elsewhere`() = runTest(main.dispatcher) {
        val vm = FeedViewModel(repo)
        advanceUntilIdle()
        repo.all = listOf(item("9")) + repo.all
        repo.changes.emit(Unit); advanceUntilIdle()

        assertEquals("9", vm.state.value.items.first().id)
    }
}
