package com.lostnfound.api.item

import com.lostnfound.api.user.AppUser
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@Tag(name = "Items", description = "Lost and found reports")
@RequestMapping("/api/items")
class ItemController(private val service: ItemService) {

    @Operation(summary = "Report a lost or found item")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun create(user: AppUser, @Valid @RequestBody req: CreateItemRequest): ItemResponse =
        service.responses(listOf(service.create(user, req)), user.id).single()

    /** The feed. Pass `nextCursor` from one page as `cursor` to get the next. */
    @Operation(summary = "The feed: open, unexpired items, newest first")
    @GetMapping
    fun feed(
        user: AppUser,
        @RequestParam type: ItemType?,
        @RequestParam category: Category?,
        @RequestParam cursor: String?,
        @RequestParam(defaultValue = "20") limit: Int,
    ): ItemPage {
        val (items, next) = service.feed(FeedFilter(type, category), cursor, limit)
        return ItemPage(service.responses(items, user.id), next)
    }

    @Operation(summary = "One item")
    @GetMapping("/{id}")
    fun get(user: AppUser, @PathVariable id: UUID): ItemResponse =
        service.responses(listOf(service.get(id)), user.id).single()

    @Operation(summary = "Delete your own item (staff can delete any)")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(user: AppUser, @PathVariable id: UUID) = service.delete(user, id)
}
