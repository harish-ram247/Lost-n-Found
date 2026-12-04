package com.lostnfound.app.di

import com.google.firebase.auth.FirebaseAuth
import com.lostnfound.app.BuildConfig
import com.lostnfound.app.data.AndroidPhotoCompressor
import com.lostnfound.app.data.ApiItemRepository
import com.lostnfound.app.data.ApiProfileRepository
import com.lostnfound.app.data.AuthTokenInterceptor
import com.lostnfound.app.data.ItemRepository
import com.lostnfound.app.data.LostnFoundApi
import com.lostnfound.app.data.PhotoCompressor
import com.lostnfound.app.data.ProfileRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/**
 * Tells Hilt how to build shared objects. Each is created once (@Singleton) and
 * handed to whichever class asks for it in its constructor.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun firebaseAuth(): FirebaseAuth = FirebaseAuth.getInstance()

    @Provides
    @Singleton
    fun json(): Json = Json {
        ignoreUnknownKeys = true // the server can add fields without breaking older apps
        explicitNulls = false // leave null fields out of requests
    }

    @Provides
    @Singleton
    fun okHttp(authInterceptor: AuthTokenInterceptor): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(authInterceptor)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun api(client: OkHttpClient, json: Json): LostnFoundApi = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(LostnFoundApi::class.java)

    @Provides
    @Singleton
    fun clock(): Clock = Clock.systemDefaultZone()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    /** Whenever something asks for an ItemRepository, give it the real API one. */
    @Binds
    abstract fun itemRepository(impl: ApiItemRepository): ItemRepository

    @Binds
    abstract fun profileRepository(impl: ApiProfileRepository): ProfileRepository

    @Binds
    abstract fun photoCompressor(impl: AndroidPhotoCompressor): PhotoCompressor
}
