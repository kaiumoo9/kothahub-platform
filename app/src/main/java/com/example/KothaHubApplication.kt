package com.example

import android.app.Application
import com.example.data.AppPreferencesRepository
import com.example.network.NetworkConnectivityObserver
import com.example.notifications.NotificationDispatcher
import com.example.notifications.NotificationSyncWorker

class KothaHubApplication : Application() {

    lateinit var preferencesRepository: AppPreferencesRepository
        private set

    lateinit var connectivityObserver: NetworkConnectivityObserver
        private set

    override fun onCreate() {
        super.onCreate()
        preferencesRepository = AppPreferencesRepository(this)
        connectivityObserver = NetworkConnectivityObserver(this)
        NotificationDispatcher.createNotificationChannels(this)
        NotificationSyncWorker.schedulePeriodicSync(this)
    }
}
