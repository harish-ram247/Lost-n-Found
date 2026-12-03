package com.lostnfound.app.ui.mine

import com.lostnfound.app.testing.FakeItemRepository
import com.lostnfound.app.testing.MainDispatcherRule
import com.lostnfound.app.testing.item
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MyItemsViewModelTest {

    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeItemRepository(
        all = listOf(item("a", mine = true), item("b"), item("c", mine = true), item("d", mine = true)),
        pageSize = 2,
    )

    @Test
    fun `shows only my items, page by page`() = runTest(main.dispatcher) {
        val vm = MyItemsViewModel(repo)
        advanceUntilIdle()
        assertEquals(listOf("a", "c"), vm.list.value.items.map { it.id })

        vm.loadMore(); advanceUntilIdle()
        assertEquals(listOf("a", "c", "d"), vm.list.value.items.map { it.id })
    }

    @Test
    fun `an item deleted from the detail screen disappears from my items`() = runTest(main.dispatcher) {
        val vm = MyItemsViewModel(repo)
        advanceUntilIdle()

        repo.delete("a")
        repo.changes.emit(Unit); advanceUntilIdle()

        assertTrue(vm.list.value.items.none { it.id == "a" })
    }
}
