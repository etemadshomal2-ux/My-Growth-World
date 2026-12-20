package ir.mygrowthworld.app

import java.util.Base64

internal data class MistakeRecord(
    val lessonTitle: String,
    val questionPrompt: String,
    val wrongAttempts: Int,
    val lastWrongAt: Long
)

internal data class QuestionOutcome(
    val questionPrompt: String,
    val isCorrect: Boolean
)

internal const val MAX_MISTAKE_RECORDS = 200
private const val MAX_MISTAKE_LESSON_TITLE_LENGTH = 80
private const val MAX_MISTAKE_PROMPT_LENGTH = 500
private const val MAX_MISTAKE_ATTEMPTS = 1_000_000

private fun isValidMistakeRecord(record: MistakeRecord): Boolean =
    record.lessonTitle.isNotBlank() &&
        record.lessonTitle.length <= MAX_MISTAKE_LESSON_TITLE_LENGTH &&
        record.questionPrompt.isNotBlank() &&
        record.questionPrompt.length <= MAX_MISTAKE_PROMPT_LENGTH &&
        record.wrongAttempts in 1..MAX_MISTAKE_ATTEMPTS &&
        record.lastWrongAt >= 0L

internal fun parseMistakeRecords(serialized: String): List<MistakeRecord> =
    serialized.lineSequence()
        .take(MAX_MISTAKE_RECORDS * 2)
        .mapNotNull { line ->
            val parts = line.split('|', limit = 4)
            if (parts.size != 4) return@mapNotNull null
            val lessonTitle = runCatching {
                String(Base64.getUrlDecoder().decode(parts[0]), Charsets.UTF_8)
            }.getOrNull() ?: return@mapNotNull null
            val questionPrompt = runCatching {
                String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            }.getOrNull() ?: return@mapNotNull null
            val wrongAttempts = parts[2].toIntOrNull() ?: return@mapNotNull null
            val lastWrongAt = parts[3].toLongOrNull() ?: return@mapNotNull null
            MistakeRecord(lessonTitle, questionPrompt, wrongAttempts, lastWrongAt)
                .takeIf(::isValidMistakeRecord)
        }
        .distinctBy { it.lessonTitle to it.questionPrompt }
        .sortedByDescending { it.lastWrongAt }
        .take(MAX_MISTAKE_RECORDS)
        .toList()

internal fun serializeMistakeRecords(records: List<MistakeRecord>): String =
    records.asSequence()
        .filter(::isValidMistakeRecord)
        .distinctBy { it.lessonTitle to it.questionPrompt }
        .sortedByDescending { it.lastWrongAt }
        .take(MAX_MISTAKE_RECORDS)
        .joinToString("\n") { record ->
            val encodedLesson = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(record.lessonTitle.toByteArray(Charsets.UTF_8))
            val encodedPrompt = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(record.questionPrompt.toByteArray(Charsets.UTF_8))
            encodedLesson + "|" + encodedPrompt + "|" +
                record.wrongAttempts.coerceAtMost(MAX_MISTAKE_ATTEMPTS) + "|" + record.lastWrongAt
        }

internal fun applyQuestionOutcomes(
    records: List<MistakeRecord>,
    lessonTitle: String,
    outcomes: List<QuestionOutcome>,
    timestamp: Long
): List<MistakeRecord> {
    if (lessonTitle.isBlank() || lessonTitle.length > MAX_MISTAKE_LESSON_TITLE_LENGTH || timestamp < 0L) {
        return records.filter(::isValidMistakeRecord)
            .distinctBy { it.lessonTitle to it.questionPrompt }
            .sortedByDescending { it.lastWrongAt }
            .take(MAX_MISTAKE_RECORDS)
    }

    val updated = records.filter(::isValidMistakeRecord)
        .distinctBy { it.lessonTitle to it.questionPrompt }
        .take(MAX_MISTAKE_RECORDS)
        .toMutableList()

    outcomes.take(100).forEach { outcome ->
        val prompt = outcome.questionPrompt
        if (prompt.isBlank() || prompt.length > MAX_MISTAKE_PROMPT_LENGTH) return@forEach
        val existingIndex = updated.indexOfFirst {
            it.lessonTitle == lessonTitle && it.questionPrompt == prompt
        }
        if (outcome.isCorrect) {
            if (existingIndex >= 0) updated.removeAt(existingIndex)
        } else {
            val previousAttempts = if (existingIndex >= 0) updated[existingIndex].wrongAttempts else 0
            val record = MistakeRecord(
                lessonTitle = lessonTitle,
                questionPrompt = prompt,
                wrongAttempts = (previousAttempts + 1).coerceAtMost(MAX_MISTAKE_ATTEMPTS),
                lastWrongAt = timestamp
            )
            if (existingIndex >= 0) updated[existingIndex] = record
            else if (updated.size < MAX_MISTAKE_RECORDS) updated += record
        }
    }

    return updated.sortedByDescending { it.lastWrongAt }.take(MAX_MISTAKE_RECORDS)
}


internal data class MistakeLessonSummary(
    val lessonTitle: String,
    val questionCount: Int,
    val wrongAttempts: Int
)

internal fun summarizeMistakesByLesson(records: List<MistakeRecord>): List<MistakeLessonSummary> =
    records.groupBy { it.lessonTitle }
        .map { (lessonTitle, entries) ->
            MistakeLessonSummary(
                lessonTitle = lessonTitle,
                questionCount = entries.size,
                wrongAttempts = entries.sumOf { it.wrongAttempts }
            )
        }
        .sortedWith(compareByDescending<MistakeLessonSummary> { it.wrongAttempts }
            .thenByDescending { it.questionCount }
            .thenBy { it.lessonTitle })

internal fun mostFrequentMistakes(records: List<MistakeRecord>, limit: Int = 5): List<MistakeRecord> {
    require(limit >= 0) { "limit must not be negative" }
    return records.sortedWith(
        compareByDescending<MistakeRecord> { it.wrongAttempts }
            .thenByDescending { it.lastWrongAt }
            .thenBy { it.lessonTitle }
            .thenBy { it.questionPrompt }
    ).take(limit)
}
