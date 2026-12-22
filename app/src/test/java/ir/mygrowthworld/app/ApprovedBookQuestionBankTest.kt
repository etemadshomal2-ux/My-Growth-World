package ir.mygrowthworld.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovedBookQuestionBankTest {
    private val first = ApprovedBookQuestion(12, "گیاهان برای رشد به نور خورشید و آب کافی نیاز دارند.", "گیاهان برای رشد به نور خورشید و ………… کافی نیاز دارند.", "آب")
    private val second = ApprovedBookQuestion(13, "جانوران برای زندگی به محیط مناسب نیاز دارند و هر کدام ویژگی خاصی دارند.", "جانوران برای زندگی به محیط ………… نیاز دارند و هر کدام ویژگی خاصی دارند.", "مناسب")

    @Test fun roundTripKeepsSourceAndAnswer() {
        val decoded = parseApprovedBookQuestions(serializeApprovedBookQuestions(listOf(first)))
        assertEquals(listOf(first), decoded)
    }

    @Test fun duplicatePromptIsNotInserted() {
        val result = upsertApprovedBookQuestion(listOf(first), first.copy(sourcePage = 20))
        assertEquals(1, result.size)
        assertEquals(12, result.single().sourcePage)
    }

    @Test fun invalidDraftIsRejected() {
        assertTrue(upsertApprovedBookQuestion(emptyList(), first.copy(sourcePage = 0)).isEmpty())
        assertTrue(upsertApprovedBookQuestion(emptyList(), first.copy(answer = "خورشید")).isEmpty())
    }

    @Test fun removalUsesNormalizedPrompt() {
        assertTrue(removeApprovedBookQuestion(listOf(first, second), " " + first.prompt + " ").contains(second))
        assertEquals(1, removeApprovedBookQuestion(listOf(first, second), first.prompt).size)
    }

    @Test fun malformedStoredRowsAreIgnored() {
        val valid = serializeApprovedBookQuestions(listOf(first))
        assertEquals(listOf(first), parseApprovedBookQuestions(valid + "\nnot-valid"))
    }
}
