package com.voiddrop.app.domain.repository

import kotlinx.coroutines.flow.Flow

/**
 * Repository for managing application settings and preferences.
 */
interface AppSettingsRepository {
    /**
     * Get the current TURN server IP address.
     */
    fun getTurnServerIp(): Flow<String>

    /**
     * Update the TURN server IP address.
     */
    suspend fun setTurnServerIp(ip: String)

    /**
     * Get the default TURN server IP address.
     */
    fun getDefaultTurnServerIp(): String
}
