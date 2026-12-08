package com.pingx.nexchat.core.network

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT

data class LoginRequest(
    val phoneNumber: String,
    val password: String
)

data class RegisterRequest(
    val phoneNumber: String,
    val password: String,
    val name: String
)

data class SendOtpRequest(
    val phoneNumber: String
)

data class SendOtpResponse(
    val success: Boolean,
    val message: String?,
    val verificationId: String? = null
)

data class VerifyOtpRequest(
    val phoneNumber: String,
    val otp: String,
    val verificationId: String? = null
)

data class AuthResponse(
    val token: String,
    val userId: String,
    val phoneNumber: String,
    val name: String?,
    val isNewUser: Boolean = false
)

data class UpdateProfileRequest(
    val name: String,
    val about: String? = null
)

data class UpdateProfileResponse(
    val success: Boolean,
    val message: String? = null
)

interface AuthApiService {

    @POST("auth/send-otp")
    suspend fun sendOtp(
        @Body request: SendOtpRequest
    ): Response<SendOtpResponse>

    @POST("auth/verify-otp")
    suspend fun verifyOtp(
        @Body request: VerifyOtpRequest
    ): Response<AuthResponse>

    @POST("auth/login")
    suspend fun login(
        @Body request: LoginRequest
    ): Response<AuthResponse>

    @POST("auth/register")
    suspend fun register(
        @Body request: RegisterRequest
    ): Response<AuthResponse>

    @PUT("auth/profile")
    suspend fun updateProfile(
        @Body request: UpdateProfileRequest
    ): Response<UpdateProfileResponse>
}
