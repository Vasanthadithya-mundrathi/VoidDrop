package com.voiddrop.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Application class for VoidDrop Native MVP.
 * 
 * This class serves as the entry point for Hilt dependency injection
 * and handles application-level initialization.
 */
@HiltAndroidApp
class VoidDropApplication : Application() {
    
    override fun onCreate() {
        super.onCreate()
        // Application-level initialization can be added here
    }
}