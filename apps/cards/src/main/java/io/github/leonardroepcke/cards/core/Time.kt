package io.github.leonardroepcke.cards.core

import java.time.LocalTime
import java.time.ZonedDateTime

fun nextReminder(now: ZonedDateTime, time: LocalTime): ZonedDateTime =
    generateSequence(now.toLocalDate()) { it.plusDays(1) }.map { it.atTime(time).atZone(now.zone) }.first { it.isAfter(now) }

fun repositoryName(typed: String): String? {
    val parts = typed.trim().removeSuffix("/").removeSuffix(".git").replace("git@github.com:", "").substringAfter("github.com/").split("/")
    val valid = Regex("[A-Za-z0-9._-]+")
    return parts.takeIf { it.size == 2 && it.all(valid::matches) }?.joinToString("/")
}
