package ir.mygrowthworld.app

/**
 * Conservative, offline heading detection for Persian textbook OCR.
 * Only explicit structural labels are suggested; ordinary short lines are not
 * promoted to chapter titles to avoid silently inventing book structure.
 */
internal fun detectBookSections(pages: List<OcrPageText>): List<BookSection> {
    val heading = Regex(
        "^(فصل|درس|بخش|گفتار|فعالیت)\\s*([۰-۹0-9]{0,2})\\s*[:：.٫\\-ـ]?\\s*(.{0,48})$"
    )
    val candidates = pages.sortedBy { it.pageNumber }.mapNotNull { page ->
        if (page.pageNumber < 1) return@mapNotNull null
        val title = page.text.lineSequence()
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .firstNotNullOfOrNull { line ->
                if (line.length !in 3..60) return@firstNotNullOfOrNull null
                val match = heading.matchEntire(line) ?: return@firstNotNullOfOrNull null
                val kind = match.groupValues[1]
                val number = match.groupValues[2].trim()
                val remainder = match.groupValues[3].trim().trim(':', '：', '-', '.', 'ـ')
                when {
                    remainder.isNotBlank() -> "$kind ${if (number.isNotBlank()) number + " " else ""}$remainder"
                    number.isNotBlank() -> "$kind $number"
                    else -> kind
                }.take(60)
            }
        title?.let { page.pageNumber to it }
    }.distinctBy { it.first }

    return candidates.mapIndexed { index, candidate ->
        val nextStart = candidates.getOrNull(index + 1)?.first
        val endPage = (nextStart?.minus(1) ?: pages.maxOfOrNull { it.pageNumber } ?: candidate.first)
            .coerceAtLeast(candidate.first)
        BookSection(candidate.first, endPage, candidate.second)
    }.take(MAX_BOOK_SECTIONS)
}
