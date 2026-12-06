package com.lostnfound.app.data

import com.lostnfound.app.BuildConfig
import kotlinx.serialization.Serializable
import okhttp3.MultipartBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

// Shapes of the JSON the backend sends and receives (backend/.../item/ItemModel.kt).

enum class ItemType(val label: String) { LOST("Lost"), FOUND("Found") }

enum class Category(val label: String) {
    ELECTRONICS("Electronics"),
    ID_CARD("ID card"),
    WALLET("Wallet"),
    KEYS("Keys"),
    BAG("Bag"),
    CLOTHING("Clothing"),
    BOTTLE("Bottle"),
    BOOKS("Books"),
    JEWELLERY("Jewellery"),
    OTHER("Other"),
}

enum class Custody(val label: String) {
    WITH_FINDER("With the finder"),
    AT_DESK("At the security desk"),
}

@Serializable
data class PlaceRef(val id: String, val name: String)

/** A campus place for the report form's picker (GET /api/places). */
@Serializable
data class Place(val id: String, val name: String, val building: String? = null)

/** The server allows three photos per item (decision 0013). */
const val MAX_PHOTOS = 3

@Serializable
data class PhotoRef(val id: String, val width: Int, val height: Int) {
    /** Photos need the sign-in token; Coil fetches them through our OkHttp client, which adds it. */
    fun url(thumb: Boolean = false) = "${BuildConfig.API_BASE_URL}api/photos/$id?size=${if (thumb) "thumb" else "large"}"
}

@Serializable
data class Item(
    val id: String,
    val type: ItemType,
    val title: String,
    val description: String,
    val category: Category,
    val attributes: Map<String, String> = emptyMap(),
    val place: PlaceRef? = null,
    val placeNote: String? = null,
    /** ISO 8601 UTC, e.g. 2026-12-03T10:15:00Z */
    val eventTime: String,
    val custody: Custody? = null,
    val status: String,
    val createdAt: String,
    val expiresAt: String,
    /** When the server deletes the item and its photos, 7 days after it expires. */
    val deletesAt: String? = null,
    val mine: Boolean,
    /** FOUND items: what a claimant must answer. */
    val claimQuestion: String? = null,
    val photos: List<PhotoRef> = emptyList(),
    /** Hidden after several reports until staff review it (decision 0022). Only its poster and staff see it. */
    val hidden: Boolean = false,
)

@Serializable
data class ItemPage(val items: List<Item>, val nextCursor: String? = null)

/**
 * How the server ranked the suggestions (decisions 0027, 0028): HYBRID uses the meaning of the
 * text plus place and time; TEXT is the word-matching fallback, while the item has no embedding yet.
 */
enum class MatchMethod { HYBRID, TEXT }

@Serializable
data class Match(val item: Item, val score: Double)

@Serializable
data class MatchList(val method: MatchMethod, val matches: List<Match>)

@Serializable
data class CreateItemRequest(
    val type: ItemType,
    val title: String,
    val description: String,
    val category: Category,
    /** A campus place from the list; the place note adds detail or stands in when none fits. */
    val placeId: String? = null,
    val placeNote: String? = null,
    val eventTime: String,
    val custody: Custody? = null,
    val claimQuestion: String? = null,
)

@Serializable
data class Me(
    val email: String,
    val displayName: String? = null,
    val role: String,
    /** Set while the account is blocked (decision 0022): it can browse but not post, claim or report. */
    val blockedUntil: String? = null,
    val blockedReason: String? = null,
) {
    /** Security desk staff (admins count too). Only changes what the app shows: the server checks every request. */
    val isStaff: Boolean get() = role == "STAFF" || role == "ADMIN"
    val isBlocked: Boolean get() = blockedUntil != null
}

/** Staff only: record where a found item is held. */
@Serializable
data class SetCustodyRequest(val custody: Custody)

// --- Claims (backend/.../claim/ClaimModel.kt, decision 0018) ---

enum class ClaimStatus(val label: String) {
    PENDING("Waiting for a decision"),
    APPROVED("Approved"),
    REJECTED("Not accepted"),
    WITHDRAWN("Withdrawn"),
}

@Serializable
data class Claim(
    val id: String,
    val itemId: String,
    val itemTitle: String,
    val status: ClaimStatus,
    val question: String,
    val answer: String,
    val decisionNote: String? = null,
    val createdAt: String,
    val decidedAt: String? = null,
    /** True when the signed-in user made this claim. */
    val mine: Boolean,
    /** After approval: what to do next. */
    val handover: String? = null,
    /** After approval: the other side's email. */
    val contactEmail: String? = null,
)

@Serializable
data class ItemClaims(
    /** The server decides who decides (the finder, or desk staff for items at the desk). */
    val canDecide: Boolean,
    val claims: List<Claim>,
)

@Serializable
data class MyClaims(val claims: List<Claim>)

@Serializable
data class CreateClaimRequest(val answer: String)

@Serializable
data class RejectClaimRequest(val note: String? = null)

// --- Notifications (backend/.../notify/NotificationInbox.kt, decision 0020) ---

@Serializable
data class AppNotification(
    /** The same ID travels in the push; the list never shows one twice. */
    val id: String,
    val type: String,
    val title: String,
    val body: String,
    /** e.g. itemId, claimId */
    val data: Map<String, String> = emptyMap(),
    val createdAt: String,
    val read: Boolean,
)

@Serializable
data class NotificationList(val unreadCount: Int, val notifications: List<AppNotification>)

@Serializable
data class MarkReadRequest(val ids: List<String>)

// --- Reports and the staff screen (backend/.../moderation/ModerationModel.kt, decision 0022) ---

enum class ReportReason(val label: String) {
    SPAM("Spam or advertising"),
    OFFENSIVE("Offensive"),
    FAKE("Not a real lost or found item"),
    PERSONAL_INFO("Shows someone's personal details"),
    OTHER("Something else"),
}

@Serializable
data class CreateReportRequest(val reason: ReportReason, val note: String? = null)

@Serializable
data class ReportSummary(val reason: ReportReason, val note: String? = null, val createdAt: String)

@Serializable
data class UserRef(val id: String, val email: String)

@Serializable
data class ReportedItem(val item: Item, val postedBy: UserRef, val reports: List<ReportSummary>)

@Serializable
data class ReportQueue(val items: List<ReportedItem>)

@Serializable
data class AdminUser(
    val id: String,
    val email: String,
    val displayName: String? = null,
    val role: String,
    val blockedUntil: String? = null,
    val blockedReason: String? = null,
    val recentRejectedClaims: Int,
    val openReportsAgainst: Int,
) {
    val isStaff: Boolean get() = role == "STAFF" || role == "ADMIN"
}

@Serializable
data class AdminUserList(val users: List<AdminUser>)

@Serializable
data class BlockRequest(val days: Int, val reason: String)

/** The backend's endpoints. Retrofit generates the HTTP code from these declarations. */
interface LostnFoundApi {

    @GET("api/me")
    suspend fun me(): Me

    @GET("api/items")
    suspend fun feed(
        @Query("type") type: ItemType?,
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int,
    ): ItemPage

    @GET("api/me/items")
    suspend fun myItems(@Query("cursor") cursor: String?, @Query("limit") limit: Int): ItemPage

    @GET("api/items/{id}")
    suspend fun item(@Path("id") id: String): Item

    @GET("api/places")
    suspend fun places(): List<Place>

    @POST("api/items")
    suspend fun create(@Body request: CreateItemRequest): Item

    /** Only the item's poster (or staff) may ask; best first. */
    @GET("api/items/{id}/matches")
    suspend fun matches(@Path("id") id: String): MatchList

    /** The owner of lost report [id] says found item [matchId] isn't theirs (decision 0031). 204. */
    @PUT("api/items/{id}/matches/{matchId}/not-mine")
    suspend fun notMine(@Path("id") id: String, @Path("matchId") matchId: String): Response<Unit>

    @DELETE("api/items/{id}/matches/{matchId}/not-mine")
    suspend fun undoNotMine(@Path("id") id: String, @Path("matchId") matchId: String): Response<Unit>

    @PUT("api/items/{id}/custody")
    suspend fun setCustody(@Path("id") id: String, @Body request: SetCustodyRequest): Item

    @DELETE("api/items/{id}")
    suspend fun delete(@Path("id") id: String): Response<Unit>

    /** Sends one JPEG as multipart form data, the way a browser uploads a file. */
    @Multipart
    @POST("api/items/{id}/photos")
    suspend fun uploadPhoto(@Path("id") itemId: String, @Part photo: MultipartBody.Part): PhotoRef

    @DELETE("api/photos/{id}")
    suspend fun deletePhoto(@Path("id") photoId: String): Response<Unit>

    @POST("api/items/{id}/claims")
    suspend fun claim(@Path("id") itemId: String, @Body request: CreateClaimRequest): Claim

    @GET("api/items/{id}/claims")
    suspend fun claimsOn(@Path("id") itemId: String): ItemClaims

    @GET("api/me/claims")
    suspend fun myClaims(): MyClaims

    @POST("api/claims/{id}/approve")
    suspend fun approveClaim(@Path("id") claimId: String): Claim

    @POST("api/claims/{id}/reject")
    suspend fun rejectClaim(@Path("id") claimId: String, @Body request: RejectClaimRequest): Claim

    @POST("api/claims/{id}/withdraw")
    suspend fun withdrawClaim(@Path("id") claimId: String): Claim

    @GET("api/me/notifications")
    suspend fun notifications(@Query("limit") limit: Int): NotificationList

    @POST("api/me/notifications/read")
    suspend fun markNotificationsRead(@Body request: MarkReadRequest): Response<Unit>

    @POST("api/items/{id}/reports")
    suspend fun reportItem(@Path("id") itemId: String, @Body request: CreateReportRequest): Response<Unit>

    @GET("api/admin/reports")
    suspend fun reportQueue(): ReportQueue

    @POST("api/admin/items/{id}/restore")
    suspend fun restoreItem(@Path("id") itemId: String): Item

    @GET("api/admin/users")
    suspend fun adminUsers(@Query("email") email: String?): AdminUserList

    @POST("api/admin/users/{id}/block")
    suspend fun blockUser(@Path("id") userId: String, @Body request: BlockRequest): AdminUser

    @POST("api/admin/users/{id}/unblock")
    suspend fun unblockUser(@Path("id") userId: String): AdminUser
}
