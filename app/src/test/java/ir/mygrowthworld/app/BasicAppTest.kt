package ir.mygrowthworld.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class BasicAppTest {
    @Test
    fun parentPinIsSaltedAndVerified() {
        val (salt, hash) = PinSecurity.create("582941")
        assertTrue(PinSecurity.verify("582941", salt, hash))
        assertFalse(PinSecurity.verify("582942", salt, hash))
        val (otherSalt, otherHash) = PinSecurity.create("582941")
        assertNotEquals(salt, otherSalt)
        assertNotEquals(hash, otherHash)
    }

    @Test
    fun invalidPinLengthIsRejected() {
        val (salt, hash) = PinSecurity.create("582941")
        assertFalse(PinSecurity.verify("123", salt, hash))
    }

    @Test
    fun quizScoreCountsCorrectAnswersAndIgnoresMissingAnswers() {
        val questions = listOf(
            QuizQuestion("یک", listOf("الف", "ب"), 1, "توضیح اول"),
            QuizQuestion("دو", listOf("الف", "ب"), 0, "توضیح دوم"),
            QuizQuestion("سه", listOf("الف", "ب"), 1, "توضیح سوم")
        )
        assertEquals(2, calculateQuizScore(questions, listOf(1, 0, -1)))
        assertEquals(0, calculateQuizScore(questions, emptyList()))
        assertEquals(3, calculateQuizScore(questions, listOf(1, 0, 1)))
    }

    @Test
    fun weeklyPlanRoundTripsPersianTitlesAndSortsByDayAndTime() {
        val entries = listOf(
            WeeklyPlanItem(3, "16:15", "کلاس ریاضی"),
            WeeklyPlanItem(0, "08:00", "صبحانه|مطالعه"),
            WeeklyPlanItem(0, "07:30", "کتاب فارسی")
        )
        assertEquals(
            listOf(
                WeeklyPlanItem(0, "07:30", "کتاب فارسی"),
                WeeklyPlanItem(0, "08:00", "صبحانه|مطالعه"),
                WeeklyPlanItem(3, "16:15", "کلاس ریاضی")
            ),
            parseWeeklyPlan(serializeWeeklyPlan(entries))
        )
    }

    @Test
    fun weeklyPlanAcceptsPersianDigitsAndRejectsInvalidTimesAndRows() {
        assertEquals("08:15", normalizeWeeklyPlanTime("۰۸:۱۵"))
        assertEquals("08:15", normalizeWeeklyPlanTime("0815"))
        assertTrue(isValidWeeklyPlanTime("۰۸:۱۵"))
        assertFalse(isValidWeeklyPlanTime("24:00"))
        assertFalse(isValidWeeklyPlanTime("16:60"))
        assertFalse(isValidWeeklyPlanTime("abc16:00"))
        assertTrue(parseWeeklyPlan("7|09:00|eA").isEmpty())
        assertTrue(parseWeeklyPlan("0|24:00|eA").isEmpty())
        assertTrue(parseWeeklyPlan("0|08:00|*").isEmpty())
    }

    @Test
    fun weeklyPlanSerializationEnforcesFiftyItemLimit() {
        val entries = (0 until 55).map { index ->
            val hour = index / 60
            val minute = index % 60
            WeeklyPlanItem(index % 7, "%02d:%02d".format(hour, minute), "فعالیت $index")
        }
        assertEquals(50, parseWeeklyPlan(serializeWeeklyPlan(entries)).size)
    }

    @Test
    fun persianSpeechTextSplitsLongTextWithoutLosingNormalizedWords() {
        val source = "واژه ".repeat(4000)
        val expected = source.replace(Regex("\\s+"), " ").trim().take(12000)
        val chunks = splitPersianSpeechText(source)
        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.all { it.isNotBlank() && it.length <= 3000 })
        assertEquals(expected, chunks.joinToString(" "))
    }

    @Test
    fun persianSpeechTextHandlesShortEmptyAndWhitespaceOnlyInput() {
        assertTrue(splitPersianSpeechText("").isEmpty())
        assertTrue(splitPersianSpeechText("   " + System.lineSeparator() + "  ").isEmpty())
        assertEquals(listOf("سلام آوا"), splitPersianSpeechText("  سلام   آوا  "))
    }

    @Test(expected = IllegalArgumentException::class)
    fun persianSpeechTextRejectsNonPositiveChunkSize() {
        splitPersianSpeechText("سلام", 0)
    }

    @Test
    fun ocrCorrectionNormalizesLineEndingsAndEnforcesSizeLimit() {
        assertEquals("خط اول\nخط دوم\nخط سوم", normalizeOcrEditableText("خط اول\r\nخط دوم\rخط سوم"))
        assertEquals("abc", normalizeOcrEditableText("abcdef", 3))
        assertEquals("", normalizeOcrEditableText("متن", 0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun ocrCorrectionRejectsNegativeMaximumLength() {
        normalizeOcrEditableText("متن", -1)
    }

    @Test
    fun dailyCompletionKeysAreSeparatedBySchoolMode() {
        val inPersonKey = dailyTaskPreferenceName("2026-12-20", "حضوری", "ناهار و استراحت")
        val onlineKey = dailyTaskPreferenceName("2026-12-20", "آنلاین", "ناهار و استراحت")
        assertNotEquals(inPersonKey, onlineKey)
        assertTrue(inPersonKey.contains("_in_person_"))
        assertTrue(onlineKey.contains("_online_"))
    }

    @Test
    fun onlineSchoolModeUsesASeparateDailyPlan() {
        val inPerson = defaultTasksForMode("حضوری")
        val online = defaultTasksForMode("آنلاین")
        assertNotEquals(inPerson, online)
        assertTrue(inPerson.contains("رفتن به مدرسه"))
        assertTrue(online.contains("ورود به کلاس آنلاین"))
        assertFalse(inPerson.contains("ورود به کلاس آنلاین"))
        assertFalse(online.contains("رفتن به مدرسه"))
    }

    @Test
    fun unknownSchoolModeSafelyFallsBackToInPersonPlan() {
        assertEquals(defaultTasksForMode("حضوری"), defaultTasksForMode("نامشخص"))
    }

    @Test
    fun bookSubjectNormalizationAcceptsOnlyKnownGradeFourSubjects() {
        assertEquals("ریاضی", normalizeBookSubject("ریاضی"))
        assertEquals(UNASSIGNED_BOOK_SUBJECT, normalizeBookSubject("نامعتبر"))
        assertEquals(UNASSIGNED_BOOK_SUBJECT, normalizeBookSubject(""))
    }

    @Test
    fun bookLibraryFilterSeparatesSubjectsAndKeepsUnassignedBooks() {
        val books = listOf(
            BookEntry("math.pdf", "ریاضی چهارم", "ریاضی"),
            BookEntry("science.pdf", "علوم چهارم", "علوم تجربی"),
            BookEntry("old.pdf", "کتاب واردشده قدیمی", "درس ناشناخته")
        )
        assertEquals(3, filterBooksBySubject(books, "همه").size)
        assertEquals(listOf("math.pdf"), filterBooksBySubject(books, "ریاضی").map { it.filename })
        assertEquals(listOf("old.pdf"), filterBooksBySubject(books, UNASSIGNED_BOOK_SUBJECT).map { it.filename })
        assertTrue(filterBooksBySubject(books, "هدیه‌های آسمان").isEmpty())
    }

    @Test
    fun pdfBookmarksRoundTripPersianTitlesAndSortByPage() {
        val bookmarks = listOf(
            BookBookmark(8, "مرور فصل دوم"),
            BookBookmark(2, "آغاز کتاب"),
            BookBookmark(5, "تمرین‌ها")
        )
        assertEquals(
            listOf(
                BookBookmark(2, "آغاز کتاب"),
                BookBookmark(5, "تمرین‌ها"),
                BookBookmark(8, "مرور فصل دوم")
            ),
            parseBookBookmarks(serializeBookBookmarks(bookmarks))
        )
    }

    @Test
    fun pdfBookmarkUpsertReplacesSamePageAndEnforcesLimit() {
        val initial = listOf(BookBookmark(1, "شروع"), BookBookmark(3, "درس"))
        assertEquals(
            listOf(BookBookmark(1, "شروع"), BookBookmark(3, "درس تازه")),
            upsertBookBookmark(initial, BookBookmark(3, "درس تازه"))
        )
        val fifty = (1..50).map { BookBookmark(it, "صفحه $it") }
        assertEquals(50, upsertBookBookmark(fifty, BookBookmark(51, "بیشتر")).size)
        assertEquals("عنوان اصلاح‌شده", upsertBookBookmark(fifty, BookBookmark(10, "عنوان اصلاح‌شده")).first { it.page == 10 }.title)
    }

    @Test
    fun pdfBookmarkParserRejectsMalformedAndOverlongEntries() {
        assertTrue(parseBookBookmarks("0|YWJj").isEmpty())
        assertTrue(parseBookBookmarks("1|*").isEmpty())
        assertTrue(parseBookBookmarks(serializeBookBookmarks(listOf(BookBookmark(1, "x".repeat(61))))).isEmpty())
    }

    @Test
    fun bookSectionsRoundTripPersianTitlesAndSortByStartPage() {
        val sections = listOf(
            BookSection(12, 19, "فصل سوم"),
            BookSection(2, 5, "درس اول"),
            BookSection(6, 11, "درس دوم")
        )
        assertEquals(
            listOf(
                BookSection(2, 5, "درس اول"),
                BookSection(6, 11, "درس دوم"),
                BookSection(12, 19, "فصل سوم")
            ),
            parseBookSections(serializeBookSections(sections))
        )
    }

    @Test
    fun bookSectionUpsertReplacesSameStartPageAndEnforcesLimit() {
        val initial = listOf(BookSection(1, 4, "مقدمه"), BookSection(5, 9, "درس"))
        assertEquals(
            listOf(BookSection(1, 4, "مقدمه"), BookSection(5, 10, "درس اصلاح‌شده")),
            upsertBookSection(initial, BookSection(5, 10, "درس اصلاح‌شده"))
        )
        val maximum = (1..MAX_BOOK_SECTIONS).map { BookSection(it * 2, it * 2 + 1, "بخش $it") }
        assertEquals(MAX_BOOK_SECTIONS, upsertBookSection(maximum, BookSection(500, 501, "بخش جدید")).size)
        assertEquals("فصل اصلاح‌شده", upsertBookSection(maximum, BookSection(20, 30, "فصل اصلاح‌شده")).first { it.startPage == 20 }.title)
    }

    @Test
    fun bookSectionParserRejectsInvalidPageRangesAndTitles() {
        assertTrue(parseBookSections("0|2|Zg").isEmpty())
        assertTrue(parseBookSections("4|3|Zg").isEmpty())
        assertTrue(parseBookSections("1|2|*").isEmpty())
        assertTrue(parseBookSections(serializeBookSections(listOf(BookSection(1, 2, "x".repeat(61))))).isEmpty())
    }

    @Test
    fun sectionMetadataRoundTripsPersianGoalsAndParentNotes() {
        val entries = listOf(
            BookSectionMetadata(12, "حل مسئله‌های کسر", "با شکل و محور اعداد تمرین شود."),
            BookSectionMetadata(2, "شناخت مفهوم کسر", "ابتدا مثال‌های ساده مرور شود.")
        )
        assertEquals(
            listOf(
                BookSectionMetadata(2, "شناخت مفهوم کسر", "ابتدا مثال‌های ساده مرور شود."),
                BookSectionMetadata(12, "حل مسئله‌های کسر", "با شکل و محور اعداد تمرین شود.")
            ),
            parseBookSectionMetadata(serializeBookSectionMetadata(entries))
        )
    }

    @Test
    fun sectionMetadataUpsertReplacesAndEmptyEntryRemovesSavedNote() {
        val initial = listOf(BookSectionMetadata(1, "هدف اول", "یادداشت اول"))
        assertEquals(
            listOf(BookSectionMetadata(1, "هدف تازه", "یادداشت تازه")),
            upsertBookSectionMetadata(initial, BookSectionMetadata(1, "هدف تازه", "یادداشت تازه"))
        )
        assertTrue(
            upsertBookSectionMetadata(initial, BookSectionMetadata(1, "", "")).isEmpty()
        )
    }

    @Test
    fun sectionMetadataEnforcesTextLengthsAndSectionLimit() {
        val maximum = (1..MAX_BOOK_SECTIONS).map { BookSectionMetadata(it, "هدف $it", "یادداشت $it") }
        assertEquals(
            MAX_BOOK_SECTIONS,
            upsertBookSectionMetadata(maximum, BookSectionMetadata(MAX_BOOK_SECTIONS + 1, "هدف تازه", "یادداشت")).size
        )
        assertTrue(parseBookSectionMetadata(serializeBookSectionMetadata(listOf(BookSectionMetadata(1, "گ".repeat(101), "یادداشت")))).isEmpty())
        assertTrue(parseBookSectionMetadata(serializeBookSectionMetadata(listOf(BookSectionMetadata(1, "هدف", "ی".repeat(501))))).isEmpty())
        assertTrue(parseBookSectionMetadata("1|*|*").isEmpty())
    }

    @Test
    fun accuracyIsBoundedAndHandlesEmptyHistory() {
        assertEquals(0, calculateAccuracyPercent(0, 0))
        assertEquals(50, calculateAccuracyPercent(1, 2))
        assertEquals(100, calculateAccuracyPercent(5, 5))
        assertEquals(0, calculateAccuracyPercent(-1, 5))
        assertEquals(100, calculateAccuracyPercent(8, 5))
    }

    @Test
    fun allTwentyEightSampleQuestionsHaveSpecificAvaHints() {
        val prompts = listOf(
            "۲۴ مهره را بین ۴ گروه مساوی تقسیم می‌کنیم. سهم هر گروه چند مهره است؟",
            "حاصل ۶ × ۷ کدام است؟",
            "حاصل ۳۴۵ + ۱۲۸ چند می‌شود؟",
            "محیط مستطیلی با طول ۶ و عرض ۳ سانتی‌متر چند سانتی‌متر است؟",
            "در پایان یک جمله خبری معمولاً کدام نشانه می‌آید؟",
            "هم‌معنی واژه «شاد» کدام است؟",
            "سارا به گل‌ها آب داد تا شاداب بمانند. چرا به گل‌ها آب داد؟",
            "املای درست کدام واژه است؟",
            "کدام جمله نشانه‌گذاری درست‌تری دارد؟",
            "کدام ترتیب یک جمله درست می‌سازد؟",
            "برای نشان دادن شگفتی در پایان جمله کدام نشانه مناسب‌تر است؟",
            "کدام شکل نوشتن درست‌تر است؟",
            "تبدیل آب مایع به بخار بر اثر گرما چه نام دارد؟",
            "بیشتر آب مورد نیاز گیاه از کدام بخش وارد آن می‌شود؟",
            "آهن‌ربا کدام ماده را جذب می‌کند؟",
            "آب هنگام یخ زدن به چه حالتی تبدیل می‌شود؟",
            "برای نمایش ساده مکان‌ها از دید بالا از چه چیزی استفاده می‌کنیم؟",
            "در بسیاری از نقشه‌ها جهت شمال در کدام سمت قرار می‌گیرد؟",
            "کدام رفتار به حفظ اموال عمومی کمک می‌کند؟",
            "برای پیدا کردن نشانی یک مکان در شهر کدام مورد کمک بیشتری می‌کند؟",
            "کدام رفتار نمونه‌ای از راستگویی است؟",
            "پیش از شروع یک کار خوب، یاد خدا چه کمکی می‌کند؟",
            "کدام رفتار هنگام خواندن قرآن مناسب‌تر است؟",
            "اگر دوستی اشتباه کرد، کدام رفتار با مهربانی سازگارتر است؟",
            "وسیله‌ای را از دوستت امانت گرفته‌ای؛ چه کار درست است؟",
            "وقتی کسی به کمک نیاز دارد، کدام کار بهتر است؟",
            "کدام رفتار نشانه احترام به پدر و مادر است؟",
            "اگر قولی می‌دهیم، بهتر است چه کنیم؟"
        )
        val hints = prompts.map { learningHintForQuestion(it) }
        assertEquals(28, hints.size)
        assertTrue(hints.all { it.isNotBlank() && it != GENERIC_LEARNING_HINT })
    }

    @Test
    fun unknownPromptGetsSafeGenericAvaHint() {
        assertEquals(GENERIC_LEARNING_HINT, learningHintForQuestion("پرسش ناشناخته"))
    }

    @Test
    fun questionHintIsAClueRatherThanTheNumericAnswer() {
        val hint = learningHintForQuestion("۲۴ مهره را بین ۴ گروه مساوی تقسیم می‌کنیم. سهم هر گروه چند مهره است؟")
        assertTrue(hint.contains("تقسیم"))
        assertFalse(hint.contains("۶"))
    }

    @Test
    fun mistakeRecordsRoundTripPersianTextAndNewestFirst() {
        val entries = listOf(
            MistakeRecord("ریاضی", "سؤال اول", 2, 200L),
            MistakeRecord("فارسی", "سؤال دوم", 1, 100L)
        )
        assertEquals(entries, parseMistakeRecords(serializeMistakeRecords(entries)))
        assertEquals("سؤال اول", parseMistakeRecords(serializeMistakeRecords(entries)).first().questionPrompt)
    }

    @Test
    fun wrongAnswersAreStoredAndRepeatedErrorsIncrementTheirCounter() {
        val first = applyQuestionOutcomes(
            emptyList(),
            "ریاضی",
            listOf(QuestionOutcome("حاصل ۶ × ۷ کدام است؟", false)),
            1_000L
        )
        assertEquals(1, first.size)
        assertEquals(1, first.single().wrongAttempts)
        assertEquals(1_000L, first.single().lastWrongAt)

        val second = applyQuestionOutcomes(
            first,
            "ریاضی",
            listOf(QuestionOutcome("حاصل ۶ × ۷ کدام است؟", false)),
            2_000L
        )
        assertEquals(2, second.single().wrongAttempts)
        assertEquals(2_000L, second.single().lastWrongAt)
    }

    @Test
    fun correctReviewAnswerRemovesOnlyTheMatchingMistake() {
        val initial = listOf(
            MistakeRecord("ریاضی", "سؤال کسر", 3, 300L),
            MistakeRecord("فارسی", "سؤال واژه", 1, 200L)
        )
        val updated = applyQuestionOutcomes(
            initial,
            "ریاضی",
            listOf(QuestionOutcome("سؤال کسر", true)),
            400L
        )
        assertEquals(listOf(initial[1]), updated)
    }

    @Test
    fun mixedSessionStoresWrongAnswersAndClearsCorrectedOnes() {
        val initial = listOf(MistakeRecord("علوم تجربی", "سؤال قدیمی", 2, 100L))
        val updated = applyQuestionOutcomes(
            initial,
            "علوم تجربی",
            listOf(
                QuestionOutcome("سؤال قدیمی", true),
                QuestionOutcome("سؤال تازه", false)
            ),
            500L
        )
        assertEquals(1, updated.size)
        assertEquals("سؤال تازه", updated.single().questionPrompt)
        assertEquals(1, updated.single().wrongAttempts)
    }

    @Test
    fun malformedAndOutOfRangeMistakeRecordsAreIgnored() {
        assertTrue(parseMistakeRecords("bad|data").isEmpty())
        assertTrue(parseMistakeRecords("MSE|cHJvbXB0|0|100").isEmpty())
        assertTrue(parseMistakeRecords("MSE|cHJvbXB0|1|-1").isEmpty())
        assertTrue(parseMistakeRecords("MSE|*|1|100").isEmpty())
    }

    @Test
    fun mistakeRecordsEnforceTextAndCollectionLimits() {
        val entries = (1..(MAX_MISTAKE_RECORDS + 20)).map { index ->
            MistakeRecord("ریاضی", "سؤال $index", 1, index.toLong())
        }
        val parsed = parseMistakeRecords(serializeMistakeRecords(entries))
        assertEquals(MAX_MISTAKE_RECORDS, parsed.size)
        assertEquals("سؤال ${MAX_MISTAKE_RECORDS + 20}", parsed.first().questionPrompt)

        val oversized = MistakeRecord("ریاضی", "سؤال".repeat(126), 1, 1L)
        assertTrue(parseMistakeRecords(serializeMistakeRecords(listOf(oversized))).isEmpty())
    }

    @Test
    fun invalidLessonOrNegativeTimeDoesNotChangeMistakeHistory() {
        val initial = listOf(MistakeRecord("ریاضی", "سؤال", 1, 100L))
        assertEquals(initial, applyQuestionOutcomes(initial, "", listOf(QuestionOutcome("سؤال", false)), 200L))
        assertEquals(initial, applyQuestionOutcomes(initial, "ریاضی", listOf(QuestionOutcome("جدید", false)), -1L))
    }
    @Test
    fun backupSettingsRoundTripPersianStringsNumbersAndStringSets() {
        val settings = listOf(
            BackupSetting("lesson", "s", listOf("علوم تجربی")),
            BackupSetting("parent_pin_failures", "i", listOf("2")),
            BackupSetting("parent_pin_lock_until", "l", listOf("123456789")),
            BackupSetting("school_online", "b", listOf("true")),
            BackupSetting("ocr_scale", "f", listOf("1.25")),
            BackupSetting("progress_ratio", "d", listOf("0.75")),
            BackupSetting("custom_tags", "ss", listOf("الف", "ب"))
        )
        assertEquals(settings.sortedBy { it.name }, decodeBackupSettings(encodeBackupSettings(settings)))
    }

    @Test
    fun backupSettingsRejectDuplicateNamesAndInvalidValues() {
        assertTrue(runCatching {
            encodeBackupSettings(
                listOf(
                    BackupSetting("same", "s", listOf("اول")),
                    BackupSetting("same", "s", listOf("دوم"))
                )
            )
        }.isFailure)
        assertTrue(runCatching {
            encodeBackupSettings(listOf(BackupSetting("invalid", "i", listOf("عدد نیست"))))
        }.isFailure)
        assertTrue(runCatching {
            decodeBackupSettings(byteArrayOf(0, 0, 0, 1, 0, 0, 0, 3, 97, 98, 99))
        }.isFailure)
    }

    @Test
    fun backupPasswordRequiresMinimumLengthLettersAndNumbers() {
        assertTrue(validateBackupPassword("growthworld2026".toCharArray()))
        assertTrue(validateBackupPassword("helloWorld12".toCharArray()))
        assertFalse(validateBackupPassword("hello123456".toCharArray()))
        assertFalse(validateBackupPassword("short1".toCharArray()))
        assertFalse(validateBackupPassword("longpasswordonly".toCharArray()))
        assertFalse(validateBackupPassword("123456789012".toCharArray()))
    }

    @Test
    fun parentReportSummarizesOutstandingMistakesByLessonAndFrequency() {
        val mistakes = listOf(
            MistakeRecord("ریاضی", "سؤال اول", 3, 100L),
            MistakeRecord("فارسی", "سؤال دوم", 1, 300L),
            MistakeRecord("ریاضی", "سؤال سوم", 2, 200L),
            MistakeRecord("علوم تجربی", "سؤال چهارم", 5, 400L)
        )
        assertEquals(
            listOf(
                MistakeLessonSummary("ریاضی", 2, 5),
                MistakeLessonSummary("علوم تجربی", 1, 5),
                MistakeLessonSummary("فارسی", 1, 1)
            ),
            summarizeMistakesByLesson(mistakes)
        )
        assertEquals(
            listOf("سؤال چهارم", "سؤال اول"),
            mostFrequentMistakes(mistakes, 2).map { it.questionPrompt }
        )
        assertTrue(mostFrequentMistakes(mistakes, 0).isEmpty())
    }

    @Test
    fun parentReportRejectsNegativeMistakeLimit() {
        assertTrue(runCatching { mostFrequentMistakes(emptyList(), -1) }.isFailure)
    }

    @Test
    fun backupCipherAuthenticatesPayloadAndRejectsWrongPasswordOrTampering() {
        val password = "safe-growth-backup-2026".toCharArray()
        val wrongPassword = "another-backup-pass-2026".toCharArray()
        val salt = ByteArray(16) { it.toByte() }
        val iv = ByteArray(12) { (it + 1).toByte() }
        val header = "MYGWBACKUP-header-v1".toByteArray()
        val plaintext = "تنظیمات کودک و کتاب‌های واردشده".toByteArray()

        try {
            val encrypted = createBackupCipher(Cipher.ENCRYPT_MODE, password, salt, iv, header).doFinal(plaintext)
            val decrypted = createBackupCipher(Cipher.DECRYPT_MODE, password, salt, iv, header).doFinal(encrypted)
            assertArrayEquals(plaintext, decrypted)

            val tampered = encrypted.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
            assertTrue(runCatching {
                createBackupCipher(Cipher.DECRYPT_MODE, password, salt, iv, header).doFinal(tampered)
            }.isFailure)
            assertTrue(runCatching {
                createBackupCipher(Cipher.DECRYPT_MODE, wrongPassword, salt, iv, header).doFinal(encrypted)
            }.isFailure)
        } finally {
            password.fill(0.toChar())
            wrongPassword.fill(0.toChar())
        }
    }

    @Test
    fun backupArchivePathValidationRejectsTraversalAndUnexpectedEntries() {
        assertTrue(isSafeBackupPath("book_123.pdf"))
        assertTrue(isSafeBackupPath("book_123_ocr/page-0001.txt"))
        assertFalse(isSafeBackupPath("../outside.txt"))
        assertFalse(isSafeBackupPath("book_123/../../outside.txt"))
        assertFalse(isSafeBackupPath("C:/outside.txt"))
        assertFalse(isSafeBackupPath("folder\\\\outside.txt"))

        assertTrue(isSafeZipEntryName("manifest.txt"))
        assertTrue(isSafeZipEntryName("preferences.bin"))
        assertTrue(isSafeZipEntryName("books/book_123.pdf"))
        assertFalse(isSafeZipEntryName("/absolute.txt"))
        assertFalse(isSafeZipEntryName("books/../outside.txt"))
        assertFalse(isSafeZipEntryName("other/private.txt"))
    }


    @Test
    fun studyTimeIsTrackedOnlyOnLearningScreens() {
        assertTrue(isStudyTrackingPage("تمرین"))
        assertTrue(isStudyTrackingPage("مطالعه کتاب"))
        assertFalse(isStudyTrackingPage("خانه"))
        assertFalse(isStudyTrackingPage("درس‌ها"))
        assertFalse(isStudyTrackingPage("والدین"))
    }

    @Test
    fun dailyStudyPreferenceNamesValidateDatesAndSeparateCounters() {
        val date = "2026-12-21"
        assertEquals("study_seconds_2026-12-21", studySecondsPreferenceName(date))
        assertEquals("daily_practice_attempts_2026-12-21", dailyPracticeAttemptsPreferenceName(date))
        assertEquals("daily_practice_correct_2026-12-21", dailyPracticeCorrectPreferenceName(date))
        assertNotEquals(
            dailyLessonAttemptsPreferenceName(date, "ریاضی"),
            dailyLessonAttemptsPreferenceName(date, "فارسی")
        )
        assertFalse(dailyLessonAttemptsPreferenceName(date, "ریاضی").contains("ریاضی"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun studyPreferenceNameRejectsImpossibleCalendarDate() {
        studySecondsPreferenceName("2026-02-30")
    }

    @Test(expected = IllegalArgumentException::class)
    fun dailyLessonPreferenceNameRejectsBlankLessonTitle() {
        dailyLessonAttemptsPreferenceName("2026-12-21", " ")
    }

    @Test
    fun studyTimeAndDailyCountersAreBoundedAndOverflowSafe() {
        assertEquals(86_400L, addStudySecondsSafely(86_000L, 900L))
        assertEquals(86_400L, addStudySecondsSafely(Long.MAX_VALUE, Long.MAX_VALUE))
        assertEquals(0L, addStudySecondsSafely(-50L, -10L))
        assertEquals(1_000_000, addDailyCountSafely(999_990, 50))
        assertEquals(0, addDailyCountSafely(-10, -5))
    }

    @Test
    fun weeklyReportAggregatesOnlyTheSelectedDateWindow() {
        val today = LocalDate.of(2026, 12, 21)
        val records = listOf(
            DailyLearningRecord(
                date = today.minusDays(1),
                studySeconds = 1_200L,
                practiceAttempts = 4,
                correctAnswers = 3,
                lessonActivities = listOf(DailyLessonActivity("ریاضی", 4, 3))
            ),
            DailyLearningRecord(
                date = today,
                studySeconds = 300L,
                practiceAttempts = 2,
                correctAnswers = 1,
                lessonActivities = listOf(DailyLessonActivity("ریاضی", 2, 1))
            ),
            DailyLearningRecord(
                date = today.minusDays(31),
                studySeconds = 9_000L,
                practiceAttempts = 20,
                correctAnswers = 20,
                lessonActivities = listOf(DailyLessonActivity("علوم تجربی", 20, 20))
            ),
            DailyLearningRecord(
                date = today.plusDays(1),
                studySeconds = 8_000L,
                practiceAttempts = 9,
                correctAnswers = 9
            )
        )

        val report = buildLearningPeriodReport(today, 7, records)
        assertEquals(7, report.days.size)
        assertEquals(today.minusDays(6), report.days.first().date)
        assertEquals(today, report.days.last().date)
        assertEquals(1_500L, report.totalStudySeconds)
        assertEquals(6, report.practiceAttempts)
        assertEquals(4, report.correctAnswers)
        assertEquals(2, report.activeDays)
        assertEquals(
            listOf(LessonLearningSummary("ریاضی", 6, 4)),
            report.lessons
        )
    }

    @Test
    fun monthlyReportFillsMissingDaysAndClampsInvalidCorrectCounts() {
        val today = LocalDate.of(2026, 12, 21)
        val report = buildLearningPeriodReport(
            today,
            30,
            listOf(
                DailyLearningRecord(today, 90L, 3, 10),
                DailyLearningRecord(today, 30L, -2, -1)
            )
        )
        assertEquals(30, report.days.size)
        assertEquals(120L, report.totalStudySeconds)
        assertEquals(3, report.practiceAttempts)
        assertEquals(3, report.correctAnswers)
        assertEquals(1, report.activeDays)
        assertEquals(0, report.days.first().practiceAttempts)
    }

    @Test(expected = IllegalArgumentException::class)
    fun learningReportRejectsInvalidPeriodLength() {
        buildLearningPeriodReport(LocalDate.of(2026, 12, 21), 0, emptyList())
    }

    @Test
    fun studyDurationFormattingHandlesEmptyShortAndLongSessions() {
        assertEquals("0 دقیقه", formatStudyDuration(0L))
        assertEquals("کمتر از ۱ دقیقه", formatStudyDuration(45L))
        assertEquals("1 ساعت و 5 دقیقه", formatStudyDuration(3_900L))
    }


    @Test
    fun parentStudyLimitSupportsUnlimitedAndEnforcesConfiguredMinutes() {
        assertEquals(0, normalizeDailyStudyLimitMinutes(0))
        assertEquals(30, normalizeDailyStudyLimitMinutes(30))
        assertEquals(0, normalizeDailyStudyLimitMinutes(17))
        assertFalse(isDailyStudyLimitReached(0, Long.MAX_VALUE))
        assertFalse(isDailyStudyLimitReached(30, 1_799L))
        assertTrue(isDailyStudyLimitReached(30, 1_800L))
        assertTrue(isDailyStudyLimitReached(120, 7_200L))
        assertFalse(isDailyStudyLimitReached(30, -1L))
    }

    @Test
    fun practiceModesApplyDistinctHintPolicies() {
        assertEquals(PRACTICE_MODE_STANDARD, normalizePracticeMode(null))
        assertEquals(PRACTICE_MODE_STANDARD, normalizePracticeMode("نامعتبر"))
        assertTrue(showPracticeHintInitially(PRACTICE_MODE_GUIDED))
        assertFalse(showPracticeHintInitially(PRACTICE_MODE_STANDARD))
        assertFalse(showPracticeHintInitially(PRACTICE_MODE_CHALLENGE))

        assertTrue(canOpenPracticeHint(PRACTICE_MODE_GUIDED, false, false))
        assertTrue(canOpenPracticeHint(PRACTICE_MODE_STANDARD, false, false))
        assertFalse(canOpenPracticeHint(PRACTICE_MODE_CHALLENGE, false, false))
        assertFalse(canOpenPracticeHint(PRACTICE_MODE_CHALLENGE, true, true))
        assertTrue(canOpenPracticeHint(PRACTICE_MODE_CHALLENGE, true, false))
    }

    @Test
    fun speechRateIsBoundedAndInvalidValuesUseSafeDefault() {
        assertEquals(0.9f, normalizeSpeechRate(Float.NaN))
        assertEquals(0.9f, normalizeSpeechRate(Float.POSITIVE_INFINITY))
        assertEquals(0.7f, normalizeSpeechRate(0.1f))
        assertEquals(1.3f, normalizeSpeechRate(2.0f))
        assertEquals(1.1f, normalizeSpeechRate(1.1f))
    }

    @Test
    fun learningDataCleanupIncludesReportsButPreservesParentAndScheduleSettings() {
        assertTrue(isLearningDataPreferenceName("practice_count"))
        assertTrue(isLearningDataPreferenceName("correct_count"))
        assertTrue(isLearningDataPreferenceName("mistake_records_v1"))
        assertTrue(isLearningDataPreferenceName("lesson_attempt_ریاضی"))
        assertTrue(isLearningDataPreferenceName("study_seconds_2026-12-21"))
        assertTrue(isLearningDataPreferenceName("daily_lesson_correct_2026-12-21_abc"))
        assertFalse(isLearningDataPreferenceName("parent_pin_hash"))
        assertFalse(isLearningDataPreferenceName("weekly_plan"))
        assertFalse(isLearningDataPreferenceName("daily_study_limit_minutes_v1"))
        assertFalse(isLearningDataPreferenceName("speech_enabled_v1"))
        assertFalse(isLearningDataPreferenceName("book_book_123.pdf"))
    }

    @Test
    fun bookLibraryCleanupIncludesPdfAndAllBookMetadataOnly() {
        assertTrue(isBookLibraryPreferenceName("book_book_123.pdf"))
        assertTrue(isBookLibraryPreferenceName("book_last_page_book_123"))
        assertTrue(isBookLibraryPreferenceName("subject_for_book_book_123.pdf"))
        assertTrue(isBookLibraryPreferenceName("bookmark_entries_book_123"))
        assertTrue(isBookLibraryPreferenceName("sections_for_book_book_123"))
        assertTrue(isBookLibraryPreferenceName("section_metadata_for_book_book_123"))
        assertFalse(isBookLibraryPreferenceName("parent_pin_salt"))
        assertFalse(isBookLibraryPreferenceName("weekly_plan"))
        assertFalse(isBookLibraryPreferenceName("practice_count"))
        assertFalse(isBookLibraryPreferenceName("daily_study_limit_minutes_v1"))
    }

    @Test
    fun studyTimeStopsAfterTwoMinutesWithoutTouchInteraction() {
        assertEquals(5_000L, calculateActiveStudyMillis(5_000L, 0L))
        assertEquals(5_000L, calculateActiveStudyMillis(5_000L, 115_000L))
        assertEquals(1_000L, calculateActiveStudyMillis(5_000L, 119_000L))
        assertEquals(0L, calculateActiveStudyMillis(5_000L, 120_000L))
        assertEquals(0L, calculateActiveStudyMillis(5_000L, 180_000L))
    }

    @Test
    fun studyTimeInteractionWindowClampsNegativeAndInvalidIntervals() {
        assertEquals(0L, calculateActiveStudyMillis(-1L, 0L))
        assertEquals(5_000L, calculateActiveStudyMillis(5_000L, -30_000L))
        assertEquals(0L, calculateActiveStudyMillis(5_000L, 0L, -1L))
        assertEquals(2_000L, calculateActiveStudyMillis(5_000L, 0L, 2_000L))
    }

    @Test
    fun weeklyReminderSelectsTheSoonestFutureEvent() {
        val zone = ZoneId.of("Europe/Berlin")
        val now = ZonedDateTime.of(2026, 12, 23, 15, 0, 0, 0, zone)
        val items = listOf(
            WeeklyPlanItem(4, "16:00", "امروز"),
            WeeklyPlanItem(4, "14:00", "گذشته"),
            WeeklyPlanItem(5, "08:00", "فردا")
        )

        val next = nextWeeklyReminder(items, now)

        assertEquals("امروز", next?.item?.title)
        assertEquals(ZonedDateTime.of(2026, 12, 23, 16, 0, 0, 0, zone), next?.scheduledAt)
    }

    @Test
    fun weeklyReminderMovesPastOrEqualEventsToNextWeek() {
        val zone = ZoneId.of("Europe/Berlin")
        val now = ZonedDateTime.of(2026, 12, 23, 14, 0, 0, 0, zone)

        val equalTimeEvent = nextWeeklyReminder(
            listOf(WeeklyPlanItem(4, "14:00", "همین لحظه")),
            now
        )
        assertEquals("همین لحظه", equalTimeEvent?.item?.title)
        assertEquals(
            ZonedDateTime.of(2026, 12, 30, 14, 0, 0, 0, zone),
            equalTimeEvent?.scheduledAt
        )

        val nearestPastEvent = nextWeeklyReminder(
            listOf(
                WeeklyPlanItem(4, "14:00", "همین لحظه"),
                WeeklyPlanItem(4, "13:59", "گذشته")
            ),
            now
        )
        assertEquals("گذشته", nearestPastEvent?.item?.title)
        assertEquals(
            ZonedDateTime.of(2026, 12, 30, 13, 59, 0, 0, zone),
            nearestPastEvent?.scheduledAt
        )
    }

    @Test
    fun weeklyReminderSkipsInvalidItemsAndReturnsNullForEmptyPlan() {
        val now = ZonedDateTime.of(2026, 12, 23, 15, 0, 0, 0, ZoneId.of("UTC"))

        assertEquals(null, nextWeeklyReminder(emptyList(), now))
        assertEquals(
            null,
            nextWeeklyReminder(
                listOf(
                    WeeklyPlanItem(9, "16:00", "روز نامعتبر"),
                    WeeklyPlanItem(2, "25:90", "ساعت نامعتبر"),
                    WeeklyPlanItem(3, "16:00", "   ")
                ),
                now
            )
        )
    }

}
