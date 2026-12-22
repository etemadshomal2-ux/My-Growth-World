package ir.mygrowthworld.app

internal data class TextbookQuestionDraft(
    val sourcePage: Int,
    val sourceSentence: String,
    val prompt: String,
    val answer: String
)

/**
 * Builds review-only cloze drafts from text extracted from one known PDF page.
 * The answer is copied from the source sentence; no textbook facts are invented.
 */
internal fun createTextbookQuestionDrafts(
    text: String,
    sourcePage: Int,
    maxDrafts: Int = 3
): List<TextbookQuestionDraft> {
    if (sourcePage < 1 || maxDrafts <= 0) return emptyList()
    val stopWords = setOf(
        "برای", "است", "هست", "شود", "شده", "این", "آن", "های", "هایی",
        "کرد", "کنند", "دارد", "دارند", "بود", "باشند", "می", "از", "به",
        "در", "با", "که", "را", "و", "یا", "اگر", "اما", "هم", "یک", "روی", "پس"
    )
    return text
        .replace('\r', '\n')
        .split(Regex("[.!؟؛\\n]+"))
        .asSequence()
        .map { it.trim().replace(Regex("\\s+"), " ") }
        .filter { it.length in 40..260 }
        .mapNotNull { sentence ->
            val answer = Regex("[\\u0600-\\u06FF]{3,}")
                .findAll(sentence)
                .map { it.value.trim('،', '؛', ':', '(', ')', '[', ']') }
                .filter { it.length in 4..12 && it !in stopWords }
                .maxByOrNull { it.length }
                ?: return@mapNotNull null
            val prompt = sentence.replaceFirst(answer, "…………")
            if (prompt == sentence || prompt.length < 40) return@mapNotNull null
            TextbookQuestionDraft(sourcePage, sentence, prompt, answer)
        }
        .distinctBy { it.prompt }
        .take(maxDrafts)
        .toList()
}
