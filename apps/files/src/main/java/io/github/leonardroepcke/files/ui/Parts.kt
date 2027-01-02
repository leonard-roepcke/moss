package io.github.leonardroepcke.files.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Radius
import io.github.leonardroepcke.moss.ui.Space

class MenuEntry(val title: String, val tag: String, val checked: Boolean = false, val onClick: () -> Unit)

@Composable
fun Bar(title: String, onBack: (() -> Unit)?, closes: Boolean = false, actions: @Composable RowScope.() -> Unit = {}) {
    val start = if (onBack == null) Space.lg else Space.xs
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = start, end = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Tool(if (closes) R.drawable.close else R.drawable.back, if (closes) R.string.close else R.string.back, "back", onBack)
        }
        Text(
            title,
            Modifier.weight(1f),
            color = Moss.colors.ink,
            style = if (onBack == null) Moss.type.headlineMedium else Moss.type.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
fun Tool(icon: Int, title: Int, tag: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.testTag(tag)) { Icon(painterResource(icon), stringResource(title), tint = Moss.colors.ink) }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MoreMenu(entries: List<MenuEntry>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Tool(R.drawable.more, R.string.more, "more") { open = true }
        DropdownMenu(open, { open = false }, Modifier.semantics { testTagsAsResourceId = true }, containerColor = Moss.colors.surface) {
            entries.forEach { entry ->
                DropdownMenuItem(
                    { Text(entry.title) },
                    {
                        open = false
                        entry.onClick()
                    },
                    Modifier.testTag(entry.tag),
                    trailingIcon = { if (entry.checked) Icon(painterResource(R.drawable.check), null, Modifier.size(18.dp), Moss.colors.accent) },
                )
            }
        }
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(Space.xxl), contentAlignment = Alignment.Center) {
        Text(text, color = Moss.colors.muted, style = Moss.type.bodyLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(start = Space.lg, top = Space.xl, bottom = Space.sm), color = Moss.colors.muted, style = Moss.type.titleSmall)
}

@Composable
fun ToolWithName(icon: Int, title: Int, tag: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(Radius.sm)).clickable(onClick = onClick).testTag(tag).padding(horizontal = Space.md, vertical = Space.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Icon(painterResource(icon), null, tint = Moss.colors.ink)
        Text(stringResource(title), color = Moss.colors.ink, style = Moss.type.labelMedium)
    }
}

@Composable
fun BottomPanel(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Moss.colors.surface).padding(horizontal = Space.lg, vertical = Space.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
