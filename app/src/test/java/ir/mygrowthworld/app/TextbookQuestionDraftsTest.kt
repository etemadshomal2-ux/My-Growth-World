package ir.mygrowthworld.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextbookQuestionDraftsTest {
    @Test
    fun keepsTheOriginalPageAndCopiesAnswerFromSourceSentence() {
        val source = "گیاهان برای رشد به نور خورشید و آب کافی نیاز دارند. این جمله کوتاه است."
        val drafts = createTextbookQuestionDrafts(source, sourcePage = 12)

        assertTrue(drafts.isNotEmpty())
        val draft = drafts.first()
        assertEquals(12, draft.sourcePage)
        assertTrue(draft.sourceSentence.contains(draft.answer))
        assertTrue(draft.prompt.contains("…………"))
        assertTrue(!draft.prompt.contains(draft.answer))
    }

    @Test
    fun rejectsInvalidPageAndNonPositiveLimit() {
        val source = "گیاهان برای رشد به نور خورشید و آب کافی نیاز دارند."
        assertTrue(createTextbookQuestionDrafts(source, sourcePage = 0).isEmpty())
        assertTrue(createTextbookQuestionDrafts(source, sourcePage = 1, maxDrafts = 0).isEmpty())
    }

    @Test
    fun respectsMaximumDraftCountAndRemovesDuplicatePrompts() {
        val source = listOf(
            "گیاهان برای رشد به نور خورشید و آب کافی نیاز دارند.",
            "جانوران برای زندگی به آب و غذای مناسب نیاز دارند.",
            "دانش آموزان برای یادگیری به تمرین و مطالعه منظم نیاز دارند."
        ).joinToString("\n")
        val drafts = createTextbookQuestionDrafts(source, sourcePage = 4, maxDrafts = 2)
        assertEquals(2, drafts.size)
        assertTrue(drafts.all { it.sourcePage == 4 })
    }
}
