package com.pingx.nexchat.feature.authentication.data

import android.content.Context
import android.content.SharedPreferences
import com.pingx.nexchat.core.network.TokenProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TokenManager @Inject constructor(
    @ApplicationContext context: Context
) : TokenProvider {

    private val prefs: SharedPreferences = context.getSharedPreferences("nexchat_auth_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_TOKEN = "jwt_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_PROFILE_COMPLETE = "is_profile_complete"
    }

    override fun getToken(): String? {
        return prefs.getString(KEY_TOKEN, null)
    }

    fun saveToken(token: String, userId: String, name: String? = null, isProfileComplete: Boolean = false) {
        prefs.edit()
            .putString(KEY_TOKEN, token)
            .putString(KEY_USER_ID, userId)
            .putString(KEY_USER_NAME, name)
            .putBoolean(KEY_PROFILE_COMPLETE, isProfileComplete)
            .apply()
    }

    fun saveUserName(name: String) {
        prefs.edit()
            .putString(KEY_USER_NAME, name)
            .putBoolean(KEY_PROFILE_COMPLETE, true)
            .apply()
    }

    fun getUserName(): String? {
        return prefs.getString(KEY_USER_NAME, null)
    }

    fun isProfileComplete(): Boolean {
        return prefs.getBoolean(KEY_PROFILE_COMPLETE, false)
    }

    fun getUserId(): String? {
        return prefs.getString(KEY_USER_ID, null)
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}
