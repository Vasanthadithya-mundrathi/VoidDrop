package com.voiddrop.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voiddrop.app.domain.repository.AppSettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ViewModel for managing application settings.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val appSettingsRepository: AppSettingsRepository
) : ViewModel() {

    /**
     * Flow of the current TURN server IP.
     */
    val turnServerIp: StateFlow<String> = appSettingsRepository.getTurnServerIp()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = appSettingsRepository.getDefaultTurnServerIp()
        )

    /**
     * Update the TURN server IP.
     */
    fun updateTurnServerIp(ip: String) {
        viewModelScope.launch {
            appSettingsRepository.setTurnServerIp(ip)
        }
    }
}
