package ir.mygrowthworld.app

/**
 * Orders a lesson's existing questions using the child's recorded mistakes.
 * Questions with more wrong attempts appear first; ties use the most recent
 * mistake. Questions without a mistake keep their original relative order.
 * This is a deterministic practice aid, not a validated psychometric level test.
 */
internal fun prioritizePracticeQuestions(
    questions: List<QuizQuestion>,
    mistakes: List<MistakeRecord>
): List<QuizQuestion> {
    if (questions.size < 2 || mistakes.isEmpty()) return questions
    val history = mistakes.associate { it.questionPrompt to it }
    return questions.withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<QuizQuestion>> {
                history[it.value.prompt]?.wrongAttempts ?: 0
            }.thenByDescending {
                history[it.value.prompt]?.lastWrongAt ?: Long.MIN_VALUE
            }.thenBy { it.index }
        )
        .map { it.value }
}
