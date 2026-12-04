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
    val photos: List<PhotoRef> = emptyList(),
)

@Serializable
data class ItemPage(val items: List<Item>, val nextCursor: String? = null)

@Serializable
data class CreateItemRequest(
    val type: ItemType,
    val title: String,
    val description: String,
    val category: Category,
    val placeNote: String,
    val eventTime: String,
    val custody: Custody? = null,
)

@Serializable
data class Me(val email: String, val displayName: String? = null, val role: String) {
    /** Security desk staff (admins count too). Only changes what the app shows: the server checks every request. */
    val isStaff: Boolean get() = role == "STAFF" || role == "ADMIN"
}

/** Staff only: record where a found item is held. */
@Serializable
data class SetCustodyRequest(val custody: Custody)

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

    @POST("api/items")
    suspend fun create(@Body request: CreateItemRequest): Item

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
}
