package io.github.leonardroepcke.write

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.leonardroepcke.write.core.Answer
import io.github.leonardroepcke.write.core.Entry
import io.github.leonardroepcke.write.core.MAX_CHARS
import io.github.leonardroepcke.write.core.Mode
import io.github.leonardroepcke.write.core.Piece
import io.github.leonardroepcke.write.core.Problem
import io.github.leonardroepcke.write.core.Request
import io.github.leonardroepcke.write.core.Target
import io.github.leonardroepcke.write.core.Tone
import io.github.leonardroepcke.write.core.checksByItself
import io.github.leonardroepcke.write.core.choose
import io.github.leonardroepcke.write.core.pauseBeforeCheck
import io.github.leonardroepcke.write.core.pieces
import io.github.leonardroepcke.write.data.named
import io.github.leonardroepcke.write.engine.EngineException
import io.github.leonardroepcke.write.engine.Progress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Phase {
    data object Idle : Phase

    data class Running(val partial: String) : Phase

    data class Waiting(val seconds: Int) : Phase

    data class Failed(val problem: Problem) : Phase
}

data class Result(val request: Request, val pieces: List<Piece>, val doubtful: Boolean)

data class WriteState(
    val request: Request,
    val phase: Phase = Phase.Idle,
    val result: Result? = null,
    val selected: Int? = null,
    val replaced: String? = null,
) {
    val fresh: Boolean get() = result != null && result.request == request.normalised()
}

class WriteModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val repository = app.repository
    private val current = MutableStateFlow(WriteState(startRequest()))
    private var work: Job? = null

    val state: StateFlow<WriteState> = current.asStateFlow()

    fun type(text: String) {
        if (text == current.value.request.text) return
        change { it.copy(text = text) }
        current.update { it.copy(replaced = null) }
        repository.warmUp()
        plan(byItself = true)
    }

    fun fill(text: String, mode: Mode, runNow: Boolean) {
        val before = current.value.request.text
        change { it.copy(text = text, mode = mode) }
        current.update { it.copy(replaced = before.takeIf { old -> old.isNotBlank() && old != text }) }
        if (runNow) run() else plan(byItself = false)
    }

    fun clear() = fill("", current.value.request.mode, runNow = false)

    fun restore() {
        val text = current.value.replaced ?: return
        fill(text, current.value.request.mode, runNow = false)
        current.update { it.copy(replaced = null) }
    }

    fun setMode(mode: Mode) = choose { it.copy(mode = mode) }

    fun setTone(tone: Tone) {
        repository.change { it.copy(tone = tone) }
        choose { it.copy(tone = tone) }
    }

    fun setTarget(target: Target) {
        repository.change { it.copy(target = target) }
        choose { it.copy(target = target) }
    }

    fun open(entry: Entry) {
        change { entry.request }
        show(entry.request, entry.answer)
    }

    fun select(index: Int?) = current.update { it.copy(selected = if (it.selected == index) null else index) }

    fun use(index: Int, wording: String) = current.update {
        it.copy(result = it.result?.copy(pieces = it.result.pieces.choose(index, wording)), selected = null)
    }

    fun accept(text: String) {
        val before = current.value.request.text
        change { it.copy(text = text) }
        current.update { it.copy(result = null, replaced = before) }
    }

    fun run() {
        work?.cancel()
        val request = current.value.request.normalised()
        if (request.text.isBlank()) return
        if (request.text.length > MAX_CHARS) return fail(Problem.TooLong)
        work = viewModelScope.launch { showKnown(request) || ask(request) }
    }

    private fun choose(update: (Request) -> Request) {
        val explicit = current.value.run { fresh || phase != Phase.Idle }
        change(update)
        if (explicit) run() else plan(byItself = false)
    }

    private fun change(update: (Request) -> Request) {
        work?.cancel()
        current.update { it.copy(request = update(it.request), phase = Phase.Idle, selected = null) }
        val request = current.value.request
        saved["text"] = request.text
        saved["mode"] = request.mode.name
    }

    private fun plan(byItself: Boolean) {
        val request = current.value.request.normalised()
        if (request.text.isBlank()) return current.update { it.copy(result = null) }
        work = viewModelScope.launch {
            if (showKnown(request) || !byItself) return@launch
            delay(pauseBeforeCheck(request.text))
            val quota = repository.quotas.value[repository.engine().id]?.at(System.currentTimeMillis())
            if (checksByItself(request.text, quota)) ask(request)
        }
    }

    private suspend fun showKnown(request: Request): Boolean {
        val answer = repository.known(request) ?: return false
        reveal(request, answer)
        return true
    }

    private suspend fun ask(request: Request): Boolean {
        repository.keyLoaded.join()
        val key = repository.key.value ?: return false
        repeat(ATTEMPTS) { attempt ->
            val problem = attempt(request, key) ?: return true
            if (problem !is Problem.ShortLimit || problem.seconds > MAX_WAIT_SECONDS || attempt == ATTEMPTS - 1) {
                fail(problem)
                return false
            }
            for (left in problem.seconds downTo 1) {
                current.update { it.copy(phase = Phase.Waiting(left)) }
                delay(1000)
            }
        }
        return false
    }

    private suspend fun attempt(request: Request, key: String): Problem? = try {
        current.update { it.copy(phase = Phase.Running("")) }
        repository.ask(request, key).collect { progress ->
            when (progress) {
                is Progress.Partial -> current.update { it.copy(phase = Phase.Running(progress.text)) }
                is Progress.Done -> reveal(request, progress.answer)
                is Progress.Limits -> Unit
            }
        }
        null
    } catch (error: EngineException) {
        error.problem
    }

    private fun show(request: Request, answer: Answer) {
        work = viewModelScope.launch { reveal(request.normalised(), answer) }
    }

    private suspend fun reveal(request: Request, answer: Answer) {
        val found = withContext(Dispatchers.Default) {
            if (request.mode == Mode.IMPROVE) pieces(request.text, answer) else listOf(Piece.Same(answer.text))
        }
        current.update { it.copy(phase = Phase.Idle, result = Result(request, found, answer.doubtful), selected = null) }
    }

    private fun fail(problem: Problem) = current.update { it.copy(phase = Phase.Failed(problem)) }

    private fun startRequest(): Request {
        val settings = repository.settings.value
        return Request(saved["text"] ?: "", named(saved["mode"], Mode.IMPROVE), settings.tone, settings.target)
    }

    private companion object {
        const val ATTEMPTS = 3
        const val MAX_WAIT_SECONDS = 30
    }
}
