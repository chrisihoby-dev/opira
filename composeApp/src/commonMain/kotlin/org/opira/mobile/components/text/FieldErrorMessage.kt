package org.opira.mobile.components.text

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.opira.mobile.theme.Dimens

/**
 * A reusable component to display a validation error message below a form field.
 * It maintains a constant height even when there is no error to prevent layout jumps.
 */
@Composable
fun FieldErrorMessage(
    errorMessage: String?,
    modifier: Modifier = Modifier
) {
    Spacer(Modifier.height(Dimens.xs))
    if (!errorMessage.isNullOrBlank()) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
                .padding(horizontal = Dimens.sm, vertical = Dimens.xs)
        ) {
            Text(
                text = "•",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(end = Dimens.xs)
            )
            Text(
                text = errorMessage,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    } else {
        Text(
            text = "",
            style = MaterialTheme.typography.bodyMedium,
            modifier = modifier
        )
    }
}
