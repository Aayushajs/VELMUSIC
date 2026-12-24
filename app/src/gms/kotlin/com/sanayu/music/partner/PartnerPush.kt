package com.sanayu.music.partner

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject

object PartnerPush {
    const val CAN_RECEIVE = true

    /** Does nothing in a build without google-services.json. */
    fun register(context: Context, repository: PartnerRepository) {
        if (FirebaseApp.getApps(context).isEmpty()) return
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener(repository::onPushToken)
            .addOnFailureListener { Timber.tag("Partner").w(it, "no push token") }
    }
}

@AndroidEntryPoint
class PartnerMessagingService : FirebaseMessagingService() {
    @Inject lateinit var repository: PartnerRepository
    @Inject lateinit var notifications: PartnerNotifications

    override fun onNewToken(token: String) = repository.onPushToken(token)

    // Already on a worker thread, and the process may be stopped once this returns.
    override fun onMessageReceived(message: RemoteMessage) {
        runBlocking { withTimeoutOrNull(9_000) { notifications.onPush(message.data) } }
    }
}
