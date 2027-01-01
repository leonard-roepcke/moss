package io.github.leonardroepcke.cards.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.cards.R
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier.fillMaxWidth().clip(shape).background(Moss.colors.surface).border(1.dp, Moss.colors.line, shape).padding(Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.sm),
        content = content,
    )
}

@Composable
fun Action(title: Int, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, modifier, enabled) { Text(stringResource(title)) }

@Composable
fun TopRow(title: String, onBack: () -> Unit, end: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        Action(R.string.back, Modifier.testTag("back"), onClick = onBack)
        Text(title, Modifier.weight(1f).padding(end = Space.md), Moss.colors.ink, style = Moss.type.titleMedium, maxLines = 1)
        end()
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier, centered: Boolean = false) =
    Text(text, modifier, Moss.colors.muted, style = Moss.type.bodyMedium, textAlign = if (centered) TextAlign.Center else null)

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, modifier, Moss.colors.ink, style = Moss.type.titleMedium)
