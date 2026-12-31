package io.github.leonardroepcke.files.ui

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.files.core.Screen
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space

@Composable
fun AccessScreen(folders: List<Uri>, onAllow: () -> Unit, onChoose: () -> Unit, onOpen: (Screen) -> Unit, onForget: (Uri) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.lg, if (folders.isEmpty()) Alignment.CenterVertically else Alignment.Top),
    ) {
        if (folders.isEmpty()) {
            Text(stringResource(R.string.access_title), color = Moss.colors.ink, style = Moss.type.headlineMedium)
            Text(stringResource(R.string.access_text), color = Moss.colors.muted, style = Moss.type.bodyLarge)
        } else {
            Text(stringResource(R.string.your_folders), color = Moss.colors.ink, style = Moss.type.headlineMedium)
            folders.forEach { tree -> ChosenFolder(screenOf(tree), onOpen) { onForget(tree) } }
            Text(stringResource(R.string.limited_hint), color = Moss.colors.muted, style = Moss.type.bodyMedium)
        }
        Button(onAllow, Modifier.fillMaxWidth().testTag("allow")) { Text(stringResource(R.string.allow_access)) }
        TextButton(onChoose, Modifier.fillMaxWidth().testTag("choose")) {
            Text(stringResource(if (folders.isEmpty()) R.string.choose_one else R.string.add_folder))
        }
    }
}

@Composable
private fun ChosenFolder(screen: Screen.Picked, onOpen: (Screen) -> Unit, onForget: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(screen) }.testTag("chosen-${screen.name}"),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.folder), null, tint = Moss.colors.accent)
        Text(screen.name, Modifier.weight(1f), color = Moss.colors.ink, style = Moss.type.bodyLarge)
        Tool(R.drawable.close, R.string.remove_from_list, "forget-${screen.name}", onForget)
    }
}
