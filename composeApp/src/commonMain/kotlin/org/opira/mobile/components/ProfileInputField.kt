package org.opira.mobile.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import org.opira.mobile.components.text.FieldErrorMessage
import org.opira.mobile.theme.Dimens

/**
 * Configuration for the [ProfileInputField].
 *
 * @property keyboardType The type of keyboard to use for the input field.
 * @property imeAction The IME action to be performed when the user presses the action button on the keyboard.
 * @property trailingIcon An optional composable to display as a trailing icon (e.g., password visibility toggle).
 * @property keyboardActions The keyboard actions to be performed in response to users' interaction with the keyboard.
 * @property isError Whether the input field is in an error state.
 * @property errorMessage An optional error message to display below the input field.
 * @property enabled Whether the user can change the value; off for one that is only shown.
 * @property hint An optional line below the field that says something about it, such as why it cannot be changed.
 */
data class ProfileInputFieldConfig(
    val keyboardType: KeyboardType = KeyboardType.Text,
    val imeAction: ImeAction = ImeAction.Next,
    val trailingIcon: @Composable (() -> Unit)? = null,
    val keyboardActions: KeyboardActions = KeyboardActions.Default,
    val isError: Boolean = false,
    val errorMessage: String? = null,
    val enabled: Boolean = true,
    val hint: String? = null,
)

@Composable
fun ProfileInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    config: ProfileInputFieldConfig = ProfileInputFieldConfig()
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = config.enabled,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(Dimens.iconSizeSmall)) },
        trailingIcon = config.trailingIcon,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(
            keyboardType = config.keyboardType,
            imeAction = config.imeAction
        ),
        keyboardActions = config.keyboardActions,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        isError = config.isError,
        supportingText = config.hint?.let { hint -> { Text(hint) } },
        // A value that is only shown still has to be read: Material's own colours fade it too much.
        colors = OutlinedTextFieldDefaults.colors(
            disabledTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            disabledLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            disabledSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            disabledBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
    )
    if (config.errorMessage != null) {
        FieldErrorMessage(config.errorMessage)
    }
}
