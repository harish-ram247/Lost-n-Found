package com.lostnfound.app.ui.detail

import com.lostnfound.app.testing.FakeItemRepository
import com.lostnfound.app.testing.MainDispatcherRule
import com.lostnfound.app.testing.item
import com.lostnfound.app.testing.uploader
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

    private val repo = FakeItemRepository(all = listOf(item("mine", mine = true), item("theirs")))

    @Test
    fun `loads the item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("theirs", repo, uploader(repo))
        advanceUntilIdle()
        assertEquals("theirs", vm.state.value.item?.id)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun `deletes my own item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("mine", repo, uploader(repo))
        advanceUntilIdle()
        vm.delete(); advanceUntilIdle()
        assertEquals(listOf("mine"), repo.deleted)
        assertTrue(vm.state.value.deleted)
    }

    @Test
    fun `never tries to delete someone else's item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("theirs", repo, uploader(repo))
        advanceUntilIdle()
        vm.delete(); advanceUntilIdle()
        assertTrue(repo.deleted.isEmpty())
    }

    @Test
    fun `shows an error when loading fails, and retry works`() = runTest(main.dispatcher) {
        repo.failNext = IOException("offline")
        val vm = DetailViewModel("theirs", repo, uploader(repo))
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)

        vm.load(); advanceUntilIdle()
        assertEquals("theirs", vm.state.value.item?.id)
    }

    @Test
    fun `adds photos to my item up to the limit, then shows them`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("mine", repo, uploader(repo))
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
        val vm = DetailViewModel("mine", repo, uploader(repo))
        advanceUntilIdle()
        vm.addPhotos(listOf("content://1")); advanceUntilIdle()
        val photoId = vm.state.value.item!!.photos.single().id

        vm.removePhoto(photoId); advanceUntilIdle()

        assertTrue(vm.state.value.item!!.photos.isEmpty())
    }

    @Test
    fun `can't add photos to someone else's item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("theirs", repo, uploader(repo))
        advanceUntilIdle()
        vm.addPhotos(listOf("content://1")); advanceUntilIdle()
        assertTrue(repo.uploads.isEmpty())
    }
}
