package io.github.leonardroepcke.files.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.files.R
import io.github.leonardroepcke.files.core.Item
import io.github.leonardroepcke.moss.ui.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

@Composable
fun SearchScreen(model: FilesModel, under: String?, onOpen: (Item) -> Unit) {
    val table by model.library.table.collectAsStateWithLifecycle()
    val order by model.library.order.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Item>?>(null) }
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    LaunchedEffect(query, table, order.showHidden) {
        val ready = table
        val found = withContext(Dispatchers.Default) {
            if (query.isBlank()) null else ready?.search(query, under, order.showHidden) { isActive }
        }
        results = found
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(end = Space.lg, top = Space.xs, bottom = Space.sm), verticalAlignment = Alignment.CenterVertically) {
            Tool(R.drawable.back, R.string.back, "back", model::back)
            OutlinedTextField(
                query,
                { query = it },
                Modifier.fillMaxWidth().focusRequester(focus).testTag("query"),
                placeholder = { Text(stringResource(R.string.search_files)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            )
        }
        val found = results
        when {
            query.isBlank() -> Unit
            table == null -> Hint(stringResource(R.string.indexing))
            found == null -> Unit
            found.isEmpty() -> Hint(stringResource(R.string.no_results))
            else -> ItemList(model, found.size, remember(found) { { i: Int -> found[i] } }, showPlace = true, onOpen = onOpen)
        }
    }
}
