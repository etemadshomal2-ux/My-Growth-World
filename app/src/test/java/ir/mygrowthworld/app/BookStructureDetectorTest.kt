package ir.mygrowthworld.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookStructureDetectorTest {
    @Test
    fun detectsExplicitPersianLessonHeadingsAndBuildsPageRanges() {
        val result = detectBookSections(
            listOf(
                OcrPageText(4, "متن معمولی صفحه\nدرس ۱: سفر به دنیای علوم"),
                OcrPageText(5, "متن آموزشی صفحه پنج"),
                OcrPageText(6, "فصل ۲ ـ ماده و تغییرهای آن")
            )
        )
        assertEquals(2, result.size)
        assertEquals(BookSection(4, 5, "درس ۱ سفر به دنیای علوم"), result[0])
        assertEquals(BookSection(6, 6, "فصل ۲ ماده و تغییرهای آن"), result[1])
    }

    @Test
    fun ignoresOrdinaryLinesWithoutExplicitStructuralLabels() {
        val result = detectBookSections(
            listOf(OcrPageText(1, "آب در زندگی ما\nگیاهان برای رشد به نور نیاز دارند\nاین یک متن معمولی است"))
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun deduplicatesRepeatedHeadingsOnSamePageAndIgnoresInvalidPageNumbers() {
        val result = detectBookSections(
            listOf(
                OcrPageText(0, "درس ۱: آغاز"),
                OcrPageText(2, "درس ۱: آغاز\nدرس ۱: آغاز"),
                OcrPageText(2, "فصل ۱: تکراری")
            )
        )
        assertEquals(1, result.size)
        assertEquals(2, result.single().startPage)
    }
}
