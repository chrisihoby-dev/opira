package org.opira.bookapi.infrastructure.config

import arrow.core.raise.catch
import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import org.slf4j.LoggerFactory

object FirebaseInitializer {
    private val logger = LoggerFactory.getLogger(javaClass)

    fun initialize(serviceAccountPath: String = "service-account.json") {
        catch({
            // Check if already initialized
            if (FirebaseApp.getApps().isNotEmpty()) return

            val envJson = System.getenv("FIREBASE_SERVICE_ACCOUNT_JSON")
            val stream: InputStream? = if (!envJson.isNullOrBlank()) {
                envJson.byteInputStream()
            } else {
                val file = File(serviceAccountPath)
                if (file.exists()) {
                    FileInputStream(file)
                } else {
                    javaClass.classLoader.getResourceAsStream("service-account.json")
                        ?: Thread.currentThread().contextClassLoader.getResourceAsStream("service-account.json")
                }
            }

            if (stream == null) {
                logger.warn(
                    """Firebase Admin SDK not initialized: service-account.json not found at '$serviceAccountPath' 
                        | or in classpath resources, and FIREBASE_SERVICE_ACCOUNT_JSON is not set. 
                        | If this is a production environment, please ensure the file or environment variable exists. 
                        | This is expected in test environments.
""".trimMargin()
                )
                return
            }

            val options = FirebaseOptions.builder()
                .setCredentials(GoogleCredentials.fromStream(stream))
                .build()

            FirebaseApp.initializeApp(options)
            logger.info("Firebase Admin initialized successfully.")
        }) { e ->
            logger.error("Failed to initialize Firebase Admin SDK. Push notifications will not work.", e)
        }
    }
}
