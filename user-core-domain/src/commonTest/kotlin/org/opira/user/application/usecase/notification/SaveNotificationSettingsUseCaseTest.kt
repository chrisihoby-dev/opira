package org.opira.user.application.usecase.notification

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.opira.user.application.ports.outbound.notification.ReleasePushTokenPort
import org.opira.user.application.ports.outbound.notification.SaveNotificationSettingsPort
import org.opira.user.domain.core.NotificationErrorSource
import org.opira.user.domain.core.NotificationSettingsError
import org.opira.user.domain.core.NotificationSettingsSuccess
import org.opira.user.domain.core.UserNotificationSettings

private const val FIRST_USER = "first-user"
private const val SECOND_USER = "second-user"
private const val SHARED_PHONE_TOKEN = "token-of-the-shared-phone"
private const val OTHER_PHONE_TOKEN = "token-of-another-phone"

/** The use case and its two ports over a map. [releasedTokens] lists every token asked to be taken away. */
private class InMemorySettings {
    val byUser = mutableMapOf<String, UserNotificationSettings>()
    val releasedTokens = mutableListOf<String>()

    val save = SaveNotificationSettingsPort { settings ->
        byUser[settings.userId] = settings
        NotificationSettingsSuccess(settings)
    }

    val release = ReleasePushTokenPort { token, keptBy ->
        releasedTokens += token
        byUser.values
            .filter { it.fcmToken == token && it.userId != keptBy }
            .forEach { byUser[it.userId] = it.copy(fcmToken = null) }
        true
    }

    suspend fun saveSettings(settings: UserNotificationSettings) =
        saveNotificationSettings(saveSettings = save, releasePushToken = release, settings = settings)
}

class SaveNotificationSettingsUseCaseTest : BehaviorSpec({

    Given("a phone whose push token is registered by one user") {
        val store = InMemorySettings()
        store.saveSettings(UserNotificationSettings(FIRST_USER, SHARED_PHONE_TOKEN, isPushEnabled = true))
        store.saveSettings(UserNotificationSettings("third-user", OTHER_PHONE_TOKEN))

        When("another user signs in on that phone and registers the same token") {
            val response = store.saveSettings(UserNotificationSettings(SECOND_USER, SHARED_PHONE_TOKEN))

            Then("the token belongs to that user only, and the token of another phone is left alone") {
                response.shouldBeInstanceOf<NotificationSettingsSuccess>()
                store.byUser.mapValues { (_, settings) -> settings.fcmToken } shouldBe mapOf(
                    FIRST_USER to null,
                    "third-user" to OTHER_PHONE_TOKEN,
                    SECOND_USER to SHARED_PHONE_TOKEN
                )
            }

            Then("the first user keeps the other settings") {
                store.byUser.getValue(FIRST_USER).isPushEnabled shouldBe true
            }
        }
    }

    Given("settings that register no token") {
        val store = InMemorySettings()

        When("they carry no token, or ask to clear the one they carry") {
            val toggleOnly = UserNotificationSettings(FIRST_USER, fcmToken = null, isPushEnabled = false)
            val signOut = UserNotificationSettings(SECOND_USER, SHARED_PHONE_TOKEN, clearToken = true)
            store.saveSettings(toggleOnly)
            store.saveSettings(signOut)

            Then("they are saved, and no token is taken away from anyone") {
                store.byUser shouldBe mapOf(FIRST_USER to toggleOnly, SECOND_USER to signOut)
                store.releasedTokens.shouldBeEmpty()
            }
        }
    }

    Given("a store that cannot take the token away from the other users") {
        val store = InMemorySettings()

        When("a user registers a token") {
            val response = saveNotificationSettings(
                saveSettings = store.save,
                releasePushToken = { _, _ -> false },
                settings = UserNotificationSettings(FIRST_USER, SHARED_PHONE_TOKEN)
            )

            Then("the error is reported and nothing is saved, so the token never belongs to two users") {
                response.shouldBeInstanceOf<NotificationSettingsError>()
                response.source shouldBe NotificationErrorSource.DATABASE
                store.byUser.shouldBeEmpty()
            }
        }
    }
})
