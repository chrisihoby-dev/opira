package org.opira.mobile.components.banners

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import compose.icons.FeatherIcons
import compose.icons.feathericons.Search
import org.opira.book.domain.model.book.model.FacetBucket
import org.opira.mobile.theme.Dimens
import org.opira.mobile.theme.bannerContentColor
import org.opira.mobile.theme.bannerGradient
import org.opira.mobile.theme.bannerLineColor
import org.opira.mobile.theme.bannerShadeColor

private const val BANNER_CORNER_RADIUS_DP = 20
private const val FIELD_CORNER_RADIUS_DP = 16
private const val FIELD_HEIGHT_DP = 52
private const val BORDER_DP = 1
private const val SUBJECT_HEIGHT_DP = 48
private const val SUBJECT_PILL_HEIGHT_DP = 40
private const val PLACEHOLDER_PILLS = 4
private const val PLACEHOLDER_PILL_WIDTH_DP = 104

/**
 * The top of the home screen: one sentence, the way into the search, and the [subjects] with the most books.
 * Nothing is typed here: the field opens the search screen, ready to type. While the books load, empty pills keep the
 * place of the subjects, so that the page does not move when they arrive.
 */
@Composable
fun WelcomeBanner(
    subjects: List<FacetBucket>,
    isLoading: Boolean,
    onSearch: () -> Unit,
    onSubject: (FacetBucket) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(BANNER_CORNER_RADIUS_DP.dp))
            .background(MaterialTheme.bannerGradient)
            .padding(vertical = Dimens.md),
    ) {
        Column(modifier = Modifier.padding(horizontal = Dimens.md)) {
            Text(
                text = "Find your next book",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.bannerContentColor,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(Dimens.xxs))
            Text(
                text = "Search by title, author or ISBN, and download the books that have a free edition.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.bannerContentColor,
            )
            Spacer(Modifier.height(Dimens.md))
            SearchEntry(onSearch)
        }
        if (subjects.isNotEmpty() || isLoading) {
            Spacer(Modifier.height(Dimens.sm))
            Text(
                text = "Subjects",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.bannerContentColor,
                modifier = Modifier.padding(horizontal = Dimens.md),
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
                contentPadding = PaddingValues(horizontal = Dimens.md),
            ) {
                items(items = subjects, key = { it.value }) { subject ->
                    SubjectPill(subject) { onSubject(subject) }
                }
                if (isLoading) items(PLACEHOLDER_PILLS) { PillPlaceholder() }
            }
        }
    }
}

@Composable
private fun SearchEntry(onClick: () -> Unit) {
    val shape = RoundedCornerShape(FIELD_CORNER_RADIUS_DP.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = FIELD_HEIGHT_DP.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(BORDER_DP.dp, MaterialTheme.colorScheme.outline, shape)
            .clickable(onClickLabel = "Search the catalog", role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimens.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
    ) {
        Icon(
            imageVector = FeatherIcons.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(Dimens.iconSizeSmall),
        )
        Text(
            text = "Title, author or ISBN",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PillPlaceholder() {
    Spacer(
        modifier = Modifier
            .padding(vertical = Dimens.xxs)
            .size(PLACEHOLDER_PILL_WIDTH_DP.dp, SUBJECT_PILL_HEIGHT_DP.dp)
            .clip(CircleShape)
            .background(MaterialTheme.bannerShadeColor)
            .border(BORDER_DP.dp, MaterialTheme.bannerLineColor, CircleShape),
    )
}

/** The pill is 40 dp tall as drawn, in a touch target of 48. */
@Composable
private fun SubjectPill(subject: FacetBucket, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = SUBJECT_HEIGHT_DP.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${subject.label}, ${subject.count} books" },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = SUBJECT_PILL_HEIGHT_DP.dp)
                .clip(CircleShape)
                .background(MaterialTheme.bannerShadeColor)
                .border(BORDER_DP.dp, MaterialTheme.bannerLineColor, CircleShape)
                .padding(horizontal = Dimens.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
        ) {
            Text(
                text = subject.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.bannerContentColor,
            )
            Text(
                text = subject.count.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.bannerContentColor,
            )
        }
    }
}
