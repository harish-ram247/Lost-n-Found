package com.lostnfound.app.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where screens get item data. An interface, so tests can swap in a fake
 * instead of calling the real server.
 */
interface ItemRepository {
    suspend fun feed(type: ItemType?, cursor: String?, limit: Int = PAGE_SIZE): ItemPage
    /** Everything the signed-in user reported, including expired and closed items. */
    suspend fun mine(cursor: String?, limit: Int = PAGE_SIZE): ItemPage
    suspend fun item(id: String): Item
    /** Possible matches for the user's own item, best first. */
    suspend fun matches(id: String): MatchList
    /** On the user's own lost report: found item [matchId] isn't theirs, or (false) take that back. */
    suspend fun setNotMine(id: String, matchId: String, notMine: Boolean)
    suspend fun create(request: CreateItemRequest): Item
    /** Campus places for the report form's picker. */
    suspend fun places(): List<Place>
    suspend fun delete(id: String)
    /** Staff only; the server returns 403 for anyone else. */
    suspend fun setCustody(id: String, custody: Custody): Item
    /** [jpeg] is already shrunk on the phone; the server re-encodes it anyway. */
    suspend fun addPhoto(itemId: String, jpeg: ByteArray): PhotoRef
    suspend fun deletePhoto(photoId: String)

    /** Emits after an item is created or deleted, so lists can reload. */
    val changes: Flow<Unit>

    companion object {
        const val PAGE_SIZE = 20
    }
}

/** @Singleton so every screen shares one `changes` stream. */
@Singleton
class ApiItemRepository @Inject constructor(private val api: LostnFoundApi) : ItemRepository {

    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val changes: Flow<Unit> = _changes.asSharedFlow()

    override suspend fun feed(type: ItemType?, cursor: String?, limit: Int) = api.feed(type, cursor, limit)

    override suspend fun mine(cursor: String?, limit: Int) = api.myItems(cursor, limit)

    override suspend fun item(id: String) = api.item(id)

    override suspend fun matches(id: String) = api.matches(id)

    override suspend fun setNotMine(id: String, matchId: String, notMine: Boolean) {
        val response = if (notMine) api.notMine(id, matchId) else api.undoNotMine(id, matchId)
        if (!response.isSuccessful) throw HttpException(response)
    }

    override suspend fun create(request: CreateItemRequest): Item =
        api.create(request).also { _changes.tryEmit(Unit) }

    override suspend fun places(): List<Place> = api.places()

    override suspend fun delete(id: String) {
        val response = api.delete(id)
        if (!response.isSuccessful) throw HttpException(response)
        _changes.tryEmit(Unit)
    }

    override suspend fun setCustody(id: String, custody: Custody): Item =
        api.setCustody(id, SetCustodyRequest(custody)).also { _changes.tryEmit(Unit) }

    override suspend fun addPhoto(itemId: String, jpeg: ByteArray): PhotoRef {
        val part = MultipartBody.Part.createFormData("photo", "photo.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
        return api.uploadPhoto(itemId, part).also { _changes.tryEmit(Unit) }
    }

    override suspend fun deletePhoto(photoId: String) {
        val response = api.deletePhoto(photoId)
        if (!response.isSuccessful) throw HttpException(response)
        _changes.tryEmit(Unit)
    }
}
