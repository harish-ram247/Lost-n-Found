package com.lostnfound.app.ui.notifications

import com.lostnfound.app.testing.FakeNotificationRepository
import com.lostnfound.app.testing.MainDispatcherRule
import com.lostnfound.app.testing.notification
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

class NotificationsViewModelTest {

    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeNotificationRepository(
        all = listOf(notification("n3"), notification("n2", read = true), notification("n1")),
    )

    @Test
    fun `opening the list shows everything and marks the unread ones read`() = runTest(main.dispatcher) {
        val vm = NotificationsViewModel(repo); advanceUntilIdle()

        assertEquals(listOf("n3", "n2", "n1"), vm.state.value.notifications.map { it.id })
        assertEquals(listOf(listOf("n3", "n1")), repo.markedRead)
        assertEquals(0, repo.unreadCount.value)
        // Still shown as new on this visit, so the user can see which ones they hadn't read
        assertFalse(vm.state.value.notifications.first().read)
    }

    @Test
    fun `the same notification is never shown twice`() = runTest(main.dispatcher) {
        repo.all = listOf(notification("n1"), notification("n1"), notification("n2"))
        val vm = NotificationsViewModel(repo); advanceUntilIdle()
        assertEquals(listOf("n1", "n2"), vm.state.value.notifications.map { it.id })
        assertEquals(listOf(listOf("n1", "n2")), repo.markedRead)
    }

    @Test
    fun `nothing unread means nothing to mark`() = runTest(main.dispatcher) {
        repo.all = listOf(notification("n1", read = true))
        NotificationsViewModel(repo); advanceUntilIdle()
        assertTrue(repo.markedRead.isEmpty())
    }

    @Test
    fun `failing to mark read still shows the list, without an error`() = runTest(main.dispatcher) {
        repo.failMarkRead = true
        val vm = NotificationsViewModel(repo); advanceUntilIdle()
        assertEquals(3, vm.state.value.notifications.size)
        assertNull(vm.state.value.error)
        assertEquals(2, repo.unreadCount.value)
    }

    @Test
    fun `shows an error when offline, and retry works`() = runTest(main.dispatcher) {
        repo.failNext = IOException("offline")
        val vm = NotificationsViewModel(repo); advanceUntilIdle()
        assertNotNull(vm.state.value.error)

        vm.refresh(); advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertEquals(3, vm.state.value.notifications.size)
    }

    @Test
    fun `the badge follows the server and empties at sign-out`() = runTest(main.dispatcher) {
        val badge = UnreadViewModel(repo)
        badge.refresh(); advanceUntilIdle()
        assertEquals(2, badge.unread.value)
        badge.clear()
        assertEquals(0, badge.unread.value)
    }
}
