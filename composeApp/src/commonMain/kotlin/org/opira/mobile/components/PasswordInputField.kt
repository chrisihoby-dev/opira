package org.opira.mobile.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import compose.icons.FeatherIcons
import compose.icons.feathericons.Eye
import compose.icons.feathericons.EyeOff
import org.opira.mobile.theme.Dimens

/**
 * A password field with a show/hide button, styled like [ProfileInputField]; the keyboard's Done key calls [onDone].
 *
 * Compose's secure text field keeps its text in its own state. The screen's ViewModel stays the source of truth: each
 * edit goes out through [onValueChange], and a [value] the ViewModel sets itself (such as the reset to an empty
 * password) is written back into the field; an edit that comes back is not, see [OwnEdits]. [hint] stands under the field, for what the password must be.
 */
@Composable
fun PasswordInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    icon: ImageVector,
    hidden: Boolean,
    onToggleHidden: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    hint: String? = null,
) {
    val state = rememberTextFieldState(value)
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)

    val ownEdits = remember { OwnEdits() }

    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { text ->
            if (ownEdits.areOnTheirWay || text != latestValue) {
                ownEdits.send(text)
                latestOnValueChange(text)
            }
        }
    }
    LaunchedEffect(value) {
        if (!ownEdits.takeBack(value) && state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
    }

    OutlinedSecureTextField(
        state = state,
        modifier = modifier.fillMaxWidth(),
        textStyle = MaterialTheme.typography.bodyLarge,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(Dimens.iconSizeSmall)) },
        trailingIcon = {
            IconButton(onClick = onToggleHidden, modifier = Modifier.testTag("toggle_password_visibility")) {
                Icon(
                    imageVector = if (hidden) FeatherIcons.Eye else FeatherIcons.EyeOff,
                    contentDescription = if (hidden) "Show password" else "Hide password",
                )
            }
        },
        isError = isError,
        supportingText = hint?.let { { Text(it) } },
        textObfuscationMode = if (hidden) TextObfuscationMode.Hidden else TextObfuscationMode.Visible,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        onKeyboardAction = { onDone() },
        shape = MaterialTheme.shapes.medium,
    )
}
