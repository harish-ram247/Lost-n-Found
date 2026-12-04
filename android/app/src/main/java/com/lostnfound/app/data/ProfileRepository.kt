package com.lostnfound.app.data

import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/** The signed-in user's profile from our server, including their role. */
interface ProfileRepository {
    suspend fun me(): Me
}

/**
 * Not cached: a screen that needs the role asks when it opens, so a role granted or
 * removed by an admin shows up the next time the screen opens, without signing out.
 */
class ApiProfileRepository @Inject constructor(private val api: LostnFoundApi) : ProfileRepository {
    override suspend fun me(): Me = api.me()
}

/**
 * True if the user is security desk staff. If the server can't be reached, show the member
 * view: hiding a staff button is safe, and the server would refuse a member anyway.
 */
suspend fun ProfileRepository.isStaff(): Boolean =
    try {
        me().isStaff
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }
