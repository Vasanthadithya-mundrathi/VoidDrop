package com.voiddrop.app.di

import com.voiddrop.app.data.remote.WebRTCEngine
import com.voiddrop.app.data.remote.WebRTCEngineImpl
import com.voiddrop.app.data.remote.QRScanner
import com.voiddrop.app.data.remote.QRScannerImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module providing network and communication layer dependencies.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class NetworkModule {

    @Binds
    @Singleton
    abstract fun bindWebRTCEngine(
        webRTCEngineImpl: WebRTCEngineImpl
    ): WebRTCEngine

    @Binds
    @Singleton
    abstract fun bindQRScanner(
        qrScannerImpl: QRScannerImpl
    ): QRScanner
}