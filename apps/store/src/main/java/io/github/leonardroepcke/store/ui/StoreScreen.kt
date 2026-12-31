package io.github.leonardroepcke.store.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.store.R
import io.github.leonardroepcke.store.core.Entry
import io.github.leonardroepcke.store.core.Work
import io.github.leonardroepcke.store.core.sorted

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StoreScreen(
    entries: List<Entry>,
    offline: Boolean,
    onInstall: (List<Entry>) -> Unit,
    onOpen: (Entry) -> Unit,
    onUninstall: (Entry) -> Unit,
    onRefresh: () -> Unit,
) {
    val updates = entries.filter { it.updatable && !it.busy }
    LazyColumn(
        Modifier.fillMaxSize().background(Moss.colors.background).safeDrawingPadding().semantics { testTagsAsResourceId = true },
        contentPadding = PaddingValues(Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.your_apps), Modifier.weight(1f), color = Moss.colors.ink, style = Moss.type.headlineLarge)
                TextButton(onRefresh) { Text(stringResource(R.string.refresh)) }
            }
        }
        if (offline) item(key = "offline") { Text(stringResource(R.string.offline), color = Moss.colors.muted, style = Moss.type.bodyMedium) }
        if (updates.isNotEmpty()) item(key = "all") {
            Button({ onInstall(updates) }, Modifier.fillMaxWidth().testTag("update-all")) {
                Text(stringResource(R.string.update_all, updates.size))
            }
        }
        items(sorted(entries), key = { it.listing.packageName }) { entry ->
            AppCard(entry, { onInstall(listOf(entry)) }, { onOpen(entry) }, { onUninstall(entry) })
        }
    }
}

@Composable
private fun versionText(entry: Entry): String {
    val release = entry.release
    val installed = entry.installed
    return when {
        installed != null && entry.updatable && release != null -> stringResource(R.string.version_change, installed, release.version)
        installed != null -> stringResource(R.string.version_installed, installed)
        release != null -> stringResource(R.string.version_available, release.version, release.bytes / 1_000_000f)
        else -> stringResource(R.string.not_released)
    }
}

@Composable
private fun AppCard(entry: Entry, onInstall: () -> Unit, onOpen: () -> Unit, onUninstall: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    val name = entry.listing.name
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Moss.colors.surface).border(1.dp, Moss.colors.line, shape)
            .padding(Space.lg).testTag("app-$name"),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Text(name, color = Moss.colors.ink, style = Moss.type.titleLarge)
        Text(entry.listing.summary, color = Moss.colors.ink, style = Moss.type.bodyMedium)
        Text(versionText(entry), color = Moss.colors.muted, style = Moss.type.bodySmall)
        when (val work = entry.work) {
            is Work.Loading -> LinearProgressIndicator({ work.part }, Modifier.fillMaxWidth().padding(vertical = Space.md))
            Work.Installing -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = Space.md))
            is Work.Failed -> Text(work.reason, color = Moss.colors.danger, style = Moss.type.bodySmall)
            null -> Unit
        }
        if (!entry.busy) Row(Modifier.padding(top = Space.sm), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            if (entry.updatable) Button(onInstall, Modifier.testTag("update-$name")) { Text(stringResource(R.string.update)) }
            if (entry.installed == null && entry.release != null) {
                Button(onInstall, Modifier.testTag("install-$name")) { Text(stringResource(R.string.install)) }
            }
            if (entry.installed != null) {
                OutlinedButton(onOpen, Modifier.testTag("open-$name")) { Text(stringResource(R.string.open)) }
                TextButton(onUninstall, Modifier.testTag("uninstall-$name")) { Text(stringResource(R.string.uninstall)) }
            }
        }
    }
}
