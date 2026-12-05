package com.lostnfound.app.ui.feed

import com.lostnfound.app.data.ItemType
import com.lostnfound.app.testing.FakeItemRepository
import com.lostnfound.app.testing.FakeProfileRepository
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
        val vm = FeedViewModel(repo, FakeProfileRepository())
        advanceUntilIdle()

        val s = vm.list.value
        assertEquals(listOf("1", "2"), s.items.map { it.id })
        assertEquals("2", s.nextCursor)
        assertFalse(s.loading)
    }

    @Test
    fun `loadMore appends the next page and stops at the end`() = runTest(main.dispatcher) {
        val vm = FeedViewModel(repo, FakeProfileRepository())
        advanceUntilIdle()
        vm.loadMore(); advanceUntilIdle()
        vm.loadMore(); advanceUntilIdle()

        assertEquals(listOf("1", "2", "3", "4", "5"), vm.list.value.items.map { it.id })
        assertNull(vm.list.value.nextCursor)

        val callsBefore = repo.feedCalls.size
        vm.loadMore(); advanceUntilIdle()
        assertEquals("no request once the end is reached", callsBefore, repo.feedCalls.size)
    }

    @Test
    fun `changing the filter reloads from the first page`() = runTest(main.dispatcher) {
        val vm = FeedViewModel(repo, FakeProfileRepository())
        advanceUntilIdle()
        vm.setFilter(ItemType.FOUND); advanceUntilIdle()

        assertEquals(listOf("2", "4"), vm.list.value.items.map { it.id })
        assertEquals(ItemType.FOUND to null, repo.feedCalls.last())
    }

    @Test
    fun `a failed load shows a message and keeps the old items`() = runTest(main.dispatcher) {
        val vm = FeedViewModel(repo, FakeProfileRepository())
        advanceUntilIdle()
        repo.failNext = IOException("offline")
        vm.refresh(); advanceUntilIdle()

        assertEquals(2, vm.list.value.items.size)
        assertNotNull(vm.list.value.error)
        assertFalse(vm.list.value.loading)
    }

    @Test
    fun `reloads when an item is created or deleted elsewhere`() = runTest(main.dispatcher) {
        val vm = FeedViewModel(repo, FakeProfileRepository())
        advanceUntilIdle()
        repo.all = listOf(item("9")) + repo.all
        repo.changes.emit(Unit); advanceUntilIdle()

        assertEquals("9", vm.list.value.items.first().id)
    }

    @Test
    fun `knows when the user is staff or blocked, and keeps the last answer when offline`() = runTest(main.dispatcher) {
        val profile = FakeProfileRepository(role = "STAFF")
        val vm = FeedViewModel(FakeItemRepository(), profile)
        vm.loadMe(); advanceUntilIdle()
        assertEquals(true, vm.me.value?.isStaff)

        profile.role = "MEMBER"
        profile.blockedUntil = "2026-12-12T10:00:00Z"
        vm.loadMe(); advanceUntilIdle()
        assertEquals(true, vm.me.value?.isBlocked)

        profile.failing = true
        vm.loadMe(); advanceUntilIdle()
        assertEquals(true, vm.me.value?.isBlocked)
    }
}
