package ir.mygrowthworld.app

import java.util.Base64

internal data class ApprovedBookQuestion(
    val sourcePage: Int,
    val sourceSentence: String,
    val prompt: String,
    val answer: String
)

internal const val MAX_APPROVED_BOOK_QUESTIONS = 300

internal fun parseApprovedBookQuestions(serialized: String): List<ApprovedBookQuestion> =
    serialized.lineSequence().take(MAX_APPROVED_BOOK_QUESTIONS).mapNotNull { line ->
        val parts = line.split('|', limit = 4)
        if (parts.size != 4) return@mapNotNull null
        val page = parts[0].toIntOrNull() ?: return@mapNotNull null
        if (page < 1) return@mapNotNull null
        val decoded = parts.drop(1).map { encoded ->
            runCatching { String(Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8) }.getOrNull()
        }
        if (decoded.any { it == null }) return@mapNotNull null
        val sentence = decoded[0]!!.trim()
        val prompt = decoded[1]!!.trim()
        val answer = decoded[2]!!.trim()
        if (sentence.length !in 40..260 || prompt.length !in 40..260 || answer.length !in 1..60) return@mapNotNull null
        if (!prompt.contains("…………") || !sentence.contains(answer)) return@mapNotNull null
        ApprovedBookQuestion(page, sentence, prompt, answer)
    }.distinctBy { normalizeApprovedQuestionPrompt(it.prompt) }.toList()

internal fun normalizeApprovedQuestionPrompt(prompt: String): String =
    prompt.replace(Regex("\\s+"), " ").trim().lowercase()

internal fun upsertApprovedBookQuestion(
    current: List<ApprovedBookQuestion>,
    candidate: ApprovedBookQuestion
): List<ApprovedBookQuestion> {
    val normalized = candidate.copy(
        sourceSentence = candidate.sourceSentence.trim(),
        prompt = candidate.prompt.trim(),
        answer = candidate.answer.trim()
    )
    if (normalized.sourcePage < 1 || normalized.sourceSentence.length !in 40..260 ||
        normalized.prompt.length !in 40..260 || normalized.answer.length !in 1..60 ||
        !normalized.prompt.contains("…………") || !normalized.sourceSentence.contains(normalized.answer)
    ) return current
    if (current.any { normalizeApprovedQuestionPrompt(it.prompt) == normalizeApprovedQuestionPrompt(normalized.prompt) }) return current
    if (current.size >= MAX_APPROVED_BOOK_QUESTIONS) return current
    return current + normalized
}

internal fun removeApprovedBookQuestion(
    current: List<ApprovedBookQuestion>,
    prompt: String
): List<ApprovedBookQuestion> {
    val target = normalizeApprovedQuestionPrompt(prompt)
    return current.filterNot { normalizeApprovedQuestionPrompt(it.prompt) == target }
}

internal fun serializeApprovedBookQuestions(items: List<ApprovedBookQuestion>): String =
    items.asSequence()
        .fold(emptyList<ApprovedBookQuestion>()) { acc, item -> upsertApprovedBookQuestion(acc, item) }
        .take(MAX_APPROVED_BOOK_QUESTIONS)
        .joinToString("\n") { item ->
            val fields = listOf(item.sourceSentence, item.prompt, item.answer).map {
                Base64.getUrlEncoder().withoutPadding().encodeToString(it.toByteArray(Charsets.UTF_8))
            }
            (listOf(item.sourcePage.toString()) + fields).joinToString("|")
        }
