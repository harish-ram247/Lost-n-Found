package com.lostnfound.api.item

import com.lostnfound.api.user.AppUser
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * The signed-in user's own reports. A separate endpoint, not a `mine=true` flag on the feed,
 * because the rules differ: the feed shows only open, unexpired items; this shows all of yours.
 */
@RestController
@RequestMapping("/api/me/items")
class MyItemsController(private val service: ItemService) {

    @GetMapping
    fun mine(
        user: AppUser,
        @RequestParam cursor: String?,
        @RequestParam(defaultValue = "20") limit: Int,
    ): ItemPage {
        val (items, next) = service.mine(user, cursor, limit)
        return ItemPage(items.map { it.toResponse(user.id) }, next)
    }
}
