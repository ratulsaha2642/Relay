package com.example.di

import android.content.Context
import com.example.R
import com.example.data.local.PreferencesRepository
import com.example.data.local.RelayDatabase
import com.example.data.local.UserSettings
import com.example.data.online.OnlineMessagingRepository
import com.example.data.repository.RelayRepository
import com.example.notifications.RelayNotificationHelper
import com.example.security.DeviceIdentityManager
import com.example.transport.OfflineTransportCoordinator
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore

class RelayAppContainer(context: Context) {
    private val appContext = context.applicationContext

    val identity = DeviceIdentityManager(appContext)
    val database = RelayDatabase.getInstance(appContext)
    val preferences = PreferencesRepository(appContext)

    @Volatile
    var latestSettings: UserSettings = UserSettings(displayName = identity.defaultDeviceName)

    val notificationHelper = RelayNotificationHelper(
        context = appContext,
        isEnabled = { latestSettings.notificationsEnabled },
    )

    val transport = OfflineTransportCoordinator(
        context = appContext,
        database = database,
        identity = identity,
        getDisplayName = { latestSettings.displayName.ifBlank { identity.defaultDeviceName } },
        isClipboardReceiveAllowed = { latestSettings.allowClipboardReceive },
        isAutoAcceptTrusted = { latestSettings.autoAcceptTrusted },
        notificationHelper = notificationHelper,
    )

    val repository = RelayRepository(
        database = database,
        transport = transport,
        getDisplayName = { latestSettings.displayName.ifBlank { identity.defaultDeviceName } },
    )

    val isFirebaseConfigured: Boolean by lazy {
        FirebaseApp.getApps(appContext).isNotEmpty()
    }

    val onlineRepository: OnlineMessagingRepository by lazy {
        val dbId = appContext.getString(R.string.firestore_database_id)
        OnlineMessagingRepository(FirebaseFirestore.getInstance(dbId))
    }
}
