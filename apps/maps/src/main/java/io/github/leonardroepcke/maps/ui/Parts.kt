package io.github.leonardroepcke.maps.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.maps.R
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Radius
import io.github.leonardroepcke.moss.ui.Space

@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.exposeTags(): Modifier = semantics { testTagsAsResourceId = true }

@Composable
fun Panel(modifier: Modifier = Modifier, color: Color = Moss.colors.surface, content: @Composable () -> Unit) {
    Surface(modifier, RoundedCornerShape(Radius.lg), color, contentColor = Moss.colors.ink, shadowElevation = Space.xs, content = content)
}

@Composable
fun IconAction(icon: ImageVector, @StringRes label: Int, modifier: Modifier = Modifier, color: Color = Moss.colors.ink, onClick: () -> Unit) {
    IconButton(onClick, modifier.size(48.dp)) { Icon(icon, stringResource(label), tint = color) }
}

@Composable
fun Action(@StringRes label: Int, modifier: Modifier = Modifier, color: Color = Moss.colors.accent, onClick: () -> Unit) {
    TextButton(onClick, modifier) { Text(stringResource(label), color = color, style = Moss.type.labelLarge) }
}

@Composable
fun Heading(@StringRes text: Int, modifier: Modifier = Modifier) {
    Text(stringResource(text), modifier.padding(top = Space.lg, bottom = Space.xs), color = Moss.colors.muted, style = Moss.type.titleSmall)
}

@Composable
fun Entry(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    end: @Composable RowScope.() -> Unit = {},
) {
    val click = if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)
    Row(
        modifier.fillMaxWidth().then(click).heightIn(min = 56.dp).padding(vertical = Space.sm),
        Arrangement.spacedBy(Space.sm),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Moss.colors.ink, style = Moss.type.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(
                detail,
                color = Moss.colors.muted,
                style = Moss.type.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        end()
    }
}

@Composable
fun TopLine(@StringRes title: Int, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconAction(Icons.back, R.string.back, Modifier.testTag("back"), onClick = onBack)
        Text(stringResource(title), color = Moss.colors.ink, style = Moss.type.titleLarge)
    }
}
