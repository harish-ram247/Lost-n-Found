package com.lostnfound.api.moderation

import com.lostnfound.api.item.ItemResponse
import com.lostnfound.api.item.ItemService
import com.lostnfound.api.user.AppUser
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@Tag(name = "Reports", description = "Reporting an item as abuse")
class ReportController(private val service: ModerationService) {

    @Operation(summary = "Report an item as spam, offensive, fake or exposing someone's details")
    @PostMapping("/api/items/{itemId}/reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun report(user: AppUser, @PathVariable itemId: UUID, @Valid @RequestBody req: CreateReportRequest) =
        service.report(user, itemId, req)
}

/**
 * The staff screen (decision 0022). Every method checks the role itself, in the service, the same
 * way as the rest of the API: the path name alone protects nothing.
 */
@RestController
@Tag(name = "Admin", description = "Staff only: reports and user blocks")
@RequestMapping("/api/admin")
class AdminController(private val service: ModerationService, private val items: ItemService) {

    @Operation(summary = "Staff only: items with open reports, hidden ones first")
    @GetMapping("/reports")
    fun queue(user: AppUser): ReportQueueResponse = service.queue(user)

    @Operation(summary = "Staff only: the item is fine; show it again and close its reports")
    @PostMapping("/items/{itemId}/restore")
    fun restore(user: AppUser, @PathVariable itemId: UUID): ItemResponse =
        items.responses(listOf(service.restore(user, itemId)), user.id).single()

    @Operation(summary = "Staff only: users with recent rejected claims, open reports or a block; or one user by email")
    @GetMapping("/users")
    fun users(user: AppUser, @RequestParam email: String?): AdminUserListResponse = service.users(user, email)

    @Operation(summary = "Staff only: block a user from posting, claiming and reporting for some days")
    @PostMapping("/users/{userId}/block")
    fun block(user: AppUser, @PathVariable userId: UUID, @Valid @RequestBody req: BlockRequest): AdminUserResponse =
        service.block(user, userId, req)

    @Operation(summary = "Staff only: end a block, and lift an automatic claim pause")
    @PostMapping("/users/{userId}/unblock")
    fun unblock(user: AppUser, @PathVariable userId: UUID): AdminUserResponse = service.unblock(user, userId)
}
