package com.abhyasmitra.ai.data.remote

import com.abhyasmitra.ai.data.remote.dto.AudioRequestDto
import com.abhyasmitra.ai.data.remote.dto.HealthDto
import com.abhyasmitra.ai.data.remote.dto.HistoryDto
import com.abhyasmitra.ai.data.remote.dto.JobCreatedDto
import com.abhyasmitra.ai.data.remote.dto.JobStatusDto
import com.abhyasmitra.ai.data.remote.dto.ResultDto
import com.abhyasmitra.ai.data.remote.dto.TranslateRequestDto
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

interface ApiService {

    @GET("api/v1/health")
    suspend fun health(): HealthDto

    @Multipart
    @POST("api/v1/jobs")
    suspend fun createJob(
        @Part file: MultipartBody.Part,
        @Part("language") language: RequestBody,
        @Part("summary_length") summaryLength: RequestBody,
        @Part("generate_questions") generateQuestions: RequestBody,
        @Part("generate_mcqs") generateMcqs: RequestBody,
        @Part("client_id") clientId: RequestBody,
    ): JobCreatedDto

    @GET("api/v1/jobs/{jobId}")
    suspend fun getJob(@Path("jobId") jobId: String): JobStatusDto

    @GET("api/v1/jobs/{jobId}/result")
    suspend fun getResult(@Path("jobId") jobId: String): ResultDto

    @POST("api/v1/jobs/{jobId}/cancel")
    suspend fun cancelJob(@Path("jobId") jobId: String): JobStatusDto

    @POST("api/v1/jobs/{jobId}/translate")
    suspend fun translateResult(
        @Path("jobId") jobId: String,
        @Body request: TranslateRequestDto,
    ): ResultDto

    @GET("api/v1/history")
    suspend fun getHistory(@Query("client_id") clientId: String): HistoryDto

    @DELETE("api/v1/history/{documentId}")
    suspend fun deleteHistory(
        @Path("documentId") documentId: String,
        @Query("client_id") clientId: String,
    )

    @POST("api/v1/audio")
    suspend fun generateAudio(@Body request: AudioRequestDto): ResponseBody
}
