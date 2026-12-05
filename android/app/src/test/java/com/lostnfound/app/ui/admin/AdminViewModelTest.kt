package com.lostnfound.app.ui.admin

import com.lostnfound.app.testing.FakeItemRepository
import com.lostnfound.app.testing.FakeModerationRepository
import com.lostnfound.app.testing.MainDispatcherRule
import com.lostnfound.app.testing.adminUser
import com.lostnfound.app.testing.item
import com.lostnfound.app.testing.reported
import kotlinx.coroutines.test.TestScope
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

class AdminViewModelTest {

    @get:Rule val main = MainDispatcherRule()

    private val items = FakeItemRepository(all = listOf(item("spam"), item("fine")))
    private val moderation = FakeModerationRepository(
        queue = listOf(reported("spam"), reported("fine", hidden = false)),
        users = listOf(adminUser("guesser"), adminUser("blocked", blockedUntil = "2026-12-10T10:00:00Z")),
        exists = { id -> items.all.any { it.id == id } },
    )

    private fun TestScope.open() = AdminViewModel(moderation, items).also { advanceUntilIdle() }

    @Test
    fun `loads the report queue and the flagged users`() = runTest(main.dispatcher) {
        val vm = open()
        assertEquals(listOf("spam", "fine"), vm.state.value.queue.map { it.item.id })
        assertEquals(listOf("guesser", "blocked"), vm.state.value.users.map { it.id })
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun `restoring or removing takes the item off the queue`() = runTest(main.dispatcher) {
        val vm = open()
        vm.restore("fine"); advanceUntilIdle()
        vm.remove("spam"); advanceUntilIdle()

        assertTrue(vm.state.value.queue.isEmpty())
        assertEquals(listOf("spam"), items.deleted)
        assertTrue("restore:fine" in moderation.calls)
    }

    @Test
    fun `a block needs a reason, and then updates the user in the list`() = runTest(main.dispatcher) {
        val vm = open()
        assertFalse(vm.block("guesser", 7, "  "))
        assertNotNull(vm.state.value.error)
        assertTrue(moderation.calls.none { it.startsWith("block") })

        assertTrue(vm.block("guesser", 7, " Guessing answers ")); advanceUntilIdle()
        assertEquals("block:guesser:7:Guessing answers", moderation.calls.last())
        assertEquals("Guessing answers", vm.state.value.users.first { it.id == "guesser" }.blockedReason)
    }

    @Test
    fun `blocking a poster from the queue adds them to the user list`() = runTest(main.dispatcher) {
        val vm = open()
        vm.block("poster", 30, "Fake posts"); advanceUntilIdle()
        assertEquals("poster", vm.state.value.users.first().id)
    }

    @Test
    fun `unblocking clears the block`() = runTest(main.dispatcher) {
        val vm = open()
        vm.unblock("blocked"); advanceUntilIdle()
        assertNull(vm.state.value.users.first { it.id == "blocked" }.blockedUntil)
    }

    @Test
    fun `searching by email shows that user, and says so when there's nobody`() = runTest(main.dispatcher) {
        val vm = open()
        vm.search("guesser@campus.test"); advanceUntilIdle()
        assertEquals(listOf("guesser"), vm.state.value.users.map { it.id })
        assertEquals(AdminTab.USERS, vm.state.value.tab)

        vm.search("nobody@campus.test"); advanceUntilIdle()
        assertTrue(vm.state.value.users.isEmpty())
        assertNotNull(vm.state.value.notice)
    }

    @Test
    fun `a failed action shows the error and frees the button`() = runTest(main.dispatcher) {
        val vm = open()
        moderation.failNext = IOException("offline")
        vm.restore("fine"); advanceUntilIdle()

        assertNotNull(vm.state.value.error)
        assertTrue(vm.state.value.busy.isEmpty())
        assertEquals(2, vm.state.value.queue.size)
    }

    @Test
    fun `an item deleted elsewhere in the app reloads the queue`() = runTest(main.dispatcher) {
        val vm = open()
        items.delete("spam"); advanceUntilIdle() // e.g. from the item's own page
        assertEquals(listOf("fine"), vm.state.value.queue.map { it.item.id })
    }
}
