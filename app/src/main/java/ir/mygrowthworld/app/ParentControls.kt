package ir.mygrowthworld.app

internal const val PRACTICE_MODE_GUIDED = "آموزشی"
internal const val PRACTICE_MODE_STANDARD = "استاندارد"
internal const val PRACTICE_MODE_CHALLENGE = "چالشی"

internal val dailyStudyLimitOptions = listOf(0, 30, 45, 60, 90, 120)
internal val speechRateOptions = listOf(0.8f, 0.9f, 1.0f, 1.1f, 1.2f)
internal val practiceModeOptions = listOf(
    PRACTICE_MODE_GUIDED,
    PRACTICE_MODE_STANDARD,
    PRACTICE_MODE_CHALLENGE
)

internal fun normalizeDailyStudyLimitMinutes(value: Int): Int =
    value.takeIf { it in dailyStudyLimitOptions } ?: 0

internal fun isDailyStudyLimitReached(limitMinutes: Int, recordedSeconds: Long): Boolean {
    val safeLimit = normalizeDailyStudyLimitMinutes(limitMinutes)
    return safeLimit > 0 && recordedSeconds.coerceAtLeast(0L) >= safeLimit * 60L
}

internal fun normalizePracticeMode(value: String?): String =
    value?.takeIf { it in practiceModeOptions } ?: PRACTICE_MODE_STANDARD

internal fun showPracticeHintInitially(mode: String): Boolean =
    normalizePracticeMode(mode) == PRACTICE_MODE_GUIDED

internal fun canOpenPracticeHint(
    mode: String,
    answerChecked: Boolean,
    selectedAnswerIsCorrect: Boolean
): Boolean = when (normalizePracticeMode(mode)) {
    PRACTICE_MODE_CHALLENGE -> answerChecked && !selectedAnswerIsCorrect
    else -> true
}

internal fun normalizeSpeechRate(value: Float): Float =
    if (value.isFinite()) value.coerceIn(0.7f, 1.3f) else 0.9f

internal fun isLearningDataPreferenceName(name: String): Boolean =
    name == "practice_count" ||
        name == "correct_count" ||
        name == "mistake_records_v1" ||
        name.startsWith("lesson_attempt_") ||
        name.startsWith("lesson_correct_") ||
        name.startsWith("study_seconds_") ||
        name.startsWith("daily_practice_attempts_") ||
        name.startsWith("daily_practice_correct_") ||
        name.startsWith("daily_lesson_attempts_") ||
        name.startsWith("daily_lesson_correct_")

internal fun isBookLibraryPreferenceName(name: String): Boolean =
    name.startsWith("book_") ||
        name.startsWith("subject_for_book_") ||
        name.startsWith("bookmark_entries_") ||
        name.startsWith("sections_for_book_") ||
        name.startsWith("section_metadata_for_book_")
