package org.opira.mobile.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import coil3.compose.AsyncImage
import org.opira.mobile.components.cards.LocalStackUrl
import org.opira.mobile.presentation.pictureAddress

/**
 * A user's picture in a circle. The first letter of [name] stands there until the picture is loaded, and stays when
 * there is none or when it cannot be loaded, so the circle is never empty.
 *
 * @param picture the saved address of the picture, or the bytes of one just chosen
 * @param description what a screen reader says; `null` when the name is read next to the picture
 */
@Composable
fun UserAvatar(
    picture: Any?,
    name: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    initialStyle: TextStyle = MaterialTheme.typography.labelSmall,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    val source = if (picture is String) pictureAddress(picture, LocalStackUrl.current) else picture
    var isShown by remember(source) { mutableStateOf(false) }

    Box(modifier = modifier.clip(CircleShape).background(containerColor), contentAlignment = Alignment.Center) {
        if (!isShown) {
            Text(
                text = name.trim().take(1).uppercase(),
                style = initialStyle,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
        if (source != null) {
            AsyncImage(
                model = source,
                contentDescription = description,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onSuccess = { isShown = true },
            )
        }
    }
}
