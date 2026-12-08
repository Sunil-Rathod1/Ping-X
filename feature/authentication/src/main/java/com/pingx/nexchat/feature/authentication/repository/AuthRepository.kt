package com.pingx.nexchat.feature.authentication.repository

import com.pingx.nexchat.core.network.AuthApiService
import com.pingx.nexchat.core.network.AuthResponse
import com.pingx.nexchat.core.network.LoginRequest
import com.pingx.nexchat.core.network.RegisterRequest
import com.pingx.nexchat.core.network.SendOtpRequest
import com.pingx.nexchat.core.network.SendOtpResponse
import com.pingx.nexchat.core.network.UpdateProfileRequest
import com.pingx.nexchat.core.network.VerifyOtpRequest
import com.pingx.nexchat.feature.authentication.data.TokenManager
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

interface AuthRepository {
    suspend fun sendOtp(phoneNumber: String): Result<SendOtpResponse>
    suspend fun verifyOtp(phoneNumber: String, otp: String, verificationId: String? = null): Result<AuthResponse>
    suspend fun login(phoneNumber: String, password: String): Result<AuthResponse>
    suspend fun register(phoneNumber: String, password: String, name: String): Result<AuthResponse>
    suspend fun updateProfile(name: String): Result<Boolean>
    fun isLoggedIn(): Boolean
    fun isProfileComplete(): Boolean
    fun getUserName(): String?
    fun logout()
}

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val authApiService: AuthApiService,
    private val tokenManager: TokenManager
) : AuthRepository {

    private fun extractErrorMessage(errorBody: String?, fallback: String): String {
        if (errorBody.isNullOrBlank()) return fallback
        return try {
            val json = JSONObject(errorBody)
            json.optString("message").takeIf { it.isNotBlank() } ?: fallback
        } catch (e: Exception) {
            fallback
        }
    }

    override suspend fun sendOtp(phoneNumber: String): Result<SendOtpResponse> {
        return try {
            val response = withTimeoutOrNull(8000L) {
                authApiService.sendOtp(SendOtpRequest(phoneNumber))
            } ?: return Result.failure(Exception("Server timed out. Please check your connection."))

            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                val msg = extractErrorMessage(response.errorBody()?.string(), "Failed to send OTP")
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception("Unable to reach server. Please check your connection."))
        }
    }

    override suspend fun verifyOtp(
        phoneNumber: String,
        otp: String,
        verificationId: String?
    ): Result<AuthResponse> {
        return try {
            val response = withTimeoutOrNull(8000L) {
                authApiService.verifyOtp(VerifyOtpRequest(phoneNumber, otp, verificationId))
            } ?: return Result.failure(Exception("Server timed out. Please try again."))

            if (response.isSuccessful && response.body() != null) {
                val authResponse = response.body()!!
                val userName = authResponse.name
                val isProfileComplete = !authResponse.isNewUser && !userName.isNullOrBlank() && !userName.startsWith("User ")
                tokenManager.saveToken(
                    token = authResponse.token,
                    userId = authResponse.userId,
                    name = userName,
                    isProfileComplete = isProfileComplete
                )
                Result.success(authResponse)
            } else {
                val msg = extractErrorMessage(response.errorBody()?.string(), "Invalid or expired OTP")
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception("Unable to verify OTP. Check your network connection."))
        }
    }

    override suspend fun updateProfile(name: String): Result<Boolean> {
        return try {
            val response = withTimeoutOrNull(8000L) {
                authApiService.updateProfile(UpdateProfileRequest(name.trim()))
            } ?: return Result.failure(Exception("Server timed out. Please try again."))

            if (response.isSuccessful) {
                tokenManager.saveUserName(name.trim())
                Result.success(true)
            } else {
                val msg = extractErrorMessage(response.errorBody()?.string(), "Failed to save profile")
                Result.failure(Exception(msg))
            }
        } catch (e: Exception) {
            Result.failure(Exception("Unable to update profile. Check your network connection."))
        }
    }

    override suspend fun login(phoneNumber: String, password: String): Result<AuthResponse> {
        return try {
            val response = authApiService.login(LoginRequest(phoneNumber, password))
            if (response.isSuccessful && response.body() != null) {
                val auth = response.body()!!
                tokenManager.saveToken(auth.token, auth.userId, auth.name, isProfileComplete = true)
                Result.success(auth)
            } else {
                Result.failure(Exception(extractErrorMessage(response.errorBody()?.string(), response.message())))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun register(
        phoneNumber: String,
        password: String,
        name: String
    ): Result<AuthResponse> {
        return try {
            val response = authApiService.register(RegisterRequest(phoneNumber, password, name))
            if (response.isSuccessful && response.body() != null) {
                val auth = response.body()!!
                tokenManager.saveToken(auth.token, auth.userId, auth.name, isProfileComplete = true)
                Result.success(auth)
            } else {
                Result.failure(Exception(extractErrorMessage(response.errorBody()?.string(), response.message())))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun isLoggedIn(): Boolean {
        return !tokenManager.getToken().isNullOrBlank()
    }

    override fun isProfileComplete(): Boolean {
        return tokenManager.isProfileComplete()
    }

    override fun getUserName(): String? {
        return tokenManager.getUserName()
    }

    override fun logout() {
        tokenManager.clear()
    }
}
