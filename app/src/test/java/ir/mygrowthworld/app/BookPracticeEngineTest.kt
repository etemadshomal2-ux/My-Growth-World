package ir.mygrowthworld.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookPracticeEngineTest {
    private val question = ApprovedBookQuestion(
        sourcePage = 8,
        sourceSentence = "گیاهان برای رشد به نور خورشید و آب کافی نیاز دارند.",
        prompt = "گیاهان برای رشد به نور خورشید و ………… کافی نیاز دارند.",
        answer = "آب"
    )

    @Test fun normalizesPersianAndArabicLetterVariants() {
        assertTrue(isBookPracticeAnswerCorrect("آب", " آب "))
        assertTrue(isBookPracticeAnswerCorrect("کتاب", "كتاب"))
        assertTrue(isBookPracticeAnswerCorrect("علی", "عَلِي"))
    }

    @Test fun rejectsEmptyAndDifferentAnswers() {
        assertFalse(isBookPracticeAnswerCorrect("آب", ""))
        assertFalse(isBookPracticeAnswerCorrect("آب", "باد"))
    }

    @Test fun evaluatesAllQuestionsAndKeepsSourceTraceability() {
        val second = question.copy(sourcePage = 9, answer = "نور")
        val result = evaluateBookPracticeSession(listOf(question, second), listOf("آب", "باد"))
        assertEquals(2, result.totalQuestions)
        assertEquals(1, result.correctAnswers)
        assertEquals(50, result.accuracyPercent)
        assertEquals(8, result.results[0].question.sourcePage)
        assertFalse(result.results[1].isCorrect)
    }

    @Test fun emptySessionHasZeroAccuracy() {
        val result = evaluateBookPracticeSession(emptyList(), emptyList())
        assertEquals(0, result.totalQuestions)
        assertEquals(0, result.accuracyPercent)
    }
}
