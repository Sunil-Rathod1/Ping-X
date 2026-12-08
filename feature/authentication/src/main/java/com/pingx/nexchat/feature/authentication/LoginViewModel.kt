package com.pingx.nexchat.feature.authentication

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pingx.nexchat.feature.authentication.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LoginStep {
    ENTER_PHONE,
    ENTER_OTP
}

data class LoginUiState(
    val step: LoginStep = LoginStep.ENTER_PHONE,
    val phoneNumber: String = "",
    val verificationId: String? = null,
    val isLoading: Boolean = false,
    val phoneError: String? = null,
    val otpError: String? = null,
    val generalError: String? = null,
    val resendCooldownSeconds: Int = 0,
    val isSuccess: Boolean = false
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var resendTimerJob: Job? = null

    fun resetAll() {
        resendTimerJob?.cancel()
        _uiState.value = LoginUiState()
    }

    fun validatePhoneNumber(phoneNumber: String): String? {
        val cleanPhone = phoneNumber.filter { it.isDigit() }
        return when {
            cleanPhone.isEmpty() -> "Mobile number is required"
            cleanPhone.length != 10 -> "Mobile number must be exactly 10 digits"
            !cleanPhone.matches(Regex("^[6-9]\\d{9}$")) -> "Must start with digits 6, 7, 8, or 9"
            else -> null
        }
    }

    fun validateOtp(otp: String): String? {
        val cleanOtp = otp.filter { it.isDigit() }
        return when {
            cleanOtp.isEmpty() -> "OTP code is required"
            cleanOtp.length != 6 -> "OTP code must be 6 digits"
            else -> null
        }
    }

    fun sendOtp(phoneNumber: String) {
        val error = validatePhoneNumber(phoneNumber)
        if (error != null) {
            _uiState.value = _uiState.value.copy(phoneError = error)
            return
        }

        val cleanPhone = phoneNumber.filter { it.isDigit() }

        _uiState.value = _uiState.value.copy(
            isLoading = true,
            phoneError = null,
            generalError = null
        )

        viewModelScope.launch {
            val result = authRepository.sendOtp(cleanPhone)
            result.fold(
                onSuccess = { response ->
                    _uiState.value = _uiState.value.copy(
                        step = LoginStep.ENTER_OTP,
                        phoneNumber = cleanPhone,
                        verificationId = response.verificationId,
                        isLoading = false,
                        phoneError = null,
                        generalError = null
                    )
                    startResendCooldown()
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        generalError = error.message ?: "Failed to send OTP. Please try again."
                    )
                }
            )
        }
    }

    fun verifyOtp(otp: String) {
        val error = validateOtp(otp)
        if (error != null) {
            _uiState.value = _uiState.value.copy(otpError = error)
            return
        }

        val cleanOtp = otp.filter { it.isDigit() }
        val currentPhone = _uiState.value.phoneNumber
        val currentVerificationId = _uiState.value.verificationId

        _uiState.value = _uiState.value.copy(
            isLoading = true,
            otpError = null,
            generalError = null
        )

        viewModelScope.launch {
            val result = authRepository.verifyOtp(currentPhone, cleanOtp, currentVerificationId)
            result.fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        isSuccess = true,
                        generalError = null
                    )
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        otpError = error.message ?: "Invalid OTP. Please try again."
                    )
                }
            )
        }
    }

    fun resendOtp() {
        if (_uiState.value.resendCooldownSeconds > 0) return
        val currentPhone = _uiState.value.phoneNumber
        if (currentPhone.isNotBlank()) {
            sendOtp(currentPhone)
        }
    }

    private fun startResendCooldown() {
        resendTimerJob?.cancel()
        resendTimerJob = viewModelScope.launch {
            for (i in 30 downTo 0) {
                _uiState.value = _uiState.value.copy(resendCooldownSeconds = i)
                delay(1000L)
            }
        }
    }

    fun resetToPhoneStep() {
        resendTimerJob?.cancel()
        _uiState.value = _uiState.value.copy(
            step = LoginStep.ENTER_PHONE,
            phoneError = null,
            otpError = null,
            generalError = null,
            isLoading = false,
            resendCooldownSeconds = 0
        )
    }

    fun clearPhoneError() {
        _uiState.value = _uiState.value.copy(phoneError = null, generalError = null)
    }

    fun clearOtpError() {
        _uiState.value = _uiState.value.copy(otpError = null, generalError = null)
    }
}
