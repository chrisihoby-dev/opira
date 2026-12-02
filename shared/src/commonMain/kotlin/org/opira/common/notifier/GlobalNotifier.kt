package org.opira.common.notifier

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class GlobalNotifier {
    val messageState: StateFlow<GlobalMessage?> field = MutableStateFlow<GlobalMessage?>(null)

    fun showMessage(message: String, type: MessageType = MessageType.INFO, isDismissible: Boolean = true) {
        messageState.value = GlobalMessage(text = message, type = type, isDismissible = isDismissible)
    }

    fun clearMessage() {
        messageState.value = null
    }
}
