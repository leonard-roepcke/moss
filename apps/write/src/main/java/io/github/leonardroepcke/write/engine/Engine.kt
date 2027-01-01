package io.github.leonardroepcke.write.engine

import io.github.leonardroepcke.write.core.Answer
import io.github.leonardroepcke.write.core.Problem
import io.github.leonardroepcke.write.core.Quota
import io.github.leonardroepcke.write.core.Request
import kotlinx.coroutines.flow.Flow
import java.io.IOException

sealed interface Progress {
    data class Partial(val text: String) : Progress

    data class Done(val answer: Answer) : Progress

    data class Limits(val quota: Quota) : Progress
}

class EngineException(val problem: Problem) : IOException(problem.toString())

interface Engine {
    val id: String
    val keyName: String

    fun run(request: Request, key: String): Flow<Progress>

    suspend fun check(key: String)
}
