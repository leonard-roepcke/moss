package io.github.leonardroepcke.write.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.write.Phase
import io.github.leonardroepcke.write.R
import io.github.leonardroepcke.write.WriteModel
import io.github.leonardroepcke.write.WriteState
import io.github.leonardroepcke.write.core.Mode
import io.github.leonardroepcke.write.core.joined
import kotlinx.coroutines.launch

@Composable
fun QuickSheet(
    model: WriteModel,
    state: WriteState,
    connected: Boolean,
    editable: Boolean,
    onReplace: (String) -> Unit,
    onOpen: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val taps = remember { MutableInteractionSource() }
    val title = if (state.request.mode == Mode.IMPROVE) R.string.improved else R.string.translated
    Card(Modifier.clickable(taps, null) { }.testTag("sheet")) {
        Text(stringResource(title), color = Moss.colors.muted, style = Moss.type.labelMedium)
        if (!connected) Hint(stringResource(R.string.connect_first))
        ResultBody(state, model::select, model::use)
        Row(Modifier.fillMaxWidth(), Arrangement.End) {
            Action(R.string.open_in_write, "open", onOpen)
            if (state.phase is Phase.Failed) Action(R.string.try_again, "again", model::run)
            val text = state.result?.pieces?.joined()
            if (!state.fresh || text == null) return@Row
            if (editable) {
                Action(R.string.copy, "copy") { scope.launch { clipboard.copy(text) } }
                Button({ onReplace(text) }, Modifier.testTag("replace")) { Text(stringResource(R.string.replace)) }
            } else {
                Button({ scope.launch { clipboard.copy(text) } }, Modifier.testTag("copy")) { Text(stringResource(R.string.copy)) }
            }
        }
    }
}
