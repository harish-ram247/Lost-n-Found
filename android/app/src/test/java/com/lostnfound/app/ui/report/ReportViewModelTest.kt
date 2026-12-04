package com.lostnfound.app.ui.report

import com.lostnfound.app.data.Category
import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.testing.FakeItemRepository
import com.lostnfound.app.testing.MainDispatcherRule
import com.lostnfound.app.testing.uploader
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ReportViewModelTest {

    @get:Rule val main = MainDispatcherRule()

    private val zone = ZoneId.of("Asia/Kolkata")
    /** 3 Dec 2026, 15:30 in India. A fixed clock makes "today" and "now" predictable. */
    private val clock = Clock.fixed(Instant.parse("2026-12-03T10:00:00Z"), zone)
    private val repo = FakeItemRepository()
    private val vm = ReportViewModel(repo, clock, uploader(repo))

    private fun fillValidLostForm() {
        vm.setTitle("Blue water bottle")
        vm.setDescription("Milton, dented lid")
        vm.setCategory(Category.BOTTLE)
        vm.setPlaceNote("Canteen")
    }

    @Test
    fun `posts a valid lost report and records the new id`() = runTest(main.dispatcher) {
        fillValidLostForm()
        vm.submit(); advanceUntilIdle()

        val sent = repo.created.single()
        assertEquals(ItemType.LOST, sent.type)
        assertEquals("Blue water bottle", sent.title)
        assertNull("lost items never carry custody", sent.custody)
        assertEquals("today means now", "2026-12-03T10:00:00Z", sent.eventTime)
        assertEquals("new-1", vm.form.value.createdId)
    }

    @Test
    fun `an earlier day is sent as midday local time`() = runTest(main.dispatcher) {
        fillValidLostForm()
        vm.setDate(LocalDate.of(2026, 11, 30))
        vm.submit(); advanceUntilIdle()

        // 12:00 in India (UTC+5:30) is 06:30 UTC
        assertEquals("2026-11-30T06:30:00Z", repo.created.single().eventTime)
    }

    @Test
    fun `found items need custody`() = runTest(main.dispatcher) {
        fillValidLostForm()
        vm.setType(ItemType.FOUND)
        vm.submit(); advanceUntilIdle()
        assertTrue(repo.created.isEmpty())
        assertNotNull(vm.form.value.error)

        vm.setCustody(Custody.AT_DESK)
        vm.submit(); advanceUntilIdle()
        assertEquals(Custody.AT_DESK, repo.created.single().custody)
    }

    @Test
    fun `switching back to lost clears custody`() {
        vm.setType(ItemType.FOUND)
        vm.setCustody(Custody.WITH_FINDER)
        vm.setType(ItemType.LOST)
        assertNull(vm.form.value.custody)
    }

    @Test
    fun `rejects missing fields and out-of-range dates without calling the server`() = runTest(main.dispatcher) {
        vm.submit(); advanceUntilIdle()
        assertNotNull(vm.form.value.error)

        fillValidLostForm()
        vm.setDate(LocalDate.of(2026, 12, 4))
        assertNotNull(vm.validate(vm.form.value))
        vm.setDate(LocalDate.of(2026, 9, 3)) // 91 days back
        assertNotNull(vm.validate(vm.form.value))
        vm.setDate(LocalDate.of(2026, 9, 4)) // exactly 90 days back
        assertNull(vm.validate(vm.form.value))

        assertTrue(repo.created.isEmpty())
    }

    @Test
    fun `long text is cut to the server's limits`() {
        vm.setTitle("x".repeat(200))
        assertEquals(ReportViewModel.MAX_TITLE, vm.form.value.title.length)
    }

    @Test
    fun `uploads picked photos to the new item, at most three`() = runTest(main.dispatcher) {
        fillValidLostForm()
        vm.addPhotos(listOf("content://a", "content://b"))
        vm.addPhotos(listOf("content://b", "content://c", "content://d")) // duplicate and a fourth
        assertEquals(listOf("content://a", "content://b", "content://c"), vm.form.value.photos)

        vm.submit(); advanceUntilIdle()

        assertEquals(listOf("new-1", "new-1", "new-1"), repo.uploads.map { it.first })
        assertEquals(listOf("content://a", "content://b", "content://c"), repo.uploads.map { String(it.second) })
        assertEquals(0, vm.form.value.failedPhotos)
    }

    @Test
    fun `a failed photo still posts the item and reports the failure`() = runTest(main.dispatcher) {
        fillValidLostForm()
        vm.addPhotos(listOf("content://ok", "content://bad"))
        repo.failUploadsOf += "content://bad"

        vm.submit(); advanceUntilIdle()

        assertEquals("new-1", vm.form.value.createdId)
        assertEquals(1, vm.form.value.failedPhotos)
        assertEquals(1, repo.uploads.size)
    }

    @Test
    fun `a removed photo isn't uploaded`() = runTest(main.dispatcher) {
        fillValidLostForm()
        vm.addPhotos(listOf("content://a", "content://b"))
        vm.removePhoto("content://a")
        vm.submit(); advanceUntilIdle()
        assertEquals(listOf("content://b"), repo.uploads.map { String(it.second) })
    }
}
