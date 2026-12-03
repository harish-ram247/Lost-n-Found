package com.lostnfound.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/** Starts Hilt, which creates and shares objects such as the API client across the app. */
@HiltAndroidApp
class LostnFoundApp : Application()
