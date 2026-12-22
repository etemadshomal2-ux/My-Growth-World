package ir.mygrowthworld.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptivePracticeTest {
    private fun question(prompt: String) = QuizQuestion(prompt, listOf("الف", "ب"), 0, "توضیح")

    @Test
    fun prioritizesQuestionsWithMostWrongAttempts() {
        val questions = listOf(question("سؤال اول"), question("سؤال دوم"), question("سؤال سوم"))
        val mistakes = listOf(
            MistakeRecord("علوم", "سؤال اول", 1, 100),
            MistakeRecord("علوم", "سؤال سوم", 4, 90)
        )
        assertEquals(
            listOf("سؤال سوم", "سؤال اول", "سؤال دوم"),
            prioritizePracticeQuestions(questions, mistakes).map { it.prompt }
        )
    }

    @Test
    fun usesMostRecentMistakeToBreakAttemptTies() {
        val questions = listOf(question("الف"), question("ب"))
        val mistakes = listOf(
            MistakeRecord("علوم", "الف", 2, 100),
            MistakeRecord("علوم", "ب", 2, 200)
        )
        assertEquals(listOf("ب", "الف"), prioritizePracticeQuestions(questions, mistakes).map { it.prompt })
    }

    @Test
    fun preservesOriginalOrderWhenThereIsNoMistakeHistory() {
        val questions = listOf(question("الف"), question("ب"))
        assertEquals(questions, prioritizePracticeQuestions(questions, emptyList()))
    }
}
