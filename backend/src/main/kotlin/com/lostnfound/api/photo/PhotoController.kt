package com.lostnfound.api.photo

import com.lostnfound.api.user.AppUser
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.time.Duration
import java.util.UUID

data class PhotoResponse(val id: UUID, val width: Int, val height: Int)

fun Photo.toResponse() = PhotoResponse(id, width, height)

@RestController
@Tag(name = "Photos", description = "Item photos (decisions 0012, 0013)")
class PhotoController(private val service: PhotoService) {

    /** Upload one photo as multipart form data, in a part named "photo". */
    @Operation(summary = "Add a photo to your item (JPEG or PNG, up to 10 MB; at most 3 per item)")
    @PostMapping("/api/items/{itemId}/photos", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    fun upload(user: AppUser, @PathVariable itemId: UUID, @RequestPart("photo") photo: MultipartFile): PhotoResponse =
        service.add(user, itemId, photo.bytes).toResponse()

    /**
     * Any signed-in campus user may view photos. A photo never changes (a new upload gets
     * a new id), so the phone may cache it for a week. "private" stops shared caches keeping it.
     */
    @Operation(summary = "Get a photo as JPEG: size=large (1600 px) or thumb (320 px)")
    @GetMapping("/api/photos/{id}")
    fun get(user: AppUser, @PathVariable id: UUID, @RequestParam(defaultValue = "large") size: String): ResponseEntity<ByteArray> =
        ResponseEntity.ok()
            .contentType(MediaType.IMAGE_JPEG)
            .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate())
            .body(service.load(id, PhotoService.parseSize(size)))

    @Operation(summary = "Delete a photo from your item")
    @DeleteMapping("/api/photos/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(user: AppUser, @PathVariable id: UUID) = service.delete(user, id)
}
