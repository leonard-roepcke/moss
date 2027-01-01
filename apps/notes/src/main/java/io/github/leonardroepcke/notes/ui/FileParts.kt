package io.github.leonardroepcke.notes.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.moss.ui.Space
import io.github.leonardroepcke.notes.Desk
import io.github.leonardroepcke.notes.R
import io.github.leonardroepcke.notes.core.OpenedFile
import io.github.leonardroepcke.notes.session.FileSession
import io.github.leonardroepcke.notes.session.SaveStatus
import io.github.leonardroepcke.notes.session.Stage
import kotlinx.coroutines.launch

@Composable
fun FileScreen(
    desk: Desk,
    session: FileSession,
    hints: List<String>,
    extra: List<Choice> = emptyList(),
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val status by session.status.collectAsStateWithLifecycle()
    val stage by session.stage.collectAsStateWithLifecycle()
    var closed by remember { mutableStateOf(emptySet<String>()) }
    val context = LocalContext.current
    val copier =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(session.file.kind.mime)) { uri ->
            uri?.let { desk.export(session.file, it) }
        }
    val choices = extra + listOfNotNull(
        Choice(stringResource(R.string.share), "share") { share(context, desk, session) },
        Choice(stringResource(R.string.save_copy), "save-copy") { copier.launch(session.file.name) },
        Choice(stringResource(R.string.restore_first), "restore-first") { desk.restoreFirst(session.file) }.takeIf { status != SaveStatus.UNTOUCHED },
        Choice(stringResource(R.string.remove), "delete", danger = true) { desk.remove(session.file) }
    )
    Column(Modifier.fillMaxSize()) {
        TopBar(session.file.title, stringResource(statusText(status, session.file)), desk::back) {
            actions()
            MoreMenu(choices)
        }
        hints.filter { it !in closed }.forEach { hint -> Hint(hint) { closed = closed + hint } }
        when (val now = stage) {
            Stage.Loading -> Unit
            is Stage.Failed -> Text(
                stringResource(problemText(now.problem)),
                Modifier.padding(Space.xl),
                color = Moss.colors.ink,
                style = Moss.type.bodyLarge
            )
            else -> content()
        }
    }
}

private fun statusText(status: SaveStatus, file: OpenedFile): Int = when (status) {
    SaveStatus.UNTOUCHED -> kindName(file.kind)
    SaveStatus.SAVING -> R.string.status_saving
    SaveStatus.SAVED -> R.string.status_saved
    SaveStatus.SAVED_AS_COPY -> R.string.status_copy
    SaveStatus.FAILED -> R.string.status_failed
}

private fun share(context: Context, desk: Desk, session: FileSession) {
    session.flush()
    desk.notes.scope.launch {
        val copy = desk.files.shareCopy(session.file)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", copy)
        val intent = Intent(Intent.ACTION_SEND).setType(session.file.kind.mime).putExtra(Intent.EXTRA_STREAM, uri)
        intent.clipData = ClipData.newRawUri(session.file.name, uri)
        context.startActivity(Intent.createChooser(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }
}

@Composable
fun notShown(
    names: List<Int>
): String? = if (names.isEmpty()) null else stringResource(R.string.not_shown, names.map { stringResource(it) }.joinToString(", "))
