package com.lostnfound.app.data

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.FirebaseTooManyRequestsException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.io.IOException

/** A message to show the user for any error from Firebase or our API. */
fun Throwable.userMessage(): String = when (this) {
    is HttpException -> problemDetail() ?: "Server error (${code()}). Try again."
    is FirebaseNetworkException, is IOException -> "Can't reach the server. Check your connection."
    is FirebaseAuthWeakPasswordException -> "That password is too weak. Use at least 8 characters."
    is FirebaseAuthUserCollisionException -> "An account with this email already exists. Sign in instead."
    is FirebaseAuthInvalidUserException, is FirebaseAuthInvalidCredentialsException ->
        "Email or password is incorrect."
    is FirebaseTooManyRequestsException -> "Too many attempts. Wait a few minutes and try again."
    else -> message ?: "Something went wrong."
}

/** The backend returns errors as RFC 9457 problem details; "detail" is written for users. */
private fun HttpException.problemDetail(): String? = runCatching {
    val body = response()?.errorBody()?.string() ?: return null
    Json.parseToJsonElement(body).jsonObject["detail"]?.jsonPrimitive?.content
}.getOrNull()
