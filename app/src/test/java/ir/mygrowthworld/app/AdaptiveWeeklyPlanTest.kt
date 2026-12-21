package ir.mygrowthworld.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveWeeklyPlanTest {
    @Test
    fun noAttemptsAreNotClassifiedAsWeakness() {
        val insight = buildAdaptiveLessonInsights(listOf(Triple("علوم تجربی", 0, 0)), emptyList()).single()
        assertEquals(null, insight.accuracyPercent)
        assertEquals("هنوز داده‌ای ثبت نشده", insight.statusLabel)
        assertEquals(15, insight.sessionMinutes)
    }

    @Test
    fun fewerThanThreeAttemptsAreInsufficientForJudgement() {
        val insight = buildAdaptiveLessonInsights(listOf(Triple("فارسی", 2, 0)), emptyList()).single()
        assertEquals(400, insight.priority)
        assertTrue(insight.statusLabel.contains("نمونه کم"))
        assertFalse(insight.statusLabel.contains("تقویت پایه"))
    }

    @Test
    fun unresolvedMistakesTakePriorityOverAccuracy() {
        val insight = buildAdaptiveLessonInsights(
            listOf(Triple("ریاضی", 10, 9)),
            listOf(MistakeRecord("ریاضی", "پرسش حل‌نشده", 2, 100L))
        ).single()
        assertEquals(1, insight.unresolvedQuestions)
        assertTrue(insight.priority >= 1_000)
        assertEquals(15, insight.sessionMinutes)
    }

    @Test
    fun strongRecordedPerformanceDoesNotCreateExtraSession() {
        assertTrue(
            buildAdaptiveWeeklySuggestions(
                listOf(Triple("ریاضی", 10, 10)),
                emptyList(),
                emptyList(),
                "حضوری"
            ).isEmpty()
        )
    }

    @Test
    fun suggestionsAreLimitedToThreeDistinctMorningDays() {
        val suggestions = buildAdaptiveWeeklySuggestions(
            listOf(
                Triple("ریاضی", 10, 4),
                Triple("علوم تجربی", 4, 2),
                Triple("فارسی", 0, 0),
                Triple("نگارش فارسی", 8, 7)
            ),
            emptyList(),
            emptyList(),
            "حضوری"
        )
        assertEquals(3, suggestions.size)
        assertEquals(3, suggestions.map { it.day }.distinct().size)
        assertTrue(suggestions.all { it.time in listOf("09:00", "09:30", "10:00", "10:30", "11:00", "11:30") })
    }

    @Test
    fun onlineModeWarnsParentToCheckClassTimes() {
        val suggestions = buildAdaptiveWeeklySuggestions(
            listOf(Triple("ریاضی", 2, 0)),
            emptyList(),
            emptyList(),
            "آنلاین"
        )
        assertTrue(suggestions.isNotEmpty())
        assertTrue(suggestions.all { it.reason.contains("سامانه مدرسه") })
    }

    @Test
    fun noSuggestionIsMadeWhenAllMorningSlotsAreBusy() {
        val fullMorning = (0..6).flatMap { day ->
            listOf("09:00", "09:30", "10:00", "10:30", "11:00", "11:30").mapIndexed { index, time ->
                WeeklyPlanItem(day, time, "رویداد $index")
            }
        }
        assertTrue(
            buildAdaptiveWeeklySuggestions(
                listOf(Triple("ریاضی", 10, 3)),
                emptyList(),
                fullMorning,
                "حضوری"
            ).isEmpty()
        )
    }

    @Test
    fun mergingPreservesManualEventsAndIsIdempotent() {
        val manual = WeeklyPlanItem(1, "08:00", "کلاس آنلاین")
        val suggestions = buildAdaptiveWeeklySuggestions(
            listOf(Triple("ریاضی", 10, 3), Triple("علوم تجربی", 2, 0)),
            emptyList(),
            listOf(manual),
            "آنلاین"
        )
        val merged = mergeAdaptiveWeeklySuggestions(listOf(manual), suggestions)
        assertTrue(merged.contains(manual))
        assertEquals(3, merged.size)
        assertEquals(merged, mergeAdaptiveWeeklySuggestions(merged, suggestions))
    }

    @Test
    fun mergeRespectsGlobalAndPerDayLimits() {
        val suggestion = AdaptiveWeeklySuggestion("ریاضی", 0, "12:00", 15, 500, "مرور", "علت")
        val perDayFull = (0 until 10).map { index ->
            WeeklyPlanItem(0, "%02d:00".format(index), "فعالیت $index")
        }
        assertEquals(10, mergeAdaptiveWeeklySuggestions(perDayFull, listOf(suggestion)).size)

        val globalFull = (0 until 50).map { index ->
            WeeklyPlanItem(index % 7, "%02d:00".format(index % 24), "فعالیت $index")
        }
        assertEquals(50, mergeAdaptiveWeeklySuggestions(globalFull, listOf(suggestion)).size)
    }

    @Test
    fun fullWeeklyPlanDoesNotShowUnaddableSuggestions() {
        val fullPlan = (0 until 50).map { index ->
            WeeklyPlanItem(index % 7, "%02d:00".format(index % 24), "رویداد $index")
        }
        val suggestions = buildAdaptiveWeeklySuggestions(
            listOf(Triple("ریاضی", 10, 2)),
            emptyList(),
            fullPlan,
            "حضوری"
        )
        assertTrue(suggestions.isEmpty())
    }

    @Test
    fun incorrectStoredCountsAreClampedSafely() {
        val insight = buildAdaptiveLessonInsights(
            listOf(Triple("نگارش فارسی", 3, 99)),
            emptyList()
        ).single()
        assertEquals(3, insight.correctAnswers)
        assertEquals(100, insight.accuracyPercent)
    }
}
