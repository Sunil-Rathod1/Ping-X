package com.pingx.nexchat.feature.authentication.di

import com.pingx.nexchat.core.network.TokenProvider
import com.pingx.nexchat.feature.authentication.data.TokenManager
import com.pingx.nexchat.feature.authentication.repository.AuthRepository
import com.pingx.nexchat.feature.authentication.repository.AuthRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(
        impl: AuthRepositoryImpl
    ): AuthRepository

    @Binds
    @Singleton
    abstract fun bindTokenProvider(
        tokenManager: TokenManager
    ): TokenProvider
}
