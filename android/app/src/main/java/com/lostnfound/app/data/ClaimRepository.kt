package com.lostnfound.app.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Claims on found items (decision 0018). An interface so view-model tests use a fake. */
interface ClaimRepository {
    suspend fun claim(itemId: String, answer: String): Claim
    /** All claims for whoever decides; otherwise only the user's own. */
    suspend fun claimsOn(itemId: String): ItemClaims
    suspend fun mine(): List<Claim>
    suspend fun approve(claimId: String): Claim
    suspend fun reject(claimId: String, note: String?): Claim
    suspend fun withdraw(claimId: String): Claim

    /** Emits after any claim changes, so "My claims" can reload. */
    val changes: Flow<Unit>
}

@Singleton
class ApiClaimRepository @Inject constructor(private val api: LostnFoundApi) : ClaimRepository {

    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val changes: Flow<Unit> = _changes.asSharedFlow()

    override suspend fun claim(itemId: String, answer: String) = api.claim(itemId, CreateClaimRequest(answer)).changed()
    override suspend fun claimsOn(itemId: String) = api.claimsOn(itemId)
    override suspend fun mine() = api.myClaims().claims
    override suspend fun approve(claimId: String) = api.approveClaim(claimId).changed()
    override suspend fun reject(claimId: String, note: String?) = api.rejectClaim(claimId, RejectClaimRequest(note)).changed()
    override suspend fun withdraw(claimId: String) = api.withdrawClaim(claimId).changed()

    private fun Claim.changed() = also { _changes.tryEmit(Unit) }
}
