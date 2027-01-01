package io.github.leonardroepcke.write.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.write.R

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier.fillMaxWidth().clip(shape).background(Moss.colors.surface).border(1.dp, Moss.colors.line, shape).padding(Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.sm),
        content = content,
    )
}

@Composable
fun Action(title: Int, tag: String, onClick: () -> Unit) =
    TextButton(onClick, Modifier.testTag(tag)) { Text(stringResource(title)) }

@Composable
fun IconAction(icon: Int, title: Int, tag: String, onClick: () -> Unit) = IconButton(onClick, Modifier.testTag(tag)) {
    Icon(painterResource(icon), stringResource(title), tint = Moss.colors.muted)
}

@Composable
fun Header(title: Int, onBack: () -> Unit, action: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(horizontal = Space.xs, vertical = Space.xs),
    verticalAlignment = Alignment.CenterVertically,
) {
    IconAction(R.drawable.ic_back, R.string.back, "back", onBack)
    Text(stringResource(title), Modifier.weight(1f).padding(start = Space.xs), color = Moss.colors.ink, style = Moss.type.titleLarge)
    action()
}

@Composable
fun <T> Choice(label: String, tag: String, options: List<Pair<T, String>>, onChoose: (T) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }, Modifier.testTag(tag)) {
        Text(label, color = Moss.colors.muted)
        Icon(painterResource(R.drawable.ic_expand), null, Modifier.padding(start = Space.xs), tint = Moss.colors.muted)
    }
    DropdownMenu(open, { open = false }, containerColor = Moss.colors.surface) {
        options.forEach { (value, title) ->
            DropdownMenuItem({ Text(title) }, {
                open = false
                onChoose(value)
            })
        }
    }
}

fun Context.openPage(address: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, address.toUri()))
    true
} catch (_: ActivityNotFoundException) {
    false
}
