package com.lostnfound.app.ui.claims

import com.lostnfound.app.data.ClaimStatus
import com.lostnfound.app.testing.FakeClaimRepository
import com.lostnfound.app.testing.MainDispatcherRule
import com.lostnfound.app.testing.claim
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.io.IOException

class MyClaimsViewModelTest {

    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeClaimRepository(
        claims = listOf(
            claim("c2", "bottle", ClaimStatus.APPROVED, mine = true),
            claim("c1", "wallet", mine = true),
            claim("other", "bottle"),
        ),
    )

    @Test
    fun `lists only my claims`() = runTest(main.dispatcher) {
        val vm = MyClaimsViewModel(repo); advanceUntilIdle()
        assertEquals(listOf("c2", "c1"), vm.state.value.claims.map { it.id })
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun `reloads when a claim changes elsewhere in the app`() = runTest(main.dispatcher) {
        val vm = MyClaimsViewModel(repo); advanceUntilIdle()
        repo.withdraw("c1"); advanceUntilIdle()
        assertEquals(ClaimStatus.WITHDRAWN, vm.state.value.claims.first { it.id == "c1" }.status)
    }

    @Test
    fun `shows an error when offline, and retry works`() = runTest(main.dispatcher) {
        repo.failNext = IOException("offline")
        val vm = MyClaimsViewModel(repo); advanceUntilIdle()
        assertNotNull(vm.state.value.error)

        vm.refresh(); advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertEquals(2, vm.state.value.claims.size)
    }
}
