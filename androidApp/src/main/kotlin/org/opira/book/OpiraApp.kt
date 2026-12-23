package org.opira.book

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import co.touchlab.kermit.ExperimentalKermitApi
import co.touchlab.kermit.LogcatWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.crashlytics.CrashlyticsLogWriter
import com.google.firebase.FirebaseApp
import org.koin.android.ext.koin.androidContext
import org.opira.common.module.AppConfig
import org.opira.mobile.di.initKoin

@OptIn(ExperimentalKermitApi::class)
class OpiraApp : Application() {
    override fun onCreate() {
        super.onCreate()

        // Without google-services.json Firebase is not initialized, and Crashlytics would throw on the first log line.
        if (FirebaseApp.getApps(this).isNotEmpty()) {
            Logger.setLogWriters(LogcatWriter(), CrashlyticsLogWriter())
        } else {
            Logger.setLogWriters(LogcatWriter())
            Logger.w { "Firebase is not configured (no google-services.json): Crashlytics and push notifications are off" }
        }

        initKoin(
            appConfig = AppConfig(
                supabaseUrl = BuildConfig.SUPABASE_URL,
                supabaseKey = BuildConfig.SUPABASE_KEY,
                apiHost = BuildConfig.API_HOST,
                apiPort = BuildConfig.API_PORT,
                apiHttps = BuildConfig.API_HTTPS,
                googleSignInEnabled = BuildConfig.GOOGLE_SIGN_IN,
                appVersion = BuildConfig.VERSION_NAME,
            )
        ) {
            androidContext(this@OpiraApp)
        }
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "opira_notifications_channel",
                "Opira System Notifications",
                NotificationManager.IMPORTANCE_HIGH
            )
            val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }
}
