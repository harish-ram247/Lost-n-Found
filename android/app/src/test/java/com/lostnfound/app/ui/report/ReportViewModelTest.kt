package com.lostnfound.app.ui.report

import com.lostnfound.app.data.Category
import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.data.Place
import com.lostnfound.app.testing.FakeItemRepository
import com.lostnfound.app.testing.FakeProfileRepository
import com.lostnfound.app.testing.MainDispatcherRule
import com.lostnfound.app.testing.uploader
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
    private val profile = FakeProfileRepository()
    // Lazy: the view model starts work when created, which must happen after MainDispatcherRule has run.
    private val vm by lazy { ReportViewModel(repo, clock, uploader(repo), profile) }

    /** A form for a staff member; the role is loaded when the form opens. */
    private fun TestScope.staffForm(): ReportViewModel {
        val staffVm = ReportViewModel(repo, clock, uploader(repo), FakeProfileRepository(role = "STAFF"))
        advanceUntilIdle()
        return staffVm
    }

    private fun fillValidLostForm() {
        vm.setTitle("Blue water bottle")
        vm.setDescription("Milton, dented lid")
        vm.setCategory(Category.BOTTLE)
        vm.setPlaceNote("Canteen")
    }

    @Test
    fun `sends the picked place, with the note as optional detail`() = runTest(main.dispatcher) {
        repo.placeList = listOf(Place("p-lib", "Main library"), Place("p-lab", "CSE lab"))
        vm // created on first use; its loading runs on the next advance
        advanceUntilIdle()
        assertEquals("places load when the form opens", 2, vm.form.value.places.size)

        vm.setTitle("Blue water bottle")
        vm.setDescription("Milton, dented lid")
        vm.setCategory(Category.BOTTLE)
        vm.setPlace("p-lab")
        vm.submit(); advanceUntilIdle()

        val sent = repo.created.single()
        assertEquals("p-lab", sent.placeId)
        assertNull("a blank note isn't sent", sent.placeNote)
    }

    @Test
    fun `needs a picked place or a note, and not-in-the-list clears the place`() = runTest(main.dispatcher) {
        repo.placeList = listOf(Place("p-lib", "Main library"))
        vm.setTitle("Blue water bottle")
        vm.setDescription("Milton, dented lid")
        vm.setCategory(Category.BOTTLE)
        vm.setPlace("p-lib")
        vm.setPlace(null)
        vm.submit(); advanceUntilIdle()
        assertTrue(repo.created.isEmpty())
        assertEquals("Pick where it was lost, or describe the place.", vm.form.value.error)

        vm.setPlaceNote("Bench outside B block")
        vm.submit(); advanceUntilIdle()
        assertNull(repo.created.single().placeId)
        assertEquals("Bench outside B block", repo.created.single().placeNote)
    }

    @Test
    fun `if places can't load, the form still works with the note alone`() = runTest(main.dispatcher) {
        repo.failPlaces = true
        fillValidLostForm()
        vm.submit(); advanceUntilIdle()
        assertTrue(vm.form.value.places.isEmpty())
        assertNull(vm.form.value.error)
        assertEquals("Canteen", repo.created.single().placeNote)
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
    fun `a found item carries the finder's question, a lost item never does`() = runTest(main.dispatcher) {
        fillValidLostForm()
        vm.setClaimQuestion("What colour is the lid?")
        vm.submit(); advanceUntilIdle()
        assertNull("lost items have no question", repo.created.last().claimQuestion)

        vm.setType(ItemType.FOUND)
        vm.setClaimQuestion("  What colour is the lid?  ")
        vm.submit(); advanceUntilIdle()
        assertEquals("What colour is the lid?", repo.created.last().claimQuestion)
    }

    @Test
    fun `a blank question means the server's default, a very short one is refused`() = runTest(main.dispatcher) {
        fillValidLostForm()
        vm.setType(ItemType.FOUND)
        vm.setClaimQuestion("Hi?")
        vm.submit(); advanceUntilIdle()
        assertTrue(repo.created.isEmpty())

        vm.setClaimQuestion("   ")
        vm.submit(); advanceUntilIdle()
        assertNull(repo.created.single().claimQuestion)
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
    fun `a member's found item is always sent as with the finder`() = runTest(main.dispatcher) {
        advanceUntilIdle()
        assertFalse(vm.form.value.staff)
        fillValidLostForm()
        vm.setType(ItemType.FOUND)
        vm.setCustody(Custody.AT_DESK) // ignored: only staff choose
        vm.submit(); advanceUntilIdle()
        assertEquals(Custody.WITH_FINDER, repo.created.single().custody)
    }

    @Test
    fun `staff post found items as at the desk by default, and can choose`() = runTest(main.dispatcher) {
        val staffVm = staffForm()
        assertTrue(staffVm.form.value.staff)
        staffVm.setTitle("Black umbrella")
        staffVm.setDescription("Wooden handle")
        staffVm.setCategory(Category.OTHER)
        staffVm.setPlaceNote("Canteen")
        staffVm.setType(ItemType.FOUND)
        assertEquals(Custody.AT_DESK, staffVm.form.value.custody)

        staffVm.setCustody(Custody.WITH_FINDER)
        staffVm.submit(); advanceUntilIdle()
        assertEquals(Custody.WITH_FINDER, repo.created.single().custody)
    }

    @Test
    fun `if the role can't be loaded the form stays the member form`() = runTest(main.dispatcher) {
        val offlineVm = ReportViewModel(repo, clock, uploader(repo), FakeProfileRepository(failing = true))
        advanceUntilIdle()
        assertFalse(offlineVm.form.value.staff)
    }

    @Test
    fun `switching back to lost clears custody`() {
        vm.setType(ItemType.FOUND)
        assertEquals(Custody.WITH_FINDER, vm.form.value.custody)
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
