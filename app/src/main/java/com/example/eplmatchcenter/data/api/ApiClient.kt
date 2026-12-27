package com.example.eplmatchcenter.data.api

import com.example.eplmatchcenter.BuildConfig
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Retrofit/OkHttp setup for the EPL caching proxy.
 *
 * v1 (API-Ninjas) used an X-Api-Key interceptor plus tolerant deserializers
 * that neutralized the free plan's "premium subscribers only" placeholder
 * strings. The proxy migration removes all of that: ESPN returns real
 * numeric scores during live play, the proxy returns a clean normalized
 * contract, and no API keys exist anywhere in the app.
 */
object ApiClient {

    /** Proxy base URL — emulator default 10.0.2.2 maps to the host machine. */
    const val BASE_URL: String = BuildConfig.PROXY_BASE_URL

    /** Plain Gson; also reused by [com.example.eplmatchcenter.data.local.CacheStore]. */
    val gson: Gson = GsonBuilder().create()

    fun create(): FootballApiService {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()

        return Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttp)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(FootballApiService::class.java)
    }
}
