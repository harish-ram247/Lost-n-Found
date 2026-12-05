package com.lostnfound.app.data

import retrofit2.HttpException
import javax.inject.Inject

/** Reporting items, and the staff screen (decision 0022). An interface so view-model tests use a fake. */
interface ModerationRepository {
    suspend fun report(itemId: String, reason: ReportReason, note: String?)

    // Staff only: the server refuses everyone else.
    suspend fun queue(): List<ReportedItem>
    suspend fun restore(itemId: String): Item
    /** Users worth a look; with [email], just that user. */
    suspend fun users(email: String?): List<AdminUser>
    suspend fun block(userId: String, days: Int, reason: String): AdminUser
    suspend fun unblock(userId: String): AdminUser
}

class ApiModerationRepository @Inject constructor(private val api: LostnFoundApi) : ModerationRepository {

    override suspend fun report(itemId: String, reason: ReportReason, note: String?) {
        val response = api.reportItem(itemId, CreateReportRequest(reason, note))
        // 409 means "you've already reported this": for the user, that's the same as success.
        if (!response.isSuccessful && response.code() != 409) throw HttpException(response)
    }

    override suspend fun queue() = api.reportQueue().items
    override suspend fun restore(itemId: String) = api.restoreItem(itemId)
    override suspend fun users(email: String?) = api.adminUsers(email?.trim()?.ifEmpty { null }).users
    override suspend fun block(userId: String, days: Int, reason: String) = api.blockUser(userId, BlockRequest(days, reason))
    override suspend fun unblock(userId: String) = api.unblockUser(userId)
}
