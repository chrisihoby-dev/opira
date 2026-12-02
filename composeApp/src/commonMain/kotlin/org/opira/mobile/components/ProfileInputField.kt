package org.opira.mobile.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import org.opira.mobile.components.text.FieldErrorMessage
import org.opira.mobile.theme.Dimens

/**
 * Configuration for the [ProfileInputField].
 *
 * @property keyboardType The type of keyboard to use for the input field.
 * @property imeAction The IME action to be performed when the user presses the action button on the keyboard.
 * @property visualTransformation The visual transformation to be applied to the input field's text (e.g., for passwords).
 * @property trailingIcon An optional composable to display as a trailing icon (e.g., password visibility toggle).
 * @property keyboardActions The keyboard actions to be performed in response to users' interaction with the keyboard.
 * @property isError Whether the input field is in an error state.
 * @property errorMessage An optional error message to display below the input field.
 */
data class ProfileInputFieldConfig(
    val keyboardType: KeyboardType = KeyboardType.Text,
    val imeAction: ImeAction = ImeAction.Next,
    val visualTransformation: VisualTransformation = VisualTransformation.None,
    val trailingIcon: @Composable (() -> Unit)? = null,
    val keyboardActions: KeyboardActions = KeyboardActions.Default,
    val isError: Boolean = false,
    val errorMessage: String? = null,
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
        visualTransformation = config.visualTransformation
    )
    if (config.errorMessage != null) {
        FieldErrorMessage(config.errorMessage)
    }
}
