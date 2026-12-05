package com.lostnfound.app.ui.detail

import com.lostnfound.app.data.ClaimStatus
import com.lostnfound.app.data.Custody
import com.lostnfound.app.data.ItemType
import com.lostnfound.app.data.Match
import com.lostnfound.app.data.MatchList
import com.lostnfound.app.data.MatchMethod
import com.lostnfound.app.data.ReportReason
import com.lostnfound.app.testing.FakeClaimRepository
import com.lostnfound.app.testing.FakeItemRepository
import com.lostnfound.app.testing.FakeModerationRepository
import com.lostnfound.app.testing.FakeProfileRepository
import com.lostnfound.app.testing.MainDispatcherRule
import com.lostnfound.app.testing.claim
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
            item("myfound", type = ItemType.FOUND, mine = true),
        ),
    )
    private val claims = FakeClaimRepository()
    private val moderation = FakeModerationRepository()
    private val profile = FakeProfileRepository()
    private val staff = FakeProfileRepository(role = "STAFF")

    private fun TestScope.open(id: String, as_: FakeProfileRepository = profile) =
        DetailViewModel(id, repo, uploader(repo), as_, claims, moderation).also { advanceUntilIdle() }

    // --- Possible matches (decision 0028) --------------------------------------------------

    @Test
    fun `the poster of an open item sees its possible matches, best first`() = runTest(main.dispatcher) {
        repo.matches = mapOf(
            "mine" to MatchList(MatchMethod.HYBRID, listOf(Match(item("found"), 1.2), Match(item("myfound"), 0.9))),
        )
        val st = open("mine").state.value
        assertTrue(st.showMatches)
        assertEquals(listOf("found", "myfound"), st.matches?.map { it.id })
        assertFalse(st.matchesByWordsOnly)
    }

    @Test
    fun `says when the server could only match by words`() = runTest(main.dispatcher) {
        repo.matches = mapOf("mine" to MatchList(MatchMethod.TEXT, listOf(Match(item("found"), 0.3))))
        assertTrue(open("mine").state.value.matchesByWordsOnly)
    }

    @Test
    fun `other people's items and closed items don't ask for matches`() = runTest(main.dispatcher) {
        repo.all = repo.all + item("myreturned", type = ItemType.FOUND, mine = true, status = "RETURNED")
        open("theirs")
        open("found", staff)
        assertFalse(open("myreturned").state.value.showMatches)
        assertTrue(repo.matchCalls.isEmpty())
    }

    @Test
    fun `a failure to load matches still shows the item, and can be retried`() = runTest(main.dispatcher) {
        repo.failMatches = IOException("offline")
        val vm = open("mine")
        assertNotNull(vm.state.value.item)
        assertNotNull(vm.state.value.matchesError)
        assertEquals(null, vm.state.value.matches)

        vm.loadMatches(); advanceUntilIdle()
        assertEquals(null, vm.state.value.matchesError)
        assertEquals(emptyList<Any>(), vm.state.value.matches)
    }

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
        val vm = DetailViewModel("theirs", repo, uploader(repo), profile, claims, moderation)
        advanceUntilIdle()
        assertEquals("theirs", vm.state.value.item?.id)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun `deletes my own item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("mine", repo, uploader(repo), profile, claims, moderation)
        advanceUntilIdle()
        vm.delete(); advanceUntilIdle()
        assertEquals(listOf("mine"), repo.deleted)
        assertTrue(vm.state.value.deleted)
    }

    @Test
    fun `never tries to delete someone else's item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("theirs", repo, uploader(repo), profile, claims, moderation)
        advanceUntilIdle()
        vm.delete(); advanceUntilIdle()
        assertTrue(repo.deleted.isEmpty())
    }

    @Test
    fun `shows an error when loading fails, and retry works`() = runTest(main.dispatcher) {
        repo.failNext = IOException("offline")
        val vm = DetailViewModel("theirs", repo, uploader(repo), profile, claims, moderation)
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)

        vm.load(); advanceUntilIdle()
        assertEquals("theirs", vm.state.value.item?.id)
    }

    @Test
    fun `adds photos to my item up to the limit, then shows them`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("mine", repo, uploader(repo), profile, claims, moderation)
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
        val vm = DetailViewModel("mine", repo, uploader(repo), profile, claims, moderation)
        advanceUntilIdle()
        vm.addPhotos(listOf("content://1")); advanceUntilIdle()
        val photoId = vm.state.value.item!!.photos.single().id

        vm.removePhoto(photoId); advanceUntilIdle()

        assertTrue(vm.state.value.item!!.photos.isEmpty())
    }

    @Test
    fun `can't add photos to someone else's item`() = runTest(main.dispatcher) {
        val vm = DetailViewModel("theirs", repo, uploader(repo), profile, claims, moderation)
        advanceUntilIdle()
        vm.addPhotos(listOf("content://1")); advanceUntilIdle()
        assertTrue(repo.uploads.isEmpty())
    }

    // --- claims (decision 0018) --------------------------------------------------

    @Test
    fun `someone else's open found item can be claimed with an answer`() = runTest(main.dispatcher) {
        val vm = open("found")
        assertTrue(vm.state.value.canClaim)

        assertTrue(vm.submitClaim("  A cat sticker on the lid  ")); advanceUntilIdle()

        assertEquals(listOf("claim:found:A cat sticker on the lid"), claims.calls)
        assertEquals(ClaimStatus.PENDING, vm.state.value.myClaim?.status)
        assertFalse("one live claim at a time", vm.state.value.canClaim)
    }

    @Test
    fun `a too-short answer isn't sent`() = runTest(main.dispatcher) {
        val vm = open("found")
        assertFalse(vm.submitClaim("ok")); advanceUntilIdle()
        assertTrue(claims.calls.isEmpty())
        assertNotNull(vm.state.value.error)
    }

    @Test
    fun `nothing to claim on lost, closed or my own items`() = runTest(main.dispatcher) {
        assertFalse(open("theirs").state.value.canClaim)
        assertFalse(open("returned").state.value.canClaim)
        assertFalse(open("myfound").state.value.canClaim)
    }

    @Test
    fun `a pending claim can be withdrawn, then made again`() = runTest(main.dispatcher) {
        claims.claims = listOf(claim("c1", "found", mine = true))
        val vm = open("found")
        assertFalse(vm.state.value.canClaim)

        vm.withdraw("c1"); advanceUntilIdle()

        assertEquals(ClaimStatus.WITHDRAWN, vm.state.value.myClaim?.status)
        assertTrue(vm.state.value.canClaim)
    }

    @Test
    fun `a rejected claimant can't claim again`() = runTest(main.dispatcher) {
        claims.claims = listOf(claim("c1", "found", ClaimStatus.REJECTED, mine = true))
        assertFalse(open("found").state.value.canClaim)
    }

    @Test
    fun `the decider sees waiting claims and approves one, which reloads the item`() = runTest(main.dispatcher) {
        claims.claims = listOf(claim("c2", "myfound", answer = "Wrong"), claim("c1", "myfound"))
        claims.canDecide = setOf("myfound")
        val vm = open("myfound")
        assertTrue(vm.state.value.canDecide)
        assertEquals(listOf("c2", "c1"), vm.state.value.toDecide.map { it.id })

        repo.all = repo.all.map { if (it.id == "myfound") it.copy(status = "CLAIMED") else it }
        vm.approve("c1"); advanceUntilIdle()

        assertEquals("CLAIMED", vm.state.value.item?.status)
        assertEquals(listOf("c2"), vm.state.value.toDecide.map { it.id })
        assertEquals(listOf("c1"), vm.state.value.decided.map { it.id })
    }

    @Test
    fun `the decider can reject with a note`() = runTest(main.dispatcher) {
        claims.claims = listOf(claim("c1", "myfound"))
        claims.canDecide = setOf("myfound")
        val vm = open("myfound")
        vm.reject("c1", "  The lid is red  "); advanceUntilIdle()
        assertEquals(listOf("reject:c1:The lid is red"), claims.calls)
        assertTrue(vm.state.value.toDecide.isEmpty())
    }

    @Test
    fun `desk staff decide and can't claim, whatever the server says wins`() = runTest(main.dispatcher) {
        claims.claims = listOf(claim("c1", "found"))
        claims.canDecide = setOf("found")
        val vm = open("found", staff)
        assertTrue(vm.state.value.canDecide)
        assertFalse(vm.state.value.canClaim)
        assertEquals(1, vm.state.value.toDecide.size)
    }

    @Test
    fun `a failed decision shows the server's message and the latest claims`() = runTest(main.dispatcher) {
        claims.claims = listOf(claim("c1", "myfound"))
        claims.canDecide = setOf("myfound")
        val vm = open("myfound")
        claims.failNext = IOException("offline")
        vm.approve("c1"); advanceUntilIdle()
        assertNotNull(vm.state.value.error)
        assertFalse(vm.state.value.claimBusy)
        assertEquals(1, vm.state.value.toDecide.size)
    }

    // --- Reports (decision 0022) ---

    @Test
    fun `a member reports someone else's item once`() = runTest(main.dispatcher) {
        val vm = open("theirs")
        assertTrue(vm.state.value.canReport)

        vm.report(ReportReason.SPAM, "  An advert  "); advanceUntilIdle()

        assertEquals(listOf("report:theirs:SPAM:An advert"), moderation.calls)
        assertFalse(vm.state.value.canReport)
        assertNotNull(vm.state.value.notice)
    }

    @Test
    fun `nobody reports their own item, and staff remove instead of reporting`() = runTest(main.dispatcher) {
        assertFalse(open("mine").state.value.canReport)
        assertFalse(open("theirs", staff).state.value.canReport)
    }

    @Test
    fun `a failed report can be sent again`() = runTest(main.dispatcher) {
        val vm = open("theirs")
        moderation.failNext = IOException("offline")
        vm.report(ReportReason.FAKE, null); advanceUntilIdle()

        assertNotNull(vm.state.value.error)
        assertTrue(vm.state.value.canReport)
    }

    @Test
    fun `staff restore a hidden item`() = runTest(main.dispatcher) {
        repo.all = repo.all.map { if (it.id == "theirs") it.copy(hidden = true) else it }
        assertFalse(open("theirs").state.value.canRestore)

        val vm = open("theirs", staff)
        assertTrue(vm.state.value.canRestore)
        vm.restore(); advanceUntilIdle()

        assertEquals(listOf("restore:theirs"), moderation.calls)
        assertFalse(vm.state.value.item!!.hidden)
        assertFalse(vm.state.value.canRestore)
    }
}
