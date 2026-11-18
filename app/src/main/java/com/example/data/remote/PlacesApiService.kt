package com.example.data.remote

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Url
import java.util.concurrent.TimeUnit

interface NominatimApi {
    @GET("search")
    suspend fun searchByPostalCode(
        @Query("postalcode") postalCode: String,
        @Query("format") format: String = "json",
        @Query("addressdetails") addressDetails: Int = 1,
        @Query("limit") limit: Int = 1
    ): List<NominatimResult>

    @GET("search")
    suspend fun searchByQuery(
        @Query("q") query: String,
        @Query("format") format: String = "json",
        @Query("addressdetails") addressDetails: Int = 1,
        @Query("limit") limit: Int = 1
    ): List<NominatimResult>

    @GET("search")
    suspend fun searchBounded(
        @Query("q") query: String,
        @Query("viewbox") viewbox: String,
        @Query("bounded") bounded: Int = 1,
        @Query("format") format: String = "json",
        @Query("addressdetails") addressDetails: Int = 1,
        @Query("extratags") extraTags: Int = 1,
        @Query("limit") limit: Int = 20
    ): List<NominatimResult>

    @GET("reverse")
    suspend fun reverse(
        @Query("lat") lat: Double,
        @Query("lon") lon: Double,
        @Query("format") format: String = "json",
        @Query("addressdetails") addressDetails: Int = 1
    ): NominatimResult
}

interface OverpassApi {
    @FormUrlEncoded
    @POST
    suspend fun queryPlaces(
        @Url url: String,
        @Field("data") query: String
    ): OverpassResponse
}

interface PhotonApi {
    @GET("api/")
    suspend fun searchPlaces(
        @Query("q") query: String,
        @Query("lat") lat: Double,
        @Query("lon") lon: Double,
        @Query("bbox") bbox: String,
        @Query("limit") limit: Int = 20
    ): PhotonResponse
}

object PlacesNetworkClient {
    private val logging = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BASIC
    }

    private fun buildClient(callTimeoutSeconds: Long, readTimeoutSeconds: Long): OkHttpClient {
        return OkHttpClient.Builder()
            .callTimeout(callTimeoutSeconds, TimeUnit.SECONDS)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", "TRVLGuideAndroid/1.0 (https://trvlguide.app)")
                    .header("Accept", "*/*")
                    .build()
                chain.proceed(request)
            }
            .addInterceptor(logging)
            .build()
    }

    private val standardOkHttpClient: OkHttpClient by lazy {
        buildClient(callTimeoutSeconds = 12, readTimeoutSeconds = 12)
    }

    // Fast-fail client for Overpass so congested public servers fall back to Nominatim/Photon in <= 5s
    private val overpassFastOkHttpClient: OkHttpClient by lazy {
        buildClient(callTimeoutSeconds = 5, readTimeoutSeconds = 5)
    }

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    val nominatimApi: NominatimApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://nominatim.openstreetmap.org/")
            .client(standardOkHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(NominatimApi::class.java)
    }

    val overpassApi: OverpassApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://overpass-api.de/api/")
            .client(overpassFastOkHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(OverpassApi::class.java)
    }

    val photonApi: PhotonApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://photon.komoot.io/")
            .client(standardOkHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(PhotonApi::class.java)
    }
}
