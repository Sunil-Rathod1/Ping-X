package com.pingx.nexchat.feature.authentication

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.pingx.nexchat.core.designsystem.components.PingXLogoMark

@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var phoneNumberInput by remember { mutableStateOf("") }
    var otpInput by remember { mutableStateOf("") }

    // Intercept system Back button during OTP step to return to Phone Step
    BackHandler(enabled = uiState.step == LoginStep.ENTER_OTP) {
        viewModel.resetToPhoneStep()
        otpInput = ""
    }

    // Ensure state is reset whenever LoginScreen is launched or displayed
    LaunchedEffect(Unit) {
        viewModel.resetAll()
        phoneNumberInput = ""
        otpInput = ""
    }

    LaunchedEffect(uiState.isSuccess) {
        if (uiState.isSuccess) {
            onLoginSuccess()
            viewModel.resetAll()
            phoneNumberInput = ""
            otpInput = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PingXLogoMark(modifier = Modifier.size(88.dp))

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Ping-X",
            style = MaterialTheme.typography.displayMedium,
            color = MaterialTheme.colorScheme.primary
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = if (uiState.step == LoginStep.ENTER_PHONE) "Enter your mobile number to get started" else "Verify Mobile Number",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(32.dp))

        if (uiState.step == LoginStep.ENTER_PHONE) {
            // STEP 1: Enter Mobile Number
            OutlinedTextField(
                value = phoneNumberInput,
                onValueChange = { newValue ->
                    val filtered = newValue.filter { it.isDigit() }
                    if (filtered.length <= 10) {
                        phoneNumberInput = filtered
                        viewModel.clearPhoneError()
                    }
                },
                label = { Text("Mobile Number") },
                prefix = { Text("+91 ") },
                singleLine = true,
                isError = uiState.phoneError != null,
                supportingText = {
                    if (uiState.phoneError != null) {
                        Text(
                            text = uiState.phoneError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                trailingIcon = {
                    if (phoneNumberInput.isNotEmpty()) {
                        IconButton(onClick = {
                            phoneNumberInput = ""
                            viewModel.clearPhoneError()
                        }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear phone number")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = { viewModel.sendOtp(phoneNumberInput) }
                ),
                modifier = Modifier.fillMaxWidth()
            )

            if (uiState.generalError != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = uiState.generalError!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = {
                    viewModel.sendOtp(phoneNumberInput)
                },
                enabled = !uiState.isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                if (uiState.isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Send OTP", style = MaterialTheme.typography.titleMedium)
                }
            }
        } else {
            // STEP 2: Enter OTP
            Text(
                text = "OTP sent to +91 $phoneNumberInput",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = otpInput,
                onValueChange = { newValue ->
                    val filtered = newValue.filter { it.isDigit() }
                    if (filtered.length <= 6) {
                        otpInput = filtered
                        viewModel.clearOtpError()
                    }
                },
                label = { Text("Enter OTP Code") },
                placeholder = { Text("Use OTP: 123456") },
                singleLine = true,
                isError = uiState.otpError != null,
                supportingText = {
                    if (uiState.otpError != null) {
                        Text(
                            text = uiState.otpError!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                trailingIcon = {
                    if (otpInput.isNotEmpty()) {
                        IconButton(onClick = {
                            otpInput = ""
                            viewModel.clearOtpError()
                        }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear OTP")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = { viewModel.verifyOtp(otpInput) }
                ),
                modifier = Modifier.fillMaxWidth()
            )

            if (uiState.generalError != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = uiState.generalError!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = {
                    viewModel.verifyOtp(otpInput)
                },
                enabled = !uiState.isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                if (uiState.isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Verify & Login", style = MaterialTheme.typography.titleMedium)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = {
                        viewModel.resetToPhoneStep()
                        otpInput = ""
                    }
                ) {
                    Text("Change Number")
                }

                TextButton(
                    onClick = {
                        viewModel.resendOtp()
                    },
                    enabled = uiState.resendCooldownSeconds == 0 && !uiState.isLoading
                ) {
                    Text(
                        if (uiState.resendCooldownSeconds > 0) "Resend in ${uiState.resendCooldownSeconds}s" else "Resend OTP"
                    )
                }
            }
        }
    }
}
