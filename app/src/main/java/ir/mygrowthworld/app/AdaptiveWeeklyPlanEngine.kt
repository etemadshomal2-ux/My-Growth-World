package ir.mygrowthworld.app

import kotlin.math.abs

internal data class AdaptiveLessonInsight(
    val lessonTitle: String,
    val attempts: Int,
    val correctAnswers: Int,
    val accuracyPercent: Int?,
    val unresolvedQuestions: Int,
    val priority: Int,
    val statusLabel: String,
    val reason: String,
    val sessionMinutes: Int
)

internal data class AdaptiveWeeklySuggestion(
    val lessonTitle: String,
    val day: Int,
    val time: String,
    val durationMinutes: Int,
    val priority: Int,
    val statusLabel: String,
    val reason: String
) {
    fun toWeeklyPlanItem(): WeeklyPlanItem = WeeklyPlanItem(
        day = day,
        time = normalizeWeeklyPlanTime(time),
        title = "آوا · ${lessonTitle.trim().take(35)} · ${durationMinutes} دقیقه"
    )
}

private const val ADAPTIVE_MAX_ATTEMPTS = 1_000_000
private const val ADAPTIVE_MAX_SUGGESTIONS = 3
private const val ADAPTIVE_MIN_GAP = 45
private val ADAPTIVE_DAYS = listOf(0, 2, 4, 1, 3, 5, 6)
private val ADAPTIVE_MORNING_MINUTES = listOf(540, 570, 600, 630, 660, 690)

internal fun buildAdaptiveLessonInsights(
    lessonStats: List<Triple<String, Int, Int>>,
    mistakes: List<MistakeRecord>
): List<AdaptiveLessonInsight> {
    val unresolved = mistakes.asSequence()
        .filter { it.lessonTitle.isNotBlank() && it.questionPrompt.isNotBlank() && it.wrongAttempts > 0 }
        .distinctBy { it.lessonTitle.trim() to it.questionPrompt.trim() }
        .groupingBy { it.lessonTitle.trim() }
        .eachCount()

    val order = lessonStats.map { it.first.trim() }.distinct()
    return lessonStats.asSequence()
        .filter { it.first.isNotBlank() && it.first.trim().length <= 80 }
        .groupBy { it.first.trim() }
        .map { (title, entries) ->
            val attempts = entries.sumOf { it.second.coerceAtLeast(0).toLong() }
                .coerceAtMost(ADAPTIVE_MAX_ATTEMPTS.toLong()).toInt()
            val correct = entries.sumOf { it.third.coerceAtLeast(0).toLong() }
                .coerceAtMost(attempts.toLong()).toInt()
            val accuracy = if (attempts > 0) (correct.toLong() * 100L / attempts).toInt() else null
            val unresolvedCount = unresolved[title] ?: 0
            val priority = when {
                unresolvedCount > 0 -> 1_000 + unresolvedCount.coerceAtMost(100) * 10
                attempts >= 3 && accuracy != null && accuracy < 60 -> 800 + (60 - accuracy)
                attempts >= 3 && accuracy != null && accuracy < 80 -> 600 + (80 - accuracy)
                attempts in 1..2 -> 400
                attempts == 0 -> 200
                else -> 0
            }
            val status = when {
                unresolvedCount > 0 -> "نیازمند مرور خطا"
                attempts == 0 -> "هنوز داده‌ای ثبت نشده"
                attempts < 3 -> "نمونه کم؛ هنوز قضاوت نمی‌کنیم"
                accuracy != null && accuracy < 60 -> "نیازمند تقویت پایه"
                accuracy != null && accuracy < 80 -> "نیازمند تمرین تثبیتی"
                else -> "عملکرد مناسب در تمرین‌های ثبت‌شده"
            }
            val reason = when {
                unresolvedCount > 0 -> "در دفتر مرور این درس $unresolvedCount پرسش حل‌نشده وجود دارد."
                attempts == 0 -> "هنوز پاسخی ثبت نشده؛ این جلسه برای آشنایی اولیه است، نه نشانه ضعف."
                attempts < 3 -> "فقط $attempts پاسخ ثبت شده؛ برای قضاوت درباره سطح درس داده کافی نداریم."
                accuracy != null && accuracy < 60 -> "$correct پاسخ درست از $attempts پاسخ ثبت شده است ($accuracy٪)؛ تمرین پایه‌ای پیشنهاد می‌شود."
                accuracy != null && accuracy < 80 -> "$correct پاسخ درست از $attempts پاسخ ثبت شده است ($accuracy٪)؛ تمرین تثبیتی پیشنهاد می‌شود."
                else -> "عملکرد ثبت‌شده مناسب است؛ تمرین تقویتی اضافه پیشنهاد نمی‌شود."
            }
            val duration = when {
                unresolvedCount > 0 -> 15
                attempts >= 3 && accuracy != null && accuracy < 60 -> 25
                attempts >= 3 && accuracy != null && accuracy < 80 -> 20
                attempts in 1..2 || attempts == 0 -> 15
                else -> 0
            }
            AdaptiveLessonInsight(title, attempts, correct, accuracy, unresolvedCount, priority, status, reason, duration)
        }
        .sortedBy { insight -> order.indexOf(insight.lessonTitle).let { if (it < 0) Int.MAX_VALUE else it } }
}

internal fun buildAdaptiveWeeklySuggestions(
    lessonStats: List<Triple<String, Int, Int>>,
    mistakes: List<MistakeRecord>,
    existingPlan: List<WeeklyPlanItem>,
    schoolMode: String,
    maxSuggestions: Int = ADAPTIVE_MAX_SUGGESTIONS
): List<AdaptiveWeeklySuggestion> {
    require(maxSuggestions in 0..7)
    if (maxSuggestions == 0) return emptyList()
    if (existingPlan.size >= 50) return emptyList()
    val insights = buildAdaptiveLessonInsights(lessonStats, mistakes)
        .filter { it.priority > 0 && it.sessionMinutes in 10..30 }
        .sortedWith(compareByDescending<AdaptiveLessonInsight> { it.priority }.thenBy { it.lessonTitle })
    val usedDays = mutableSetOf<Int>()
    val result = mutableListOf<AdaptiveWeeklySuggestion>()

    for (insight in insights) {
        if (result.size >= minOf(maxSuggestions, ADAPTIVE_MAX_SUGGESTIONS)) break
        val prefix = "آوا · ${insight.lessonTitle.take(35)} ·"
        if (existingPlan.any { it.title.startsWith(prefix) }) continue
        var chosenDay = -1
        var chosenMinute = -1
        for (day in ADAPTIVE_DAYS) {
            if (day in usedDays) continue
            val entries = existingPlan.filter { it.day == day }
            if (entries.size >= 10) continue
            val slot = ADAPTIVE_MORNING_MINUTES.firstOrNull { candidate ->
                entries.none { entry ->
                    val occupied = weeklyPlanTimeInMinutes(entry.time) ?: return@none false
                    abs(occupied - candidate) < ADAPTIVE_MIN_GAP
                }
            }
            if (slot != null) {
                chosenDay = day
                chosenMinute = slot
                break
            }
        }
        if (chosenDay < 0) continue
        val time = "%02d:%02d".format(chosenMinute / 60, chosenMinute % 60)
        val note = if (schoolMode.equals("آنلاین", ignoreCase = true)) {
            " در حالت آنلاین، والد باید زمان کلاس‌ها را بررسی کند؛ برنامه به سامانه مدرسه متصل نیست."
        } else {
            " زمان پیشنهادی صبح است و فقط با تقویم ثبت‌شده داخل برنامه تطبیق داده شده است."
        }
        result += AdaptiveWeeklySuggestion(
            insight.lessonTitle, chosenDay, time, insight.sessionMinutes,
            insight.priority, insight.statusLabel, insight.reason + note
        )
        usedDays += chosenDay
    }
    return result
}

internal fun mergeAdaptiveWeeklySuggestions(
    existingPlan: List<WeeklyPlanItem>,
    suggestions: List<AdaptiveWeeklySuggestion>
): List<WeeklyPlanItem> {
    val merged = existingPlan.asSequence()
        .filter { it.day in 0..6 && isValidWeeklyPlanTime(it.time) && it.title.isNotBlank() && it.title.length <= 60 }
        .distinct().take(50).toMutableList()
    for (suggestion in suggestions) {
        if (merged.size >= 50 || suggestion.durationMinutes !in 10..30 || suggestion.lessonTitle.isBlank()) continue
        val item = suggestion.toWeeklyPlanItem()
        if (item.day !in 0..6 || !isValidWeeklyPlanTime(item.time) || item.title.length > 60) continue
        if (item in merged || merged.count { it.day == item.day } >= 10) continue
        val prefix = "آوا · ${suggestion.lessonTitle.take(35)} ·"
        if (merged.any { it.title.startsWith(prefix) }) continue
        val candidate = weeklyPlanTimeInMinutes(item.time) ?: continue
        val conflict = merged.any { existing ->
            existing.day == item.day &&
                weeklyPlanTimeInMinutes(existing.time)?.let { abs(it - candidate) < ADAPTIVE_MIN_GAP } == true
        }
        if (!conflict) merged += item
    }
    return merged.sortedWith(compareBy<WeeklyPlanItem> { it.day }.thenBy { normalizeWeeklyPlanTime(it.time) }.thenBy { it.title })
}

private fun weeklyPlanTimeInMinutes(value: String): Int? {
    val normalized = normalizeWeeklyPlanTime(value)
    if (!isValidWeeklyPlanTime(normalized)) return null
    val hour = normalized.substring(0, 2).toIntOrNull() ?: return null
    val minute = normalized.substring(3, 5).toIntOrNull() ?: return null
    return hour * 60 + minute
}
