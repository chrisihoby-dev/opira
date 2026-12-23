package org.opira.book

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import co.touchlab.kermit.Logger
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.handleDeeplinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.android.ext.android.getKoin
import org.koin.android.ext.android.inject
import org.opira.common.notifications.PushTokenManager
import org.opira.common.notifier.GlobalNotifier
import org.opira.common.notifier.MessageType
import org.opira.common.services.signInLinkFailureMessage
import org.opira.mobile.App
import org.opira.mobile.navigation.DeepLinkEvent
import org.opira.mobile.navigation.DeepLinkManager

class MainActivity : ComponentActivity() {

    private val deepLinkManager: DeepLinkManager by inject()
    private val supabase: SupabaseClient by inject()
    private val globalNotifier: GlobalNotifier by inject()

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            Logger.i { "Notification permission granted" }
            fetchAndRegisterFcmToken()
        } else {
            Logger.w { "Notification permission denied" }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            App()
        }
        handleIntent(intent)

        askNotificationPermission()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        // Only where the link points, never the link: after a sign-in it carries a one-time code.
        Logger.withTag("MainActivity").i {
            "handleIntent called, extras: ${intent.extras?.keySet()?.toList()}, link to: ${intent.data?.host}"
        }

        supabase.handleDeeplinks(
            intent = intent,
            onSessionSuccess = {
                Logger.withTag("MainActivity").i { "Supabase SSO login successful" }
                deepLinkManager.emit(
                    DeepLinkEvent(
                        route = "Home",
                        notificationId = null,
                        targetId = null
                    )
                )
            },
            onError = { error ->
                // Only the kind of error: the message of an answer that cannot be read repeats it, session tokens included.
                Logger.withTag("MainActivity").e { "Supabase SSO login error: ${error::class.simpleName}" }
                signInLinkFailureMessage(error)?.let { globalNotifier.showMessage(it, MessageType.ERROR) }
            }
        )

        // Support both raw FCM keys (from background notifications) and converted keys (from foreground local notifications)
        val notificationId = intent.getStringExtra("notification_id") ?: intent.getStringExtra("notificationId")
        val route = intent.getStringExtra("target_route") ?: intent.getStringExtra("route")
        val targetId = intent.getStringExtra("target_id") ?: intent.getStringExtra("targetId")

        Logger.withTag("MainActivity").i { "Parsed intent: notificationId=$notificationId, route=$route, targetId=$targetId" }

        if (route != null || notificationId != null || targetId != null) {
            Logger.withTag("MainActivity").i { "Emitting DeepLinkEvent" }
            deepLinkManager.emit(
                DeepLinkEvent(
                    route = route,
                    notificationId = notificationId,
                    targetId = targetId
                )
            )
        } else {
            Logger.withTag("MainActivity").i { "No deep link data in intent, skipping" }
        }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                // Permission already granted, ensure token is registered
                fetchAndRegisterFcmToken()
            } else if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                // TODO: display an educational UI explaining to the user the features that will be enabled
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                // Directly ask for the permission
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            // Older versions don't need runtime permission, just register token
            fetchAndRegisterFcmToken()
        }
    }

    @Suppress("DEPRECATION")
    private fun fetchAndRegisterFcmToken() {
        if (FirebaseApp.getApps(this).isEmpty()) {
            Logger.w { "Skipping FCM token registration: Firebase is not initialized" }
            return
        }
        val apiKey = FirebaseApp.getInstance().options.apiKey
        if (apiKey.isBlank() || apiKey.contains("YOUR_FIREBASE_API_KEY") || apiKey == "API_KEY") {
            Logger.w { "Skipping FCM token registration: placeholder Firebase API key configured in google-services.json" }
            return
        }

        try {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (!task.isSuccessful) {
                    Logger.w { "Fetching FCM registration token failed: ${task.exception}" }
                    return@addOnCompleteListener
                }

                // Get new FCM registration token
                val token = task.result
                if (token.isNullOrBlank()) {
                    Logger.w { "FCM registration token is empty or null" }
                    return@addOnCompleteListener
                }

                // Delegate to the shared multiplatform manager on a background dispatcher. The activity is the
                // app's entry point, where dependencies are chosen, so the dispatcher is chosen here too.
                @Suppress("InjectDispatcher")
                lifecycleScope.launch(Dispatchers.Default) {
                    val pushTokenManager = getKoin().get<PushTokenManager>()
                    pushTokenManager.registerToken(token, "android")
                }
            }
        } catch (e: IllegalArgumentException) {
            Logger.w(e) { "FCM initialization skipped: Invalid Firebase configuration" }
        } catch (e: IllegalStateException) {
            Logger.w(e) { "FCM initialization skipped: Firebase in invalid state" }
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}
