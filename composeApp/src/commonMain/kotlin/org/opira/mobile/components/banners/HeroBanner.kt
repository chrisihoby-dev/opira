package org.opira.mobile.components.banners

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import opira.composeapp.generated.resources.OJZ2LC0
import opira.composeapp.generated.resources.Res
import org.jetbrains.compose.resources.painterResource
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.heroMeshGradient

private const val HERO_CORNER_RADIUS_DP = 24
private const val HERO_BORDER_DP = 1
private const val HERO_BORDER_ALPHA = 0.28f
private const val HERO_SUBTITLE_ALPHA = 0.88f
private const val PILL_BG_ALPHA = 0.2f
private const val HERO_IMAGE_SIZE_DP = 124
private const val HERO_IMAGE_RADIUS_DP = 16
private const val HERO_IMAGE_ELEVATION_DP = 8

@Composable
fun HeroBanner() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HERO_CORNER_RADIUS_DP.dp))
            .background(MaterialTheme.heroMeshGradient)
            .border(
                HERO_BORDER_DP.dp,
                Color.White.copy(alpha = HERO_BORDER_ALPHA),
                RoundedCornerShape(HERO_CORNER_RADIUS_DP.dp),
            )
            .padding(Dimens.lg)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(Color.White.copy(alpha = PILL_BG_ALPHA))
                        .padding(horizontal = Dimens.xs, vertical = Dimens.xxs)
                ) {
                    Text(
                        text = "OPIRA DIGITAL CATALOG",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
                Spacer(Modifier.size(Dimens.xs))
                Text(
                    text = "Discover your next great read",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Spacer(Modifier.size(Dimens.xs))
                Text(
                    text = "Browse curated collections, download public-domain editions, and explore books seamlessly.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = HERO_SUBTITLE_ALPHA),
                )
            }
            Spacer(Modifier.width(Dimens.md))
            Card(
                modifier = Modifier.size(HERO_IMAGE_SIZE_DP.dp),
                shape = RoundedCornerShape(HERO_IMAGE_RADIUS_DP.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = HERO_IMAGE_ELEVATION_DP.dp),
            ) {
                Image(
                    painter = painterResource(Res.drawable.OJZ2LC0),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}
