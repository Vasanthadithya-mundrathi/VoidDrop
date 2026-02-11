package com.voiddrop.app.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.voiddrop.app.domain.repository.AppSettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementation of AppSettingsRepository using Jetpack DataStore.
 */
@Singleton
class AppSettingsRepositoryImpl @Inject constructor(
    private val dataStore: DataStore<Preferences>
) : AppSettingsRepository {

    companion object {
        private val TURN_SERVER_IP_KEY = stringPreferencesKey("turn_server_ip")
        private const val DEFAULT_TURN_IP = "171.61.238.200" // Public IP for international access
    }

    override fun getTurnServerIp(): Flow<String> {
        return dataStore.data.map { preferences ->
            preferences[TURN_SERVER_IP_KEY] ?: DEFAULT_TURN_IP
        }
    }

    override suspend fun setTurnServerIp(ip: String) {
        dataStore.edit { preferences ->
            preferences[TURN_SERVER_IP_KEY] = ip
        }
    }

    override fun getDefaultTurnServerIp(): String = DEFAULT_TURN_IP
}
