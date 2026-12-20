package com.sincrop.dialer

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

class SincropApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Firebase serve solo per le notifiche push; senza configurazione l'app funziona lo stesso.
        if (BuildConfig.FCM_APPID.isNotEmpty() && FirebaseApp.getApps(this).isEmpty()) {
            FirebaseApp.initializeApp(
                this,
                FirebaseOptions.Builder()
                    .setApiKey(BuildConfig.FCM_APIKEY)
                    .setApplicationId(BuildConfig.FCM_APPID)
                    .setProjectId(BuildConfig.FCM_PROJECTID)
                    .setGcmSenderId(BuildConfig.FCM_SENDERID)
                    .build()
            )
        }
    }
}
