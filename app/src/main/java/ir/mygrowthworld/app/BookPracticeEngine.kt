package ir.mygrowthworld.app

internal data class BookPracticeAnswerResult(
    val question: ApprovedBookQuestion,
    val submittedAnswer: String,
    val isCorrect: Boolean
)

internal data class BookPracticeSessionResult(
    val totalQuestions: Int,
    val correctAnswers: Int,
    val accuracyPercent: Int,
    val results: List<BookPracticeAnswerResult>
)

internal fun normalizeBookPracticeAnswer(value: String): String {
    val digitNormalized = value.map { character ->
        when (character) {
            in '۰'..'۹' -> ('0'.code + character.code - '۰'.code).toChar()
            in '٠'..'٩' -> ('0'.code + character.code - '٠'.code).toChar()
            'ي' -> 'ی'
            'ك' -> 'ک'
            else -> character
        }
    }.joinToString("")
    return digitNormalized
        .replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "")
        .replace(Regex("[\\s\\u200c]+"), "")
        .trim()
        .lowercase()
}

internal fun isBookPracticeAnswerCorrect(expected: String, submitted: String): Boolean {
    val normalizedExpected = normalizeBookPracticeAnswer(expected)
    val normalizedSubmitted = normalizeBookPracticeAnswer(submitted)
    return normalizedExpected.isNotEmpty() && normalizedExpected == normalizedSubmitted
}

internal fun evaluateBookPracticeSession(
    questions: List<ApprovedBookQuestion>,
    submittedAnswers: List<String>
): BookPracticeSessionResult {
    val results = questions.mapIndexed { index, question ->
        val submitted = submittedAnswers.getOrNull(index).orEmpty().trim()
        BookPracticeAnswerResult(
            question = question,
            submittedAnswer = submitted,
            isCorrect = isBookPracticeAnswerCorrect(question.answer, submitted)
        )
    }
    val correct = results.count { it.isCorrect }
    return BookPracticeSessionResult(
        totalQuestions = results.size,
        correctAnswers = correct,
        accuracyPercent = if (results.isEmpty()) 0 else (correct * 100) / results.size,
        results = results
    )
}
