package ir.melipayamak.messenger.network

import com.google.gson.JsonObject
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.POST
import java.util.concurrent.TimeUnit

interface MelipayamakApi {

    @FormUrlEncoded
    @POST("SendSMS")
    suspend fun sendSms(
        @Field("username") username: String,
        @Field("password") password: String,
        @Field("to") to: String,
        @Field("from") from: String,
        @Field("text") text: String,
        @Field("isFlash") isFlash: Boolean = false
    ): JsonObject

    @FormUrlEncoded
    @POST("BaseServiceNumber")
    suspend fun sendByPattern(
        @Field("username") username: String,
        @Field("password") password: String,
        @Field("text") text: String,
        @Field("to") to: String,
        @Field("bodyId") bodyId: Int
    ): JsonObject

    @FormUrlEncoded
    @POST("GetMessages")
    suspend fun getMessages(
        @Field("username") username: String,
        @Field("password") password: String,
        @Field("location") location: Int = 1, // 1 = received, 2 = sent, -1 = all
        @Field("index") index: Int = 0,
        @Field("count") count: Int = 50,
        @Field("from") from: String = ""
    ): JsonObject

    @FormUrlEncoded
    @POST("GetDeliveries2")
    suspend fun getDelivery(
        @Field("username") username: String,
        @Field("password") password: String,
        @Field("recId") recId: Long
    ): JsonObject

    @FormUrlEncoded
    @POST("GetCredit")
    suspend fun getCredit(
        @Field("username") username: String,
        @Field("password") password: String
    ): JsonObject

    @FormUrlEncoded
    @POST("GetUserNumbers")
    suspend fun getUserNumbers(
        @Field("username") username: String,
        @Field("password") password: String
    ): JsonObject

    @FormUrlEncoded
    @POST("GetBasePrice")
    suspend fun getBasePrice(
        @Field("username") username: String,
        @Field("password") password: String
    ): JsonObject
}

object MelipayamakClient {
    private const val BASE_URL = "https://rest.payamak-panel.com/api/SendSMS/"

    private val okHttp: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()
    }

    val api: MelipayamakApi by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttp)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(MelipayamakApi::class.java)
    }
}
