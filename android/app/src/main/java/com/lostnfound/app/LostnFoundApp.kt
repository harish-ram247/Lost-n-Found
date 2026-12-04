package com.lostnfound.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.lostnfound.app.push.PushService
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import javax.inject.Inject

/**
 * Starts Hilt, which creates and shares objects such as the API client across the app.
 * Also tells Coil (the image loader) to use the same OkHttp client, so photo requests
 * carry the sign-in token like every other API call.
 */
@HiltAndroidApp
class LostnFoundApp : Application(), SingletonImageLoader.Factory {

    @Inject lateinit var okHttp: OkHttpClient

    override fun onCreate() {
        super.onCreate()
        PushService.createChannel(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { okHttp })) }
            .build()
}
