package ir.mygrowthworld.app

import java.time.LocalDate
import java.util.Base64

internal const val STUDY_SECONDS_PREFIX = "study_seconds_"
internal const val DAILY_PRACTICE_ATTEMPTS_PREFIX = "daily_practice_attempts_"
internal const val DAILY_PRACTICE_CORRECT_PREFIX = "daily_practice_correct_"
internal const val DAILY_LESSON_ATTEMPTS_PREFIX = "daily_lesson_attempts_"
internal const val DAILY_LESSON_CORRECT_PREFIX = "daily_lesson_correct_"

private const val MAX_DAILY_STUDY_SECONDS = 86_400L
private const val MAX_DAILY_PRACTICE_COUNT = 1_000_000
private const val MAX_DAILY_LESSON_TITLE_LENGTH = 120

internal data class DailyLessonActivity(
    val lessonTitle: String,
    val attempts: Int,
    val correctAnswers: Int
)

internal data class DailyLearningRecord(
    val date: LocalDate,
    val studySeconds: Long,
    val practiceAttempts: Int,
    val correctAnswers: Int,
    val lessonActivities: List<DailyLessonActivity> = emptyList()
)

internal data class LearningDaySummary(
    val date: LocalDate,
    val studySeconds: Long,
    val practiceAttempts: Int,
    val correctAnswers: Int
)

internal data class LessonLearningSummary(
    val lessonTitle: String,
    val attempts: Int,
    val correctAnswers: Int
)

internal data class LearningPeriodReport(
    val days: List<LearningDaySummary>,
    val totalStudySeconds: Long,
    val practiceAttempts: Int,
    val correctAnswers: Int,
    val activeDays: Int,
    val lessons: List<LessonLearningSummary>
)

internal fun isStudyTrackingPage(page: String): Boolean =
    page == "تمرین" || page == "مطالعه کتاب"

private fun requireReportDate(date: String) {
    require(runCatching { LocalDate.parse(date).toString() == date }.getOrDefault(false)) {
        "تاریخ گزارش معتبر نیست."
    }
}

internal fun studySecondsPreferenceName(date: String): String {
    requireReportDate(date)
    return STUDY_SECONDS_PREFIX + date
}

internal fun dailyPracticeAttemptsPreferenceName(date: String): String {
    requireReportDate(date)
    return DAILY_PRACTICE_ATTEMPTS_PREFIX + date
}

internal fun dailyPracticeCorrectPreferenceName(date: String): String {
    requireReportDate(date)
    return DAILY_PRACTICE_CORRECT_PREFIX + date
}

private fun dailyLessonPreferenceName(prefix: String, date: String, lessonTitle: String): String {
    requireReportDate(date)
    require(lessonTitle.isNotBlank() && lessonTitle.length <= MAX_DAILY_LESSON_TITLE_LENGTH) {
        "عنوان درس معتبر نیست."
    }
    val encodedTitle = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(lessonTitle.toByteArray(Charsets.UTF_8))
    return prefix + date + "_" + encodedTitle
}

internal fun dailyLessonAttemptsPreferenceName(date: String, lessonTitle: String): String =
    dailyLessonPreferenceName(DAILY_LESSON_ATTEMPTS_PREFIX, date, lessonTitle)

internal fun dailyLessonCorrectPreferenceName(date: String, lessonTitle: String): String =
    dailyLessonPreferenceName(DAILY_LESSON_CORRECT_PREFIX, date, lessonTitle)

internal fun addStudySecondsSafely(current: Long, additional: Long): Long {
    val safeCurrent = current.coerceIn(0L, MAX_DAILY_STUDY_SECONDS)
    val safeAdditional = additional.coerceAtLeast(0L)
    return if (safeAdditional >= MAX_DAILY_STUDY_SECONDS - safeCurrent) {
        MAX_DAILY_STUDY_SECONDS
    } else {
        safeCurrent + safeAdditional
    }
}

internal fun addDailyCountSafely(current: Int, additional: Int): Int {
    val safeCurrent = current.coerceIn(0, MAX_DAILY_PRACTICE_COUNT)
    val safeAdditional = additional.coerceAtLeast(0)
    return (safeCurrent.toLong() + safeAdditional.toLong())
        .coerceAtMost(MAX_DAILY_PRACTICE_COUNT.toLong())
        .toInt()
}

internal fun formatStudyDuration(seconds: Long): String {
    val safeSeconds = seconds.coerceAtLeast(0L)
    val totalMinutes = safeSeconds / 60L
    if (safeSeconds in 1L..59L) return "کمتر از ۱ دقیقه"
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0L) {
        "$hours ساعت و $minutes دقیقه"
    } else {
        "$minutes دقیقه"
    }
}

internal fun buildLearningPeriodReport(
    today: LocalDate,
    dayCount: Int,
    records: List<DailyLearningRecord>
): LearningPeriodReport {
    require(dayCount in 1..366) { "بازه گزارش باید بین ۱ تا ۳۶۶ روز باشد." }
    val firstDate = today.minusDays((dayCount - 1).toLong())
    val grouped = records.asSequence()
        .filter { !it.date.isBefore(firstDate) && !it.date.isAfter(today) }
        .groupBy { it.date }

    val days = (0 until dayCount).map { offset ->
        val date = firstDate.plusDays(offset.toLong())
        val entries = grouped[date].orEmpty()
        val attempts = entries.sumOf { it.practiceAttempts.coerceAtLeast(0).toLong() }
            .coerceAtMost(MAX_DAILY_PRACTICE_COUNT.toLong()).toInt()
        val correct = entries.sumOf { it.correctAnswers.coerceAtLeast(0).toLong() }
            .coerceAtMost(attempts.toLong()).toInt()
        LearningDaySummary(
            date = date,
            studySeconds = entries.fold(0L) { total, entry ->
                addStudySecondsSafely(total, entry.studySeconds)
            },
            practiceAttempts = attempts,
            correctAnswers = correct
        )
    }

    val lessonSummaries = records.asSequence()
        .filter { !it.date.isBefore(firstDate) && !it.date.isAfter(today) }
        .flatMap { it.lessonActivities.asSequence() }
        .filter { it.lessonTitle.isNotBlank() && it.lessonTitle.length <= MAX_DAILY_LESSON_TITLE_LENGTH }
        .groupBy { it.lessonTitle }
        .map { (title, activities) ->
            val attempts = activities.sumOf { it.attempts.coerceAtLeast(0).toLong() }
                .coerceAtMost(MAX_DAILY_PRACTICE_COUNT.toLong()).toInt()
            val correct = activities.sumOf { it.correctAnswers.coerceAtLeast(0).toLong() }
                .coerceAtMost(attempts.toLong()).toInt()
            LessonLearningSummary(title, attempts, correct)
        }
        .filter { it.attempts > 0 }
        .sortedWith(compareByDescending<LessonLearningSummary> { it.attempts }
            .thenBy { it.lessonTitle })

    return LearningPeriodReport(
        days = days,
        totalStudySeconds = days.sumOf { it.studySeconds },
        practiceAttempts = days.sumOf { it.practiceAttempts },
        correctAnswers = days.sumOf { it.correctAnswers },
        activeDays = days.count { it.studySeconds > 0L || it.practiceAttempts > 0 },
        lessons = lessonSummaries
    )
}
