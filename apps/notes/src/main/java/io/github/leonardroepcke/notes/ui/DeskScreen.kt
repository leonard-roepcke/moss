package io.github.leonardroepcke.notes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leonardroepcke.moss.ui.Moss
import io.github.leonardroepcke.notes.Desk
import io.github.leonardroepcke.notes.Place
import io.github.leonardroepcke.notes.R
import io.github.leonardroepcke.notes.core.office.Problem
import io.github.leonardroepcke.notes.session.PdfSession
import io.github.leonardroepcke.notes.session.SheetSession
import io.github.leonardroepcke.notes.session.WordSession

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DeskScreen(desk: Desk) {
    val place by desk.place.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(Moss.colors.background).semantics { testTagsAsResourceId = true }) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            BackHandler(place != Place.Shelf) { desk.back() }
            when (val here = place) {
                Place.Shelf -> ShelfScreen(desk)
                Place.Opening -> OpeningScreen(desk::back)
                is Place.Writing -> key(here.id) { NoteScreen(desk, here) }
                is Place.Reading -> key(here.session) { ReadingScreen(desk, here) }
            }
            Messages(desk, Modifier.align(Alignment.BottomCenter).padding(bottom = if (place == Place.Shelf) 72.dp else 56.dp))
        }
    }
    val problem by desk.problem.collectAsStateWithLifecycle()
    problem?.let { ProblemDialog(it) { desk.problem.value = null } }
}

@Composable
private fun ReadingScreen(desk: Desk, here: Place.Reading) = when (val session = here.session) {
    is WordSession -> WordScreen(desk, session)
    is SheetSession -> SheetScreen(desk, session)
    is PdfSession -> PdfScreen(desk, session)
    else -> Unit
}

@Composable
private fun OpeningScreen(onBack: () -> Unit) = TopBar(stringResource(R.string.loading), null, onBack) { }

@Composable
private fun ProblemDialog(problem: Problem, onClose: () -> Unit) = AlertDialog(
    onClose,
    confirmButton = { TextButton(onClose, Modifier.testTag("ok")) { Text(stringResource(R.string.ok)) } },
    text = { Text(stringResource(problemText(problem)), style = Moss.type.bodyLarge) },
    containerColor = Moss.colors.surface
)

fun problemText(problem: Problem): Int = when (problem) {
    Problem.UNKNOWN_KIND -> R.string.problem_unknown
    Problem.OLD_OR_LOCKED -> R.string.problem_old
    Problem.UNREADABLE -> R.string.problem_unreadable
    Problem.TOO_LARGE -> R.string.problem_large
}

@Composable
private fun Messages(desk: Desk, modifier: Modifier) {
    val message by desk.message.collectAsStateWithLifecycle()
    val host = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(message) {
        val shown = message ?: return@LaunchedEffect
        val result = host.showSnackbar(context.getString(shown.text), shown.action?.let(context::getString), duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) shown.onAction()
        if (desk.message.value === shown) desk.message.value = null
    }
    SnackbarHost(host, modifier)
}
