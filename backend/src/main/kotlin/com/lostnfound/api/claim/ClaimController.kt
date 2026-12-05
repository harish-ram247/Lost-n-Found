package com.lostnfound.api.claim

import com.lostnfound.api.item.Custody
import com.lostnfound.api.user.AppUser
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Claims (decision 0018). State changes are POSTs to action URLs (approve, reject, withdraw) rather
 * than a PATCH of `status`: each action has its own rule for who may do it. Repeating an action
 * that already happened returns the claim unchanged, so a retry after a dropped connection is safe.
 */
@RestController
@Tag(name = "Claims", description = "Claiming found items, and deciding claims")
class ClaimController(private val service: ClaimService) {

    @Operation(summary = "Claim a found item by answering its question")
    @PostMapping("/api/items/{itemId}/claims")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(user: AppUser, @PathVariable itemId: UUID, @Valid @RequestBody req: CreateClaimRequest): ClaimResponse =
        service.create(user, itemId, req.answer).toResponse(user)

    @Operation(summary = "Claims on an item: all of them for whoever decides, otherwise only your own")
    @GetMapping("/api/items/{itemId}/claims")
    fun forItem(user: AppUser, @PathVariable itemId: UUID): ItemClaimsResponse {
        val (canDecide, claims) = service.forItem(user, itemId)
        return ItemClaimsResponse(canDecide, claims.map { it.toResponse(user) })
    }

    @Operation(summary = "Your claims, newest first")
    @GetMapping("/api/me/claims")
    fun mine(user: AppUser): MyClaimsResponse = MyClaimsResponse(service.mine(user).map { it.toResponse(user) })

    @Operation(summary = "Approve a claim (finder, or desk staff for items at the desk)")
    @PostMapping("/api/claims/{id}/approve")
    fun approve(user: AppUser, @PathVariable id: UUID): ClaimResponse = service.approve(user, id).toResponse(user)

    @Operation(summary = "Reject a claim (finder, or desk staff for items at the desk)")
    @PostMapping("/api/claims/{id}/reject")
    fun reject(user: AppUser, @PathVariable id: UUID, @Valid @RequestBody(required = false) req: RejectClaimRequest?): ClaimResponse =
        service.reject(user, id, req?.note).toResponse(user)

    @Operation(summary = "Withdraw your own pending claim")
    @PostMapping("/api/claims/{id}/withdraw")
    fun withdraw(user: AppUser, @PathVariable id: UUID): ClaimResponse = service.withdraw(user, id).toResponse(user)
}

/**
 * Contact details are shared only after approval, and only between the two sides of that claim.
 * The service only returns claims the viewer may see: their own, or all of them for a decider.
 */
fun Claim.toResponse(viewer: AppUser): ClaimResponse {
    val isClaimant = claimantId == viewer.id
    val atDesk = itemCustody == Custody.AT_DESK
    val (handover, contact) = when {
        status != ClaimStatus.APPROVED -> null to null
        isClaimant && atDesk -> "Collect it from the security desk. Bring your student ID." to null
        isClaimant -> "Email the finder to arrange a handover somewhere public on campus." to reporterEmail
        atDesk -> "Hand it over when the claimant shows a student ID that matches this email." to claimantEmail
        else -> "Email the owner to arrange a handover somewhere public on campus." to claimantEmail
    }
    return ClaimResponse(
        id = id,
        itemId = itemId,
        itemTitle = itemTitle,
        status = status,
        question = question,
        answer = answer,
        decisionNote = decisionNote,
        createdAt = createdAt,
        decidedAt = decidedAt,
        mine = isClaimant,
        handover = handover,
        contactEmail = contact,
    )
}
