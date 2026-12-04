package com.lostnfound.app.ui.detail

import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.testing.FakeItemRepository
import com.lostnfound.app.testing.FakeProfileRepository
import com.lostnfound.app.testing.MainDispatcherRule
import com.lostnfound.app.testing.item
import com.lostnfound.app.testing.uploader
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

class DetailViewModelTest {

    @get:Rule val main = MainDispatcherRule()

    private val repo = FakeItemRepository(
        all = listOf(
            item("mine", mine = true),
            item("theirs"),
            item("found", type = ItemType.FOUND),
            item("returned", type = ItemType.FOUND, status = "RETURNED"),
        ),
    )
    private val profile = FakeProfileRepository()
    private val staff = FakeProfileRepository(role = "STAFF")

    private fun TestScope.open(id: String, as_: FakeProfileRepository = profile) =
        DetailViewModel(id, repo, uploader(repo), as_).also { advanceUntilIdle() }

    @Test
    fun `staff mark a found item as handed in at the desk, and can undo it`() = runTest(main.dispatcher) {
        val vm = open("found", staff)
        assertTrue(vm.state.value.canSetCustody)

        vm.setCustody(Custody.AT_DESK); advanceUntilIdle()
        assertEquals(Custody.AT_DESK, vm.state.value.item?.custody)

        vm.setCustody(Custody.WITH_FINDER); advanceUntilIdle()
        assertEquals(listOf("found" to Custody.AT_DESK, "found" to Custody.WITH_FINDER), repo.custodyChanges)
    }

    @Test
    fun `members never change custody`() = runTest(main.dispatcher) {
        val vm = open("found")
        assertFalse(vm.state.value.canSetCustody)
        vm.setCustody(Custody.AT_DESK); advanceUntilIdle()
        assertTrue(repo.custodyChanges.isEmpty())
    }

    @Test
    fun `custody applies only to open found items`() = runTest(main.dispatcher) {
        assertFalse(open("theirs", staff).state.value.canSetCustody) // lost
        assertFalse(open("returned", staff).state.value.canSetCustody)
    }

    @Test
    fun `staff can delete someone else's item`() = runTest(main.dispatcher) {
        val vm = open("theirs", staff)
        assertTrue(vm.state.value.canManage)
        vm.delete(); advanceUntilIdle()
        assertEquals(listOf("theirs"), repo.deleted)
    }

    @Test
    fun `loads the item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("theirs", repo, uploader(repo), profile)
        advanceUntilIdle()
        assertEquals("theirs", vm.state.value.item?.id)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun `deletes my own item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("mine", repo, uploader(repo), profile)
        advanceUntilIdle()
        vm.delete(); advanceUntilIdle()
        assertEquals(listOf("mine"), repo.deleted)
        assertTrue(vm.state.value.deleted)
    }

    @Test
    fun `never tries to delete someone else's item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("theirs", repo, uploader(repo), profile)
        advanceUntilIdle()
        vm.delete(); advanceUntilIdle()
        assertTrue(repo.deleted.isEmpty())
    }

    @Test
    fun `shows an error when loading fails, and retry works`() = runTest(main.dispatcher) {
        repo.failNext = IOException("offline")
        val vm = DetailViewModel("theirs", repo, uploader(repo), profile)
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)

        vm.load(); advanceUntilIdle()
        assertEquals("theirs", vm.state.value.item?.id)
    }

    @Test
    fun `adds photos to my item up to the limit, then shows them`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("mine", repo, uploader(repo), profile)
        advanceUntilIdle()

        vm.addPhotos(listOf("content://1", "content://2", "content://3", "content://4"))
        advanceUntilIdle()

        assertEquals(3, repo.uploads.size)
        assertEquals(3, vm.state.value.item?.photos?.size)
        vm.addPhotos(listOf("content://5")); advanceUntilIdle()
        assertEquals("no room left", 3, repo.uploads.size)
    }

    @Test
    fun `removes a photo from my item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("mine", repo, uploader(repo), profile)
        advanceUntilIdle()
        vm.addPhotos(listOf("content://1")); advanceUntilIdle()
        val photoId = vm.state.value.item!!.photos.single().id

        vm.removePhoto(photoId); advanceUntilIdle()

        assertTrue(vm.state.value.item!!.photos.isEmpty())
    }

    @Test
    fun `can't add photos to someone else's item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("theirs", repo, uploader(repo), profile)
        advanceUntilIdle()
        vm.addPhotos(listOf("content://1")); advanceUntilIdle()
        assertTrue(repo.uploads.isEmpty())
    }
}
