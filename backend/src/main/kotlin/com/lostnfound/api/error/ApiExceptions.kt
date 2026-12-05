package com.lostnfound.api.error

import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/** An error the API reports to the client on purpose, with a message safe to show. */
open class ApiException(val status: HttpStatus, message: String) : RuntimeException(message)

class BadRequestException(message: String) : ApiException(HttpStatus.BAD_REQUEST, message)
class ForbiddenException(message: String) : ApiException(HttpStatus.FORBIDDEN, message)
class NotFoundException(message: String) : ApiException(HttpStatus.NOT_FOUND, message)
class ConflictException(message: String) : ApiException(HttpStatus.CONFLICT, message)
/** A limit was reached (claims per day, a temporary block). The client should wait, not retry at once. */
class TooManyRequestsException(message: String) : ApiException(HttpStatus.TOO_MANY_REQUESTS, message)

/** Turns ApiExceptions into RFC 9457 problem-details JSON. */
@RestControllerAdvice
class ApiExceptionHandler {

    @ExceptionHandler(ApiException::class)
    fun handle(e: ApiException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(e.status, e.message ?: e.status.reasonPhrase)
}
