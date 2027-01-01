package io.github.leonardroepcke.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.notes.R

@Composable
fun IconAction(
    icon: Int,
    label: String,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    PressArea(label, tag, modifier, enabled, selected, onClick) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = tint(enabled, selected))
    }
}

@Composable
fun LetterAction(letter: String, style: TextStyle, label: String, tag: String, selected: Boolean = false, onClick: () -> Unit) {
    PressArea(label, tag, Modifier, true, selected, onClick) { Text(letter, color = tint(true, selected), style = style) }
}

@Composable
private fun tint(enabled: Boolean, selected: Boolean): Color = when {
    !enabled -> Moss.colors.line
    selected -> Moss.colors.accent
    else -> Moss.colors.ink
}

@Composable
private fun PressArea(
    label: String,
    tag: String,
    modifier: Modifier,
    enabled: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier.clip(MaterialTheme.shapes.small)
            .background(if (selected) Moss.colors.accentSoft else Color.Transparent)
            .clickable(enabled, role = Role.Button, onClick = onClick)
            .testTag(tag)
            .semantics { contentDescription = label }
            .size(44.dp),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
fun TopBar(title: String, subtitle: String?, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.xs).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(R.drawable.ic_back, stringResource(R.string.back), "back", onClick = onBack)
        Column(Modifier.weight(1f).padding(horizontal = Space.xs)) {
            if (title.isNotEmpty()) {
                Text(
                    title,
                    color = Moss.colors.ink,
                    style = Moss.type.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (subtitle != null) {
                Text(
                    subtitle,
                    Modifier.testTag("status"),
                    color = Moss.colors.muted,
                    style = Moss.type.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        actions()
    }
}

@Composable
fun ToolBar(content: @Composable RowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Moss.colors.surface)) {
        HorizontalDivider(color = Moss.colors.line)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.sm, vertical = Space.xs),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

class Choice(val title: String, val tag: String, val danger: Boolean = false, val onClick: () -> Unit)

@Composable
fun MoreMenu(choices: List<Choice>) {
    var open by remember { mutableStateOf(false) }
    if (choices.isEmpty()) return
    Box {
        IconAction(R.drawable.ic_more, stringResource(R.string.more), "more") { open = true }
        ChoiceMenu(open, choices) { open = false }
    }
}

@Composable
fun ChoiceMenu(open: Boolean, choices: List<Choice>, onClose: () -> Unit) {
    DropdownMenu(open, onClose, containerColor = Moss.colors.surface, shape = MaterialTheme.shapes.medium) {
        choices.forEach { choice ->
            DropdownMenuItem(
                text = { Text(choice.title, color = if (choice.danger) Moss.colors.danger else Moss.colors.ink, style = Moss.type.bodyMedium) },
                onClick = {
                    onClose()
                    choice.onClick()
                },
                modifier = Modifier.testTag(choice.tag)
            )
        }
    }
}

@Composable
fun Hint(text: String, onClose: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.xs).clip(MaterialTheme.shapes.small).background(
            Moss.colors.surfaceMuted
        )
            .padding(start = Space.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, Modifier.weight(1f).padding(vertical = Space.sm).testTag("hint"), color = Moss.colors.muted, style = Moss.type.bodySmall)
        if (onClose !=
            null
        ) {
            IconAction(R.drawable.ic_close, stringResource(R.string.close), "close-hint", onClick = onClose)
        } else {
            Box(Modifier.defaultMinSize(Space.md))
        }
    }
}
