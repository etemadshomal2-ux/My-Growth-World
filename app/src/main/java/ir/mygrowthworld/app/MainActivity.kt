package ir.mygrowthworld.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

internal val Context.dataStore by preferencesDataStore(name = "growth_world")
private val PIN_SALT = stringPreferencesKey("parent_pin_salt")
private val PIN_HASH = stringPreferencesKey("parent_pin_hash")
private val FAILURES = intPreferencesKey("parent_pin_failures")
private val LOCK_UNTIL = longPreferencesKey("parent_pin_lock_until")
private val SCHOOL_MODE = stringPreferencesKey("school_mode")
private val CUSTOM_TASKS = stringPreferencesKey("custom_tasks")
private val WEEKLY_PLAN = stringPreferencesKey("weekly_plan")
private val PRACTICE_COUNT = intPreferencesKey("practice_count")
private val CORRECT_COUNT = intPreferencesKey("correct_count")
private val MISTAKE_RECORDS = stringPreferencesKey("mistake_records_v1")
private val DAILY_STUDY_LIMIT_MINUTES = intPreferencesKey("daily_study_limit_minutes_v1")
private val PRACTICE_SUPPORT_MODE = stringPreferencesKey("practice_support_mode_v1")
private val SPEECH_ENABLED = booleanPreferencesKey("speech_enabled_v1")
private val SPEECH_RATE = floatPreferencesKey("speech_rate_v1")
private const val TASK_PREFIX = "task_"
private const val BOOK_PREFIX = "book_"
private const val BOOK_SUBJECT_PREFIX = "subject_for_book_"
private val Forest = Color(0xFF688B78)
private val Ink = Color(0xFF303A38)
private val Canvas = Color(0xFFF1F2EF)
private val Lilac = Color(0xFFEDE7F6)
private val Rose = Color(0xFFF9E5EB)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GrowthApp(applicationContext) }
    }
}

internal data class QuizQuestion(val prompt:String,val options:List<String>,val correctIndex:Int,val explanation:String,val hint:String=learningHintForQuestion(prompt))
internal fun calculateAccuracyPercent(correct:Int,total:Int):Int = if(total<=0) 0 else ((correct.coerceIn(0,total).toFloat()/total)*100).toInt()
internal fun calculateQuizScore(questions:List<QuizQuestion>,selectedAnswers:List<Int>):Int = questions.indices.count { i -> selectedAnswers.getOrNull(i)==questions[i].correctIndex }
internal fun splitPersianSpeechText(input: String, maxChunkSize: Int = 3000): List<String> {
    require(maxChunkSize > 0) { "maxChunkSize must be positive" }
    val normalized = input.replace(Regex("\\s+"), " ").trim().take(12000)
    if (normalized.isBlank()) return emptyList()
    val chunks = mutableListOf<String>()
    var remaining = normalized
    while (remaining.length > maxChunkSize) {
        var splitAt = remaining.lastIndexOf(' ', maxChunkSize)
        if (splitAt <= 0) splitAt = maxChunkSize
        chunks += remaining.substring(0, splitAt).trim()
        remaining = remaining.substring(if (splitAt < remaining.length && remaining[splitAt] == ' ') splitAt + 1 else splitAt).trimStart()
    }
    if (remaining.isNotBlank()) chunks += remaining
    return chunks
}

internal class PersianSpeechController(context: Context) {
    private val appContext = context.applicationContext
    private var engine: TextToSpeech? = null
    private var generation = 0

    var available by mutableStateOf(false)
        private set
    var status by mutableStateOf("در حال بررسی صدای فارسی گوشی…")
        private set
    var enabled by mutableStateOf(true)
        private set
    var configuredRate by mutableFloatStateOf(0.9f)
        private set

    fun configure(isEnabled: Boolean, rate: Float) {
        enabled = isEnabled
        configuredRate = normalizeSpeechRate(rate)
        if (!isEnabled) engine?.stop()
        else runCatching { engine?.setSpeechRate(configuredRate) }
    }

    init {
        initializeEngine()
    }

    private fun initializeEngine() {
        val token = ++generation
        available = false
        status = "در حال بررسی صدای فارسی گوشی…"
        engine = runCatching {
            TextToSpeech(appContext) { result ->
                if (token != generation) return@TextToSpeech
                val current = engine
                if (current == null || result != TextToSpeech.SUCCESS) {
                    available = false
                    status = "موتور گفتار گوشی آماده نیست."
                    return@TextToSpeech
                }
                val localPersianVoice = runCatching {
                    current.voices.orEmpty()
                        .filter { it.locale.language.equals("fa", ignoreCase = true) && !it.isNetworkConnectionRequired }
                        .sortedByDescending { it.locale.country.equals("IR", ignoreCase = true) }
                        .firstOrNull()
                }.getOrNull()
                if (localPersianVoice == null) {
                    available = false
                    status = "صدای فارسی آفلاین نصب نیست؛ از تنظیمات گفتار گوشی داده فارسی را نصب و دوباره بررسی کن."
                    return@TextToSpeech
                }
                val voiceResult = runCatching { current.setVoice(localPersianVoice) }.getOrDefault(TextToSpeech.ERROR)
                available = voiceResult == TextToSpeech.SUCCESS
                status = if (available) {
                    "صدای فارسی آفلاین آماده است."
                } else {
                    "صدای فارسی پیدا شد، اما موتور گوشی نتوانست آن را فعال کند."
                }
                if (available) current.setSpeechRate(configuredRate)
            }
        }.onFailure {
            available = false
            status = "راه‌اندازی موتور گفتار انجام نشد."
        }.getOrNull()
    }

    fun refresh() {
        generation++
        engine?.stop()
        engine?.shutdown()
        engine = null
        initializeEngine()
    }

    fun speak(text: String) {
        val current = engine ?: return
        if (!enabled || !available) return
        val chunks = splitPersianSpeechText(text)
        chunks.forEachIndexed { index, chunk ->
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val result = current.speak(chunk, queueMode, null, "my-growth-world-" + generation + "-" + System.nanoTime() + "-" + index)
            if (result == TextToSpeech.ERROR) {
                status = "پخش صدا از موتور گوشی با خطا روبه‌رو شد."
                available = false
                current.stop()
                return
            }
        }
    }

    fun stop() {
        engine?.stop()
    }

    fun close() {
        generation++
        engine?.stop()
        engine?.shutdown()
        engine = null
        available = false
    }
}

internal data class WeeklyPlanItem(val day: Int, val time: String, val title: String)

private const val MAX_WEEKLY_PLAN_ITEMS = 50
private const val MAX_WEEKLY_ITEMS_PER_DAY = 10

internal fun normalizeWeeklyPlanDigits(value: String): String = value.map { character ->
    when (character) {
        in '۰'..'۹' -> ('0'.code + character.code - '۰'.code).toChar()
        in '٠'..'٩' -> ('0'.code + character.code - '٠'.code).toChar()
        else -> character
    }
}.joinToString("")

internal fun normalizeWeeklyPlanTime(value: String): String {
    val normalized = normalizeWeeklyPlanDigits(value).trim()
    if (normalized.length == 4 && normalized.all { it in '0'..'9' }) {
        return normalized.substring(0, 2) + ":" + normalized.substring(2)
    }
    return normalized
}

internal fun isValidWeeklyPlanTime(value: String): Boolean {
    val normalized = normalizeWeeklyPlanTime(value)
    if (normalized.length != 5 || normalized[2] != ':') return false
    val hour = normalized.substring(0, 2).toIntOrNull() ?: return false
    val minute = normalized.substring(3, 5).toIntOrNull() ?: return false
    return hour in 0..23 && minute in 0..59
}

internal fun parseWeeklyPlan(serialized: String): List<WeeklyPlanItem> =
    serialized.lineSequence().take(MAX_WEEKLY_PLAN_ITEMS).mapNotNull { line ->
        val parts = line.split('|', limit = 3)
        if (parts.size != 3) return@mapNotNull null
        val day = parts[0].toIntOrNull() ?: return@mapNotNull null
        val time = normalizeWeeklyPlanTime(parts[1])
        if (day !in 0..6 || !isValidWeeklyPlanTime(time)) return@mapNotNull null
        val title = runCatching {
            String(Base64.getUrlDecoder().decode(parts[2]), Charsets.UTF_8).trim()
        }.getOrNull() ?: return@mapNotNull null
        if (title.isBlank() || title.length > 60) return@mapNotNull null
        WeeklyPlanItem(day, time, title)
    }.distinct().sortedWith(compareBy<WeeklyPlanItem> { it.day }.thenBy { it.time }.thenBy { it.title }).toList()

internal fun serializeWeeklyPlan(items: List<WeeklyPlanItem>): String =
    items.asSequence()
        .map { it.copy(time = normalizeWeeklyPlanTime(it.time), title = it.title.trim()) }
        .filter { it.day in 0..6 && isValidWeeklyPlanTime(it.time) && it.title.isNotBlank() && it.title.length <= 60 }
        .distinct()
        .take(MAX_WEEKLY_PLAN_ITEMS)
        .joinToString("\n") { item ->
            val encodedTitle = Base64.getUrlEncoder().withoutPadding().encodeToString(item.title.toByteArray(Charsets.UTF_8))
            item.day.toString() + "|" + item.time + "|" + encodedTitle
        }

internal data class BookEntry(val filename: String, val title: String, val subject: String)

internal data class BookBookmark(val page: Int, val title: String)

internal data class BookSection(val startPage: Int, val endPage: Int, val title: String)

internal data class BookSectionMetadata(
    val startPage: Int,
    val learningGoal: String,
    val parentNote: String
)

internal fun parseBookSectionMetadata(serialized: String): List<BookSectionMetadata> =
    serialized.lineSequence().take(MAX_BOOK_SECTIONS).mapNotNull { line ->
        val parts = line.split('|', limit = 3)
        if (parts.size != 3) return@mapNotNull null
        val page = parts[0].toIntOrNull() ?: return@mapNotNull null
        if (page < 1) return@mapNotNull null
        val goal = runCatching { String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8).trim() }.getOrNull()
            ?: return@mapNotNull null
        val note = runCatching { String(Base64.getUrlDecoder().decode(parts[2]), Charsets.UTF_8).trim() }.getOrNull()
            ?: return@mapNotNull null
        if (goal.length > 100 || note.length > 500 || (goal.isBlank() && note.isBlank())) return@mapNotNull null
        BookSectionMetadata(page, goal, note)
    }.distinctBy { it.startPage }.sortedBy { it.startPage }.toList()

internal fun upsertBookSectionMetadata(
    entries: List<BookSectionMetadata>,
    entry: BookSectionMetadata
): List<BookSectionMetadata> {
    if (entry.startPage < 1 || entry.learningGoal.length > 100 || entry.parentNote.length > 500) return entries
    val current = entries.filterNot { it.startPage == entry.startPage }
    if (entry.learningGoal.isBlank() && entry.parentNote.isBlank()) return current.sortedBy { it.startPage }
    if (current.size >= MAX_BOOK_SECTIONS) return current.sortedBy { it.startPage }
    return (current + entry.copy(learningGoal = entry.learningGoal.trim(), parentNote = entry.parentNote.trim()))
        .distinctBy { it.startPage }
        .sortedBy { it.startPage }
}

internal fun serializeBookSectionMetadata(entries: List<BookSectionMetadata>): String =
    entries.asSequence()
        .filter { it.startPage >= 1 && it.learningGoal.length <= 100 && it.parentNote.length <= 500 && (it.learningGoal.isNotBlank() || it.parentNote.isNotBlank()) }
        .distinctBy { it.startPage }
        .take(MAX_BOOK_SECTIONS)
        .sortedBy { it.startPage }
        .joinToString("\n") { entry ->
            val goal = Base64.getUrlEncoder().withoutPadding().encodeToString(entry.learningGoal.trim().toByteArray(Charsets.UTF_8))
            val note = Base64.getUrlEncoder().withoutPadding().encodeToString(entry.parentNote.trim().toByteArray(Charsets.UTF_8))
            entry.startPage.toString() + "|" + goal + "|" + note
        }

internal const val MAX_BOOK_SECTIONS = 100

internal fun parseBookSections(serialized: String): List<BookSection> =
    serialized.lineSequence().take(MAX_BOOK_SECTIONS).mapNotNull { line ->
        val parts = line.split('|', limit = 3)
        if (parts.size != 3) return@mapNotNull null
        val start = parts[0].toIntOrNull() ?: return@mapNotNull null
        val end = parts[1].toIntOrNull() ?: return@mapNotNull null
        if (start < 1 || end < start) return@mapNotNull null
        val title = runCatching {
            String(Base64.getUrlDecoder().decode(parts[2]), Charsets.UTF_8).trim()
        }.getOrNull() ?: return@mapNotNull null
        if (title.isBlank() || title.length > 60) return@mapNotNull null
        BookSection(start, end, title)
    }.distinctBy { it.startPage }.sortedBy { it.startPage }.toList()

internal fun upsertBookSection(sections: List<BookSection>, section: BookSection): List<BookSection> {
    if (section.startPage < 1 || section.endPage < section.startPage || section.title.isBlank() || section.title.length > 60) return sections
    val current = sections.filterNot { it.startPage == section.startPage }
    if (current.size >= MAX_BOOK_SECTIONS) return current.sortedBy { it.startPage }
    return (current + section).distinctBy { it.startPage }.sortedBy { it.startPage }
}

internal fun serializeBookSections(sections: List<BookSection>): String =
    sections.asSequence()
        .filter { it.startPage >= 1 && it.endPage >= it.startPage && it.title.isNotBlank() && it.title.length <= 60 }
        .distinctBy { it.startPage }
        .take(MAX_BOOK_SECTIONS)
        .sortedBy { it.startPage }
        .joinToString("\n") { section ->
            val encodedTitle = Base64.getUrlEncoder().withoutPadding().encodeToString(section.title.trim().toByteArray(Charsets.UTF_8))
            section.startPage.toString() + "|" + section.endPage.toString() + "|" + encodedTitle
        }

internal fun parseBookBookmarks(serialized: String): List<BookBookmark> =
    serialized.lineSequence().take(50).mapNotNull { line ->
        val parts = line.split('|', limit = 2)
        if (parts.size != 2) return@mapNotNull null
        val page = parts[0].toIntOrNull() ?: return@mapNotNull null
        if (page < 1) return@mapNotNull null
        val title = runCatching {
            String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8).trim()
        }.getOrNull() ?: return@mapNotNull null
        if (title.isBlank() || title.length > 60) return@mapNotNull null
        BookBookmark(page, title)
    }.distinctBy { it.page }.sortedBy { it.page }.toList()

internal fun upsertBookBookmark(bookmarks: List<BookBookmark>, bookmark: BookBookmark): List<BookBookmark> {
    if (bookmark.page < 1 || bookmark.title.isBlank() || bookmark.title.length > 60) return bookmarks
    val current = bookmarks.filterNot { it.page == bookmark.page }
    if (current.size >= 50) return current.sortedBy { it.page }
    return (current + bookmark).distinctBy { it.page }.sortedBy { it.page }
}

internal fun serializeBookBookmarks(bookmarks: List<BookBookmark>): String =
    bookmarks.asSequence()
        .filter { it.page >= 1 && it.title.isNotBlank() && it.title.length <= 60 }
        .distinctBy { it.page }
        .take(50)
        .sortedBy { it.page }
        .joinToString("\n") { bookmark ->
            val encodedTitle = Base64.getUrlEncoder().withoutPadding().encodeToString(bookmark.title.trim().toByteArray(Charsets.UTF_8))
            bookmark.page.toString() + "|" + encodedTitle
        }

internal const val UNASSIGNED_BOOK_SUBJECT = "بدون دسته‌بندی"
internal val bookSubjectNames = listOf(
    "آموزش قرآن",
    "هدیه‌های آسمان",
    "فارسی",
    "نگارش فارسی",
    "ریاضی",
    "علوم تجربی",
    "مطالعات اجتماعی"
)

internal fun normalizeBookSubject(value: String): String =
    if (value in bookSubjectNames) value else UNASSIGNED_BOOK_SUBJECT

internal fun filterBooksBySubject(books: List<BookEntry>, subject: String): List<BookEntry> =
    if (subject == "همه") books else books.filter { normalizeBookSubject(it.subject) == normalizeBookSubject(subject) }

private data class Lesson(val title:String,val description:String,val icon:String,val questions:List<QuizQuestion>)
private fun q(prompt:String,choices:String,correct:Int,explanation:String)=QuizQuestion(prompt,choices.split("|"),correct,explanation)
private fun lesson(title:String,description:String,icon:String,vararg questions:QuizQuestion)=Lesson(title,description,icon,questions.toList())
private val lessons=listOf(
 lesson("ریاضی","عددها، عملیات و حل مسئله","🔢",
  q("۲۴ مهره را بین ۴ گروه مساوی تقسیم می‌کنیم. سهم هر گروه چند مهره است؟","۴|۶|۸|۱۲",1,"چون ۴ × ۶ = ۲۴، سهم هر گروه ۶ مهره است."),
  q("حاصل ۶ × ۷ کدام است؟","۳۶|۴۲|۴۸|۵۴",1,"شش دسته هفت‌تایی برابر با ۴۲ است."),
  q("حاصل ۳۴۵ + ۱۲۸ چند می‌شود؟","۴۶۳|۴۷۳|۴۸۳|۴۹۳",1,"۳۴۵ + ۱۰۰ = ۴۴۵ و با افزودن ۲۸، حاصل ۴۷۳ می‌شود."),
  q("محیط مستطیلی با طول ۶ و عرض ۳ سانتی‌متر چند سانتی‌متر است؟","۹|۱۲|۱۸|۲۴",2,"محیط مستطیل برابر ۲ × (۶ + ۳) و برابر ۱۸ سانتی‌متر است.")
 ),
 lesson("فارسی","خواندن، درک متن و واژه‌آموزی","📚",
  q("در پایان یک جمله خبری معمولاً کدام نشانه می‌آید؟","؟|!|؛|.",3,"جمله خبری معمولاً با نقطه پایان می‌یابد."),
  q("هم‌معنی واژه «شاد» کدام است؟","غمگین|خوشحال|خسته|نگران",1,"شاد و خوشحال معنی نزدیک و یکسانی دارند."),
  q("سارا به گل‌ها آب داد تا شاداب بمانند. چرا به گل‌ها آب داد؟","برای شاداب ماندن|برای کوتاه شدن|برای خشک شدن|برای تغییر رنگ",0,"در متن گفته شده است که سارا برای شاداب ماندن گل‌ها به آن‌ها آب داد."),
  q("املای درست کدام واژه است؟","مسول|مسئول|مسعول|مسئل",1,"شکل درست نوشتن این واژه «مسئول» است.")
 ),
 lesson("نگارش فارسی","جمله‌سازی، بندنویسی و درست‌نویسی","✍️",
  q("کدام جمله نشانه‌گذاری درست‌تری دارد؟","امروز به مدرسه رفتم.|امروز به مدرسه رفتم؟|امروز به مدرسه رفتم؛|امروز به مدرسه رفتم،",0,"جمله خبری کامل معمولاً با نقطه پایان می‌یابد."),
  q("کدام ترتیب یک جمله درست می‌سازد؟","کتاب من خواندم را|من کتاب را خواندم|خواندم را من کتاب|را کتاب خواندم من",1,"در جمله «من کتاب را خواندم» واژه‌ها ترتیب طبیعی و معنای روشنی دارند."),
  q("برای نشان دادن شگفتی در پایان جمله کدام نشانه مناسب‌تر است؟","،|؛|!|.",2,"علامت تعجب برای نشان دادن شگفتی، شادی یا احساس قوی به کار می‌رود."),
  q("کدام شکل نوشتن درست‌تر است؟","می روم|میروم|می‌روم|می  روم",2,"در این فعل، «می» و بخش بعدی با نیم‌فاصله نوشته می‌شوند.")
 ),
 lesson("علوم تجربی","مشاهده، پرسش و آزمایش","🔬",
  q("تبدیل آب مایع به بخار بر اثر گرما چه نام دارد؟","انجماد|تبخیر|ذوب|میعان",1,"در تبخیر، آب مایع به بخار آب تبدیل می‌شود."),
  q("بیشتر آب مورد نیاز گیاه از کدام بخش وارد آن می‌شود؟","گل|برگ|ریشه|میوه",2,"ریشه آب و مواد محلول را از خاک جذب می‌کند."),
  q("آهن‌ربا کدام ماده را جذب می‌کند؟","چوب|کاغذ|آهن|شیشه",2,"آهن یکی از موادی است که جذب آهن‌ربا می‌شود."),
  q("آب هنگام یخ زدن به چه حالتی تبدیل می‌شود؟","گاز|جامد|بخار|نمک",1,"یخ زدن یا انجماد، تبدیل مایع به جامد است.")
 ),
 lesson("مطالعات اجتماعی","خانه، مدرسه و جامعه","🌍",
  q("برای نمایش ساده مکان‌ها از دید بالا از چه چیزی استفاده می‌کنیم؟","نقشه|ساعت|دماسنج|خط‌کش",0,"نقشه، نمایش ساده و کوچک‌شده مکان‌هاست."),
  q("در بسیاری از نقشه‌ها جهت شمال در کدام سمت قرار می‌گیرد؟","پایین|بالا|چپ|راست",1,"در شیوه رایج نمایش نقشه، شمال در بالای نقشه نشان داده می‌شود؛ راهنمای همان نقشه را هم باید دید."),
  q("کدام رفتار به حفظ اموال عمومی کمک می‌کند؟","نوشتن روی دیوار|شکستن نیمکت|تمیز نگه داشتن پارک|آسیب زدن به وسایل",2,"وسایل عمومی برای استفاده همه هستند و باید از آن‌ها مراقبت کنیم."),
  q("برای پیدا کردن نشانی یک مکان در شهر کدام مورد کمک بیشتری می‌کند؟","نقشه شهر|دفتر نقاشی|تقویم|ترازو",0,"نقشه شهر جای خیابان‌ها و مکان‌های مهم را نشان می‌دهد.")
 ),
 lesson("آموزش قرآن","روخوانی و اندیشه در پیام‌ها","🌱",
  q("کدام رفتار نمونه‌ای از راستگویی است؟","پنهان کردن اشتباه|گفتن حقیقت با ادب|سرزنش دوست|قول بی‌عمل",1,"راستگویی یعنی حقیقت را درست و با ادب بیان کنیم."),
  q("پیش از شروع یک کار خوب، یاد خدا چه کمکی می‌کند؟","یادآوری نیت خوب|فراموش کردن مسئولیت|عجله بی‌دلیل|آسیب به دیگران",0,"یاد خدا می‌تواند نیت انسان را به انجام کار درست و خوب نزدیک کند."),
  q("کدام رفتار هنگام خواندن قرآن مناسب‌تر است؟","بی‌احترامی|عجله و بازی|آرامش و احترام|بلند صحبت کردن",2,"خواندن قرآن با آرامش و احترام انجام می‌شود."),
  q("اگر دوستی اشتباه کرد، کدام رفتار با مهربانی سازگارتر است؟","مسخره کردن|کمک و راهنمایی محترمانه|قهر همیشگی|خبرسازی",1,"راهنمایی محترمانه به دوست کمک می‌کند اشتباه خود را بهتر بشناسد.")
 ),
 lesson("هدیه‌های آسمان","مهربانی، مسئولیت و ارزش‌ها","💛",
  q("وسیله‌ای را از دوستت امانت گرفته‌ای؛ چه کار درست است؟","برای همیشه نگه دارم|سالم و به‌موقع برگردانم|به دیگری بدهم|فراموش کنم",1,"امانت‌داری یعنی از وسیله مراقبت کنیم و آن را به صاحبش برگردانیم."),
  q("وقتی کسی به کمک نیاز دارد، کدام کار بهتر است؟","بی‌تفاوتی|تمسخر|کمک در حد توان|دور شدن",2,"کمک کردن در حد توان نشانه مهربانی و مسئولیت‌پذیری است."),
  q("کدام رفتار نشانه احترام به پدر و مادر است؟","گوش دادن و صحبت مؤدبانه|فریاد زدن|بی‌توجهی عمدی|آسیب زدن به وسایل",0,"گفت‌وگوی مؤدبانه و توجه به سخن والدین از نشانه‌های احترام است."),
  q("اگر قولی می‌دهیم، بهتر است چه کنیم؟","آن را فراموش کنیم|به آن عمل کنیم|قول دیگری بدهیم|دیگران را سرزنش کنیم",1,"وفای به قول یعنی تا جایی که می‌توانیم به وعده خود عمل کنیم.")
 )
)
private val tasks = listOf("صبحانه و آماده شدن", "رفتن به مدرسه", "ناهار و استراحت", "بازی و تحرک آزاد", "انجام تکالیف مدرسه", "تمرین کوتاه با آوا", "آماده‌سازی کیف فردا", "خواب به‌موقع")
private val onlineTasks = listOf("صبحانه و آماده‌سازی فضای درس", "بررسی اینترنت، شارژ و وسایل", "ورود به کلاس آنلاین", "استراحت چشم و حرکت بین کلاس‌ها", "ناهار و استراحت", "مرور درس‌های آنلاین", "انجام و ارسال تکالیف", "بازی و آماده‌سازی فردا")
internal fun defaultTasksForMode(mode: String): List<String> = if (mode.equals("آنلاین", ignoreCase = true)) onlineTasks else tasks
internal fun dailyTaskPreferenceName(date: String, mode: String, task: String): String {
    val modeKey = if (mode.equals("آنلاین", ignoreCase = true)) "online" else "in_person"
    return TASK_PREFIX + date + "_" + modeKey + "_" + task
}
private val weekDayNames = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")

@Composable
private fun GrowthApp(context: Context) {
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val speech = remember(context.applicationContext) { PersianSpeechController(context.applicationContext) }
    var speechInstallMessage by remember { mutableStateOf("") }
    DisposableEffect(speech) {
        onDispose { speech.close() }
    }
    val openSpeechDataSettings: () -> Unit = {
        runCatching {
            context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            speechInstallMessage = ""
        }.onFailure {
            speechInstallMessage = "تنظیمات نصب داده گفتار در این گوشی در دسترس نیست."
        }
        Unit
    }
    val prefs by context.dataStore.data.collectAsState(initial = emptyPreferences())
    LaunchedEffect(prefs[SPEECH_ENABLED], prefs[SPEECH_RATE]) {
        speech.configure(prefs[SPEECH_ENABLED] ?: true, prefs[SPEECH_RATE] ?: 0.9f)
    }
    var page by remember { mutableStateOf("خانه") }
    var appInForeground by remember { mutableStateOf(false) }
    var lastUserInteractionElapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var unlocked by remember { mutableStateOf(false) }
    var lesson by remember { mutableStateOf(lessons.first()) }
    var reviewMode by remember { mutableStateOf(false) }
    var selectedBook by remember { mutableStateOf<Pair<String, String>?>(null) }
    var bookMessage by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var backupPassword by remember { mutableStateOf("") }
    var backupConfirm by remember { mutableStateOf("") }
    var selectedBackupUri by remember { mutableStateOf<Uri?>(null) }
    var backupMessage by remember { mutableStateOf("") }
    var backupBusy by remember { mutableStateOf(false) }
    var backupPickerActive by remember { mutableStateOf(false) }
    var dataManagementMessage by remember { mutableStateOf("") }
    var dataManagementBusy by remember { mutableStateOf(false) }
    var studyLimitMessage by remember { mutableStateOf("") }
    var reminderPermissionMessage by remember { mutableStateOf("") }
    var reminderPermissionRequestPending by remember { mutableStateOf(false) }
    val weeklyReminderPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val shouldEnable = reminderPermissionRequestPending
        reminderPermissionRequestPending = false
        if (shouldEnable) {
            if (granted) {
                reminderPermissionMessage = ""
                scope.launch {
                    context.dataStore.edit { it[WEEKLY_REMINDERS_ENABLED] = true }
                }
            } else {
                reminderPermissionMessage = "مجوز اعلان داده نشد؛ برای فعال‌سازی یادآوری، مجوز اعلان برنامه را در تنظیمات Android روشن کن."
            }
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) appInForeground = true
            if (event == Lifecycle.Event.ON_PAUSE) appInForeground = false
            if (event == Lifecycle.Event.ON_STOP) speech.stop()
            if (event == Lifecycle.Event.ON_STOP && (page.startsWith("والدین") || page == "پشتیبان" || page == "مدیریت داده‌ها") && !backupPickerActive) {
                unlocked = false
                page = "خانه"
                pin = ""
                confirm = ""
                backupPassword = ""
                backupConfirm = ""
                selectedBackupUri = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(page, appInForeground) {
        if (isStudyTrackingPage(page) && appInForeground) {
            var pendingSeconds = 0L
            var lastElapsedRealtime = SystemClock.elapsedRealtime()
            lastUserInteractionElapsed = lastElapsedRealtime

            suspend fun flushStudyTime() {
                val secondsToSave = pendingSeconds
                if (secondsToSave <= 0L) return
                val dateKey = java.time.LocalDate.now().toString()
                withContext(NonCancellable) {
                    context.dataStore.edit { preferences ->
                        val key = longPreferencesKey(studySecondsPreferenceName(dateKey))
                        preferences[key] = addStudySecondsSafely(preferences[key] ?: 0L, secondsToSave)
                    }
                    pendingSeconds = 0L
                }
            }

            suspend fun collectAndSaveActiveTime(nowElapsedRealtime: Long, forceFlush: Boolean = false) {
                val elapsedMillis = (nowElapsedRealtime - lastElapsedRealtime).coerceAtLeast(0L)
                val idleAtIntervalStart = (lastElapsedRealtime - lastUserInteractionElapsed).coerceAtLeast(0L)
                val activeMillis = calculateActiveStudyMillis(elapsedMillis, idleAtIntervalStart)
                pendingSeconds += activeMillis / 1_000L
                lastElapsedRealtime = nowElapsedRealtime
                if (forceFlush || pendingSeconds >= 15L || activeMillis < elapsedMillis) {
                    flushStudyTime()
                }
            }

            try {
                while (true) {
                    delay(5_000L)
                    collectAndSaveActiveTime(SystemClock.elapsedRealtime())
                }
            } finally {
                collectAndSaveActiveTime(SystemClock.elapsedRealtime(), forceFlush = true)
            }
        }
    }

    var lockTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(prefs[LOCK_UNTIL]) {
        val remaining = (prefs[LOCK_UNTIL] ?: 0L) - System.currentTimeMillis()
        if (remaining > 0) delay(remaining)
        lockTick++
    }
    val todayDate = java.time.LocalDate.now()
    val today = todayDate.toString()
    val dailyStudyLimitMinutes = normalizeDailyStudyLimitMinutes(prefs[DAILY_STUDY_LIMIT_MINUTES] ?: 0)
    val todayStudySeconds = prefs[longPreferencesKey(studySecondsPreferenceName(today))] ?: 0L
    val practiceSupportMode = normalizePracticeMode(prefs[PRACTICE_SUPPORT_MODE])
    LaunchedEffect(today) {
        studyLimitMessage = ""
    }
    LaunchedEffect(page, dailyStudyLimitMinutes, todayStudySeconds, today) {
        if (isStudyTrackingPage(page) && isDailyStudyLimitReached(dailyStudyLimitMinutes, todayStudySeconds)) {
            speech.stop()
            page = "خانه"
            studyLimitMessage = "زمان آموزشی امروز به سقف ${dailyStudyLimitMinutes} دقیقه‌ای که والدین تعیین کرده‌اند رسیده است. برای ادامه، با والدین هماهنگ کن."
        }
    }
    val mode = prefs[SCHOOL_MODE] ?: "حضوری"
    val defaultTasks = defaultTasksForMode(mode)
    val customTasks = (prefs[CUSTOM_TASKS] ?: "").split("\n").map { it.trim() }.filter { it.isNotBlank() }.distinct().filter { it !in defaultTasks }
    val scheduleTasks = defaultTasks + customTasks
    val weeklyPlan = remember(prefs[WEEKLY_PLAN]) { parseWeeklyPlan(prefs[WEEKLY_PLAN] ?: "") }
    val weeklyRemindersEnabled = prefs[WEEKLY_REMINDERS_ENABLED] ?: false
    val weeklyReminderStatus = reminderPermissionMessage.ifBlank {
        weeklyReminderPermissionStatus(context, weeklyRemindersEnabled)
    }
    LaunchedEffect(weeklyPlan, weeklyRemindersEnabled, appInForeground) {
        if (appInForeground) {
            WeeklyReminderScheduler.refresh(context, weeklyPlan, weeklyRemindersEnabled)
        }
    }
    val mistakeRecords = remember(prefs[MISTAKE_RECORDS]) { parseMistakeRecords(prefs[MISTAKE_RECORDS] ?: "") }
    val validMistakeRecords = mistakeRecords.filter { record ->
        lessons.firstOrNull { it.title == record.lessonTitle }?.questions?.any { it.prompt == record.questionPrompt } == true
    }
    val todayWeekday = (java.time.LocalDate.now().dayOfWeek.value + 1) % 7
    val hasPin = !prefs[PIN_HASH].isNullOrBlank() && !prefs[PIN_SALT].isNullOrBlank()
    val lockUntil = prefs[LOCK_UNTIL] ?: 0L
    val locked = lockTick >= 0 && System.currentTimeMillis() < lockUntil
    val donePrefix = TASK_PREFIX + today + "_" + if (mode.equals("آنلاین", ignoreCase = true)) "online_" else "in_person_"
    val done = prefs.asMap().filter { it.key.name.startsWith(donePrefix) && it.value == true }.keys.map { it.name.removePrefix(donePrefix) }.toSet().intersect(scheduleTasks.toSet())
    LaunchedEffect(today, mode, scheduleTasks) {
        context.dataStore.edit { preferences ->
            val legacyPrefix = TASK_PREFIX + today + "_"
            val legacyEntries = preferences.asMap().filter { (key, _) ->
                val legacyTask = key.name.removePrefix(legacyPrefix)
                key.name.startsWith(legacyPrefix) && legacyTask in scheduleTasks
            }
            legacyEntries.forEach { (legacyKey, value) ->
                val legacyTask = legacyKey.name.removePrefix(legacyPrefix)
                val currentKey = booleanPreferencesKey(dailyTaskPreferenceName(today, mode, legacyTask))
                if (value == true && preferences[currentKey] == null) preferences[currentKey] = true
                preferences.remove(legacyKey)
            }
        }
    }
    val weeklyActivity = (0..6).map { offset ->
        val date = todayDate.minusDays(offset.toLong()).toString()
        val count = prefs.asMap().count { it.key.name.startsWith(TASK_PREFIX + date + "_") && it.value == true }
        date to count
    }
    val dailyLearningRecords = (0..29).map { offset ->
        val date = todayDate.minusDays((29 - offset).toLong())
        val dateKey = date.toString()
        val lessonActivities = lessons.mapNotNull { item ->
            val attempts = prefs[intPreferencesKey(dailyLessonAttemptsPreferenceName(dateKey, item.title))] ?: 0
            val correct = prefs[intPreferencesKey(dailyLessonCorrectPreferenceName(dateKey, item.title))] ?: 0
            if (attempts == 0 && correct == 0) null else DailyLessonActivity(item.title, attempts, correct)
        }
        DailyLearningRecord(
            date = date,
            studySeconds = prefs[longPreferencesKey(studySecondsPreferenceName(dateKey))] ?: 0L,
            practiceAttempts = prefs[intPreferencesKey(dailyPracticeAttemptsPreferenceName(dateKey))] ?: 0,
            correctAnswers = prefs[intPreferencesKey(dailyPracticeCorrectPreferenceName(dateKey))] ?: 0,
            lessonActivities = lessonActivities
        )
    }
    val weeklyLearningReport = buildLearningPeriodReport(todayDate, 7, dailyLearningRecords)
    val monthlyLearningReport = buildLearningPeriodReport(todayDate, 30, dailyLearningRecords)
    val books = prefs.asMap().mapNotNull { (key, value) ->
        if (key.name.startsWith(BOOK_PREFIX) && value is String) {
            val filename = key.name.removePrefix(BOOK_PREFIX)
            BookEntry(
                filename = filename,
                title = value,
                subject = normalizeBookSubject(prefs[stringPreferencesKey(BOOK_SUBJECT_PREFIX + filename)] ?: UNASSIGNED_BOOK_SUBJECT)
            )
        } else null
    }.sortedWith(compareBy<BookEntry> { bookSubjectNames.indexOf(it.subject).let { index -> if (index < 0) bookSubjectNames.size else index } }.thenBy { it.title })
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            bookMessage = "در حال واردسازی فایل..."
            val displayName = withContext(Dispatchers.IO) { getPdfDisplayName(context, uri) }
            val filename = "book_" + System.currentTimeMillis() + ".pdf"
            val destination = File(context.filesDir, "books/" + filename)
            val imported = withContext(Dispatchers.IO) { runCatching { copyPdfToPrivateStorage(context, uri, destination) } }
            if (imported.isSuccess) {
                context.dataStore.edit {
                    it[stringPreferencesKey(BOOK_PREFIX + filename)] = displayName
                    it[stringPreferencesKey(BOOK_SUBJECT_PREFIX + filename)] = UNASSIGNED_BOOK_SUBJECT
                }
                bookMessage = "کتاب با موفقیت و به‌صورت محلی ذخیره شد."
            } else {
                destination.delete()
                bookMessage = imported.exceptionOrNull()?.message ?: "واردسازی PDF انجام نشد."
            }
        }
    }

    val backupExportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        backupPickerActive = false
        if (uri != null) {
            val password = backupPassword.toCharArray()
            scope.launch {
                backupBusy = true
                backupMessage = "در حال ساخت پشتیبان رمزگذاری‌شده..."
                try {
                    val snapshot = context.dataStore.data.first()
                    withContext(Dispatchers.IO) {
                        val destination = context.contentResolver.openOutputStream(uri, "wt")
                            ?: throw IOException("فایل انتخاب‌شده برای نوشتن باز نشد.")
                        destination.use { output ->
                            writeEncryptedBackup(context, output, snapshot, password)
                        }
                    }
                    backupMessage = "پشتیبان رمزگذاری‌شده با موفقیت ذخیره شد. گذرواژه را جداگانه و امن نگه دار."
                    backupPassword = ""
                    backupConfirm = ""
                } catch (error: Exception) {
                    backupMessage = error.message ?: "ساخت پشتیبان انجام نشد. اگر فایل ناقص ساخته شده، آن را پاک کن."
                } finally {
                    password.fill(0.toChar())
                    backupBusy = false
                }
            }
        }
    }
    val backupImportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        backupPickerActive = false
        selectedBackupUri = uri
        backupMessage = if (uri == null) "" else "فایل پشتیبان انتخاب شد؛ برای بازیابی گذرواژه آن را وارد کن."
    }
    val startBackupExport: () -> Unit = {
        val password = backupPassword.toCharArray()
        if (!validateBackupPassword(password) || backupPassword != backupConfirm) {
            backupMessage = "برای ساخت پشتیبان، گذرواژه باید حداقل ۱۲ نویسه و شامل حرف و عدد باشد و دو ورودی یکسان باشند."
        } else {
            backupMessage = ""
            backupPickerActive = true
            backupExportPicker.launch("My-Growth-World-backup-${System.currentTimeMillis()}.mwg")
        }
        password.fill(0.toChar())
    }
    val startBackupRestore: () -> Unit = {
        val uri = selectedBackupUri
        val password = backupPassword.toCharArray()
        if (uri == null) {
            backupMessage = "ابتدا فایل پشتیبان را انتخاب کن."
        } else if (!validateBackupPassword(password)) {
            backupMessage = "گذرواژه باید حداقل ۱۲ نویسه و شامل حرف و عدد باشد."
        } else {
            scope.launch {
                backupBusy = true
                backupMessage = "در حال بررسی و بازیابی پشتیبان..."
                try {
                    withContext(Dispatchers.IO) {
                        val input = context.contentResolver.openInputStream(uri)
                            ?: throw IOException("فایل انتخاب‌شده قابل خواندن نیست.")
                        input.use { source ->
                            restoreEncryptedBackup(context, source, password) { settings ->
                                context.dataStore.edit { preferences ->
                                    preferences.clear()
                                    restoreBackupSettings(settings, preferences)
                                }
                            }
                        }
                    }
                    backupMessage = "بازیابی با موفقیت انجام شد. برنامه به فضای کودک بازمی‌گردد."
                    backupPassword = ""
                    backupConfirm = ""
                    selectedBackupUri = null
                    unlocked = false
                    page = "خانه"
                } catch (error: Exception) {
                    backupMessage = error.message ?: "بازیابی انجام نشد؛ گذرواژه یا فایل را بررسی کن."
                } finally {
                    password.fill(0.toChar())
                    backupBusy = false
                }
            }
        }
        if (uri == null || !validateBackupPassword(password)) password.fill(0.toChar())
    }
    MaterialTheme(colorScheme = lightColorScheme(primary = Forest, background = Canvas, surface = Color.White, onSurface = Ink)) {
        Scaffold(containerColor = Canvas, bottomBar = {
            NavigationBar(containerColor = Color.White) {
                listOf("خانه", "درس‌ها", "کتاب‌ها", "برنامه", "والدین").forEach { item ->
                    NavigationBarItem(
                        selected = page == item || (item == "والدین" && page.startsWith("والدین")),
                        onClick = {
                            if (item == "والدین") {
                                unlocked = false
                                page = if (hasPin) "والدین-ورود" else "والدین-راه‌اندازی"
                                pin = ""; confirm = ""; message = ""
                            } else page = if (item == "کتاب‌ها") "کتابخانه" else item
                        },
                        icon = { Icon(when (item) { "خانه" -> Icons.Default.Home; "درس‌ها" -> Icons.Default.MenuBook; "کتاب‌ها" -> Icons.Default.Book; "برنامه" -> Icons.Default.CalendarMonth; else -> Icons.Default.FamilyRestroom }, contentDescription = item) },
                        label = { Text(item, fontSize = 11.sp) }
                    )
                }
            }
        }) { padding ->
            Column(
                Modifier.fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.any { change ->
                                        change.pressed ||
                                            change.previousPressed ||
                                            change.position != change.previousPosition
                                    }
                                ) {
                                    lastUserInteractionElapsed = SystemClock.elapsedRealtime()
                                }
                            }
                        }
                    }
            ) {
                Card(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 9.dp), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(12.dp)) {
                            Text("🌱", Modifier.padding(horizontal = 10.dp, vertical = 7.dp), fontSize = 23.sp)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("دنیای رشد من", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
                            Text("هر روز یک قدم به سوی رشد", fontSize = 10.sp, color = Forest)
                        }
                        Text("آوا 🌼", color = Forest, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                when (page) {
                    "خانه" -> HomePage(
                        done.size,
                        scheduleTasks.size,
                        speech,
                        speechInstallMessage,
                        openSpeechDataSettings,
                        validMistakeRecords.size,
                        studyLimitMessage,
                        { studyLimitMessage = "" },
                        { reviewMode = true; page = "مرور اشتباه‌ها" }
                    ) {
                        lesson = it
                        reviewMode = false
                        page = "تمرین"
                    }
                    "درس‌ها" -> LessonsPage {
                        lesson = it
                        reviewMode = false
                        page = "تمرین"
                    }
                    "پشتیبان" -> if (unlocked) BackupPage(
                        password = backupPassword,
                        onPassword = { backupPassword = it.take(MAX_BACKUP_PASSWORD_LENGTH) },
                        confirmPassword = backupConfirm,
                        onConfirmPassword = { backupConfirm = it.take(MAX_BACKUP_PASSWORD_LENGTH) },
                        selectedFileName = selectedBackupUri?.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: if (selectedBackupUri != null) "فایل پشتیبان انتخاب‌شده" else "",
                        message = backupMessage,
                        busy = backupBusy,
                        onCreateBackup = startBackupExport,
                        onChooseRestore = { backupPickerActive = true; backupImportPicker.launch(arrayOf("*/*")) },
                        onRestore = startBackupRestore,
                        onBack = {
                            backupPassword = ""
                            backupConfirm = ""
                            selectedBackupUri = null
                            backupMessage = ""
                            page = "والدین"
                        }
                    ) else {
                        page = "والدین-ورود"
                    }
                    "مرور اشتباه‌ها" -> MistakeReviewPage(
                        records = validMistakeRecords,
                        onSelect = { record ->
                            val sourceLesson = lessons.firstOrNull { it.title == record.lessonTitle }
                            val sourceQuestion = sourceLesson?.questions?.firstOrNull { it.prompt == record.questionPrompt }
                            if (sourceLesson != null && sourceQuestion != null) {
                                lesson = sourceLesson.copy(questions = listOf(sourceQuestion))
                                reviewMode = true
                                page = "تمرین"
                            }
                        },
                        onBack = { page = "خانه" }
                    )
                    "مدیریت داده‌ها" -> if (unlocked) DataManagementPage(
                        bookCount = books.size,
                        practiceCount = prefs[PRACTICE_COUNT] ?: 0,
                        mistakeCount = validMistakeRecords.size,
                        todayStudySeconds = todayStudySeconds,
                        message = dataManagementMessage,
                        busy = dataManagementBusy,
                        onClearLearningData = {
                            scope.launch {
                                dataManagementBusy = true
                                try {
                                    context.dataStore.edit { preferences ->
                                        val names = preferences.asMap().keys.map { it.name }
                                            .filter(::isLearningDataPreferenceName)
                                        names.forEach { name ->
                                            when {
                                                name == "mistake_records_v1" -> preferences.remove(stringPreferencesKey(name))
                                                name.startsWith("study_seconds_") -> preferences.remove(longPreferencesKey(name))
                                                else -> preferences.remove(intPreferencesKey(name))
                                            }
                                        }
                                    }
                                    dataManagementMessage = "آمار تمرین، دفتر مرور و زمان‌های ثبت‌شده پاک شدند. رمز والدین، برنامه هفتگی و کتاب‌ها دست‌نخورده باقی ماندند."
                                } catch (error: Exception) {
                                    dataManagementMessage = error.message ?: "پاک‌سازی آمار انجام نشد."
                                } finally {
                                    dataManagementBusy = false
                                }
                            }
                        },
                        onDeleteAllBooks = {
                            scope.launch {
                                dataManagementBusy = true
                                try {
                                    withContext(Dispatchers.IO) {
                                        val booksDirectory = File(context.filesDir, "books")
                                        val canonicalTarget = booksDirectory.canonicalFile
                                        val canonicalPrivateDirectory = context.filesDir.canonicalFile
                                        if (canonicalTarget.parentFile != canonicalPrivateDirectory) {
                                            throw SecurityException("مسیر کتابخانه خارج از فضای خصوصی برنامه است.")
                                        }
                                        if (booksDirectory.exists() && !booksDirectory.deleteRecursively()) {
                                            throw IOException("حذف کامل پوشه کتاب‌ها انجام نشد؛ اطلاعات فهرست حفظ شد.")
                                        }
                                    }
                                    context.dataStore.edit { preferences ->
                                        val names = preferences.asMap().keys.map { it.name }
                                            .filter(::isBookLibraryPreferenceName)
                                        names.forEach { name ->
                                            if (name.startsWith("book_last_page_")) {
                                                preferences.remove(intPreferencesKey(name))
                                            } else {
                                                preferences.remove(stringPreferencesKey(name))
                                            }
                                        }
                                    }
                                    selectedBook = null
                                    dataManagementMessage = "همه PDFهای واردشده، متن‌های OCR، نشانک‌ها و فهرست‌های کتاب حذف شدند."
                                } catch (error: Exception) {
                                    dataManagementMessage = error.message ?: "حذف کتابخانه انجام نشد."
                                } finally {
                                    dataManagementBusy = false
                                }
                            }
                        },
                        onBack = { dataManagementMessage = ""; page = "والدین" }
                    ) else {
                        page = "والدین-ورود"
                    }
                    "کتابخانه" -> BookLibraryPage(
                        books = books,
                        message = bookMessage,
                        onImport = { pdfPicker.launch(arrayOf("application/pdf")) },
                        onOpen = { selectedBook = it.filename to it.title; page = "مطالعه کتاب" },
                        onSetSubject = { filename, subject ->
                            scope.launch {
                                context.dataStore.edit {
                                    it[stringPreferencesKey(BOOK_SUBJECT_PREFIX + filename)] = normalizeBookSubject(subject)
                                }
                            }
                        },
                        onDelete = { filename ->
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    val pdfFile = File(context.filesDir, "books/" + filename)
                                    pdfFile.delete()
                                    File(pdfFile.parentFile, pdfFile.nameWithoutExtension + "_ocr").deleteRecursively()
                                }
                                context.dataStore.edit {
                                    it.remove(stringPreferencesKey(BOOK_PREFIX + filename))
                                    it.remove(stringPreferencesKey(BOOK_SUBJECT_PREFIX + filename))
                                    it.remove(intPreferencesKey("book_last_page_" + File(filename).nameWithoutExtension))
                                    it.remove(stringPreferencesKey("bookmark_entries_" + File(filename).nameWithoutExtension))
                                    it.remove(stringPreferencesKey("sections_for_book_" + File(filename).nameWithoutExtension))
                                    it.remove(stringPreferencesKey("section_metadata_for_book_" + File(filename).nameWithoutExtension))
                                }
                                if (selectedBook?.first == filename) {
                                    selectedBook = null
                                    page = "کتابخانه"
                                }
                            }
                        },
                        onOfficialSource = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://chap.sch.ir")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    )
                    "مطالعه کتاب" -> selectedBook?.let { book ->
                        PdfReaderPage(
                            context = context,
                            file = File(context.filesDir, "books/" + book.first),
                            title = book.second,
                            speech = speech,
                            canApproveQuestions = unlocked,
                            onBack = { selectedBook = null; page = "کتابخانه" }
                        )
                    } ?: run { page = "کتابخانه" }
                    "برنامه" -> SchedulePage(
                        done = done,
                        mode = mode,
                        scheduleTasks = scheduleTasks,
                        defaultTasks = defaultTasks,
                        weeklyPlan = weeklyPlan,
                        todayWeekday = todayWeekday,
                        onToggle = { task, checked ->
                            scope.launch { context.dataStore.edit { it[booleanPreferencesKey(dailyTaskPreferenceName(today, mode, task))] = checked } }
                        },
                        onAddTask = { newTask ->
                            scope.launch {
                                context.dataStore.edit {
                                    val existing = (it[CUSTOM_TASKS] ?: "").split("\n").map { value -> value.trim() }.filter { value -> value.isNotBlank() }
                                    if (newTask !in defaultTasks && newTask !in existing && existing.size < 20) {
                                        it[CUSTOM_TASKS] = (existing + newTask).joinToString("\n")
                                    }
                                }
                            }
                        },
                        onRemoveTask = { removed ->
                            scope.launch {
                                context.dataStore.edit {
                                    val existing = (it[CUSTOM_TASKS] ?: "").split("\n").map { value -> value.trim() }.filter { value -> value.isNotBlank() && value != removed }
                                    it[CUSTOM_TASKS] = existing.joinToString("\n")
                                    it.remove(booleanPreferencesKey(dailyTaskPreferenceName(today, "حضوری", removed)))
                                    it.remove(booleanPreferencesKey(dailyTaskPreferenceName(today, "آنلاین", removed)))
                                }
                            }
                        },
                        onAddWeeklyItem = { newItem ->
                            scope.launch {
                                context.dataStore.edit { preferences ->
                                    val current = parseWeeklyPlan(preferences[WEEKLY_PLAN] ?: "")
                                    val dayCount = current.count { it.day == newItem.day }
                                    if (current.size < MAX_WEEKLY_PLAN_ITEMS &&
                                        dayCount < MAX_WEEKLY_ITEMS_PER_DAY &&
                                        newItem !in current &&
                                        newItem.day in 0..6 &&
                                        isValidWeeklyPlanTime(newItem.time) &&
                                        newItem.title.isNotBlank() &&
                                        newItem.title.length <= 60
                                    ) {
                                        preferences[WEEKLY_PLAN] = serializeWeeklyPlan(current + newItem)
                                    }
                                }
                            }
                        },
                        onRemoveWeeklyItem = { removed ->
                            scope.launch {
                                context.dataStore.edit { preferences ->
                                    val current = parseWeeklyPlan(preferences[WEEKLY_PLAN] ?: "")
                                    preferences[WEEKLY_PLAN] = serializeWeeklyPlan(current.filterNot { it == removed })
                                }
                            }
                        }
                    )
                    "تمرین" -> PracticePage(lesson, speech, reviewMode, practiceSupportMode, validMistakeRecords.filter { it.lessonTitle == lesson.title }) { correct, total, outcomes ->
                        scope.launch {
                            context.dataStore.edit { preferences ->
                                preferences[PRACTICE_COUNT] = (preferences[PRACTICE_COUNT] ?: 0) + total
                                preferences[CORRECT_COUNT] = (preferences[CORRECT_COUNT] ?: 0) + correct
                                val attemptKey = intPreferencesKey("lesson_attempt_" + lesson.title)
                                val correctKey = intPreferencesKey("lesson_correct_" + lesson.title)
                                preferences[attemptKey] = (preferences[attemptKey] ?: 0) + total
                                preferences[correctKey] = (preferences[correctKey] ?: 0) + correct
                                val dateKey = java.time.LocalDate.now().toString()
                                val dailyAttemptsKey = intPreferencesKey(dailyPracticeAttemptsPreferenceName(dateKey))
                                val dailyCorrectKey = intPreferencesKey(dailyPracticeCorrectPreferenceName(dateKey))
                                val lessonDailyAttemptsKey = intPreferencesKey(dailyLessonAttemptsPreferenceName(dateKey, lesson.title))
                                val lessonDailyCorrectKey = intPreferencesKey(dailyLessonCorrectPreferenceName(dateKey, lesson.title))
                                preferences[dailyAttemptsKey] = addDailyCountSafely(preferences[dailyAttemptsKey] ?: 0, total)
                                preferences[dailyCorrectKey] = addDailyCountSafely(preferences[dailyCorrectKey] ?: 0, correct)
                                preferences[lessonDailyAttemptsKey] = addDailyCountSafely(preferences[lessonDailyAttemptsKey] ?: 0, total)
                                preferences[lessonDailyCorrectKey] = addDailyCountSafely(preferences[lessonDailyCorrectKey] ?: 0, correct)
                                val currentMistakes = parseMistakeRecords(preferences[MISTAKE_RECORDS] ?: "")
                                preferences[MISTAKE_RECORDS] = serializeMistakeRecords(
                                    applyQuestionOutcomes(currentMistakes, lesson.title, outcomes, System.currentTimeMillis())
                                )
                            }
                        }
                        page = if (reviewMode) "مرور اشتباه‌ها" else "درس‌ها"
                    }
                    "والدین-راه‌اندازی", "والدین-تغییررمز" -> PinSetupPage(pin, { pin = it.filter(Char::isDigit).take(6) }, confirm, { confirm = it.filter(Char::isDigit).take(6) }, message, busy) {
                        scope.launch {
                            if (pin.length != 6 || pin != confirm) {
                                message = "رمز باید شش رقم باشد و هر دو ورودی یکسان باشند."
                            } else {
                                busy = true
                                runCatching { withContext(Dispatchers.Default) { PinSecurity.create(pin) } }.onSuccess { (salt, hash) ->
                                    context.dataStore.edit { it[PIN_SALT] = salt; it[PIN_HASH] = hash; it[FAILURES] = 0; it[LOCK_UNTIL] = 0L }
                                    unlocked = true; page = "والدین"; pin = ""; confirm = ""; message = ""
                                }.onFailure { message = "ذخیره رمز انجام نشد. دوباره تلاش کنید." }
                                busy = false
                            }
                        }
                    }
                    "والدین-ورود" -> PinLoginPage(pin, { pin = it.filter(Char::isDigit).take(6) }, message, locked, busy) {
                        scope.launch {
                            busy = true
                            val now = System.currentTimeMillis()
                            val current = context.dataStore.data.first()
                            if (now < (current[LOCK_UNTIL] ?: 0L)) {
                                message = "ورود موقتاً قفل شده است. کمی بعد تلاش کنید."
                            } else {
                                val valid = withContext(Dispatchers.Default) {
                                    runCatching { PinSecurity.verify(pin, current[PIN_SALT] ?: "", current[PIN_HASH] ?: "") }.getOrDefault(false)
                                }
                                if (valid) {
                                    context.dataStore.edit { it[FAILURES] = 0; it[LOCK_UNTIL] = 0L }
                                    unlocked = true; page = "والدین"; pin = ""; message = ""
                                } else {
                                    context.dataStore.edit {
                                        val attempts = (it[FAILURES] ?: 0) + 1
                                        if (attempts >= 5) { it[FAILURES] = 0; it[LOCK_UNTIL] = now + 60_000L }
                                        else it[FAILURES] = attempts
                                    }
                                    message = "رمز نادرست است. پس از پنج تلاش ناموفق، ورود یک دقیقه متوقف می‌شود."
                                }
                            }
                            busy = false
                        }
                    }
                    "والدین" -> if (unlocked) ParentPage(
                        mode, { selected -> scope.launch { context.dataStore.edit { it[SCHOOL_MODE] = selected } } },
                        done.size, prefs[PRACTICE_COUNT] ?: 0, prefs[CORRECT_COUNT] ?: 0, validMistakeRecords, weeklyActivity,
                        lessons.map { item -> Triple(item.title, prefs[intPreferencesKey("lesson_attempt_" + item.title)] ?: 0, prefs[intPreferencesKey("lesson_correct_" + item.title)] ?: 0) },
                        weeklyLearningReport, monthlyLearningReport,
                        if (speech.enabled) speech.status else "صدای آوا با تنظیم والدین خاموش است.",
                        { page = "والدین-تغییررمز"; pin = ""; confirm = ""; message = "" },
                        { page = "پشتیبان" },
                        dailyStudyLimitMinutes,
                        todayStudySeconds,
                        practiceSupportMode,
                        speech.enabled,
                        speech.configuredRate,
                        { value ->
                            scope.launch { context.dataStore.edit { it[DAILY_STUDY_LIMIT_MINUTES] = normalizeDailyStudyLimitMinutes(value) } }
                        },
                        { value ->
                            scope.launch { context.dataStore.edit { it[PRACTICE_SUPPORT_MODE] = normalizePracticeMode(value) } }
                        },
                        { value ->
                            scope.launch { context.dataStore.edit { it[SPEECH_ENABLED] = value } }
                        },
                        { value ->
                            scope.launch { context.dataStore.edit { it[SPEECH_RATE] = normalizeSpeechRate(value) } }
                        },
                        { dataManagementMessage = ""; page = "مدیریت داده‌ها" },
                        { unlocked = false; page = "خانه" },
                        weeklyRemindersEnabled,
                        weeklyReminderStatus,
                        { enabled ->
                            reminderPermissionMessage = ""
                            if (!enabled) {
                                scope.launch {
                                    context.dataStore.edit { it[WEEKLY_REMINDERS_ENABLED] = false }
                                }
                            } else if (!hasNotificationRuntimePermission(context)) {
                                reminderPermissionRequestPending = true
                                weeklyReminderPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                scope.launch {
                                    context.dataStore.edit { it[WEEKLY_REMINDERS_ENABLED] = true }
                                }
                            }
                        },
                        weeklyPlan,
                        { updatedPlan ->
                            scope.launch {
                                context.dataStore.edit {
                                    it[WEEKLY_PLAN] = serializeWeeklyPlan(updatedPlan)
                                }
                            }
                        }
                    ) else { page = "والدین-ورود" }
                }
            }
        }
    }
}

internal object PinSecurity {
    private const val ITERATIONS = 150_000
    fun create(pin: String): Pair<String, String> {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return Base64.getEncoder().withoutPadding().encodeToString(salt) to Base64.getEncoder().withoutPadding().encodeToString(derive(pin, salt))
    }
    fun verify(pin: String, saltText: String, hashText: String): Boolean {
        if (pin.length != 6 || saltText.isBlank() || hashText.isBlank()) return false
        val salt = Base64.getDecoder().decode(saltText)
        val expected = Base64.getDecoder().decode(hashText)
        return MessageDigest.isEqual(expected, derive(pin, salt))
    }
    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
}

private fun getPdfDisplayName(context: Context, uri: Uri): String {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
    return name?.take(120)?.ifBlank { null } ?: "کتاب واردشده.pdf"
}

private fun copyPdfToPrivateStorage(context: Context, uri: Uri, destination: File) {
    destination.parentFile?.mkdirs()
    val input = context.contentResolver.openInputStream(uri) ?: throw IOException("فایل انتخاب‌شده قابل خواندن نیست.")
    input.use { source ->
        val header = ByteArray(5)
        var headerCount = 0
        while (headerCount < header.size) {
            val read = source.read(header, headerCount, header.size - headerCount)
            if (read <= 0) break
            headerCount += read
        }
        if (headerCount != 5 || !header.contentEquals("%PDF-".toByteArray(Charsets.US_ASCII))) {
            throw IOException("فایل انتخاب‌شده PDF معتبر نیست.")
        }
        FileOutputStream(destination).use { output ->
            output.write(header)
            var total = header.size.toLong()
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                total += count
                if (total > 100L * 1024L * 1024L) throw IOException("حجم PDF بیشتر از سقف ۱۰۰ مگابایت است.")
                output.write(buffer, 0, count)
            }
            output.flush()
        }
    }
}

@Composable
private fun BookLibraryPage(
    books: List<BookEntry>,
    message: String,
    onImport: () -> Unit,
    onOpen: (BookEntry) -> Unit,
    onSetSubject: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onOfficialSource: () -> Unit
) {
    var selectedFilter by remember { mutableStateOf("همه") }
    var editingFilename by remember { mutableStateOf<String?>(null) }
    val visibleBooks = filterBooksBySubject(books, selectedFilter)
    val filters = listOf("همه", UNASSIGNED_BOOK_SUBJECT) + bookSubjectNames

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
        item { SectionTitle("کتابخانه آفلاین", "فایل‌های PDF مرتب‌شده بر اساس درس و ذخیره‌شده روی همین گوشی") }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("فهرست کتاب‌های پایه چهارم — سال تحصیلی ۱۴۰۵–۱۴۰۶", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("آموزش قرآن • هدیه‌های آسمان • فارسی • نگارش فارسی • ریاضی • علوم تجربی • مطالعات اجتماعی", fontSize = 12.sp)
                    Text("هفت کتاب پایه چهارم برای سال تحصیلی ۱۴۰۵–۱۴۰۶. دریافت نسخه الکترونیکی رسمی رایگان است.", fontSize = 12.sp)
                    Button(onClick = onOfficialSource, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("دانلود کتاب‌های درسی از منبع رسمی")
                    }
                    Text("روش دریافت: ۱) سال تحصیلی ۱۴۰۵–۱۴۰۶ را انتخاب کن. ۲) دوره ابتدایی و پایه چهارم را پیدا کن. ۳) PDF هر کتاب را دریافت کن. ۴) به برنامه برگرد و فایل را وارد کن.", fontSize = 11.sp, color = Ink)
                    OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.LibraryAdd, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("افزودن کتاب دانلودشده به کتابخانه آفلاین")
                    }
                    Text("پس از واردسازی، کتاب بدون اینترنت باز می‌شود. دانلود از پایگاه رسمی در مرورگر انجام می‌شود؛ برنامه فایل کتاب را از سایت شخص ثالث دریافت نمی‌کند.", fontSize = 11.sp, color = Color.Gray)
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("فیلتر بر اساس درس", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    filters.forEach { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter, fontSize = 10.sp) }
                        )
                    }
                }
                Text(visibleBooks.size.toString() + " فایل در این فهرست", fontSize = 10.sp, color = Color.Gray)
            }
        }
        if (message.isNotBlank()) item { Text(message, color = Forest, fontSize = 12.sp) }
        if (visibleBooks.isEmpty()) item {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                Text(
                    if (books.isEmpty()) "هنوز کتابی وارد نشده است. والد می‌تواند PDF کتاب‌ها را از حافظه گوشی انتخاب کند."
                    else "در این دسته‌بندی کتابی وجود ندارد. کتابی را از «همه» انتخاب و درس آن را مشخص کن.",
                    Modifier.padding(16.dp),
                    fontSize = 13.sp
                )
            }
        }
        items(visibleBooks, key = { it.filename }) { book ->
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("📘", fontSize = 26.sp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f).clickable { onOpen(book) }) {
                            Text(book.title, fontWeight = FontWeight.SemiBold, color = Ink)
                            Text(book.subject, fontSize = 11.sp, color = Forest)
                            Text("مطالعه آفلاین PDF", fontSize = 10.sp, color = Color.Gray)
                        }
                        TextButton(onClick = { onOpen(book) }) { Text("بازکردن") }
                        IconButton(onClick = { onDelete(book.filename) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "حذف کتاب")
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { editingFilename = if (editingFilename == book.filename) null else book.filename }) {
                            Text(if (editingFilename == book.filename) "بستن انتخاب درس" else "تعیین یا تغییر درس")
                        }
                        if (book.subject == UNASSIGNED_BOOK_SUBJECT) {
                            Text("نیازمند دسته‌بندی", fontSize = 10.sp, color = Color(0xFF9A6B37))
                        }
                    }
                    if (editingFilename == book.filename) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            bookSubjectNames.chunked(2).forEach { rowSubjects ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rowSubjects.forEach { subject ->
                                        FilterChip(
                                            selected = book.subject == subject,
                                            onClick = {
                                                onSetSubject(book.filename, subject)
                                                editingFilename = null
                                            },
                                            label = { Text(subject, fontSize = 10.sp) }
                                        )
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    onSetSubject(book.filename, UNASSIGNED_BOOK_SUBJECT)
                                    editingFilename = null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("بدون دسته‌بندی") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfReaderPage(context: Context, file: File, title: String, speech: PersianSpeechController, canApproveQuestions: Boolean, onBack: () -> Unit) {
    var pageIndex by remember(file.absolutePath) { mutableIntStateOf(0) }
    var pageCount by remember(file.absolutePath) { mutableIntStateOf(0) }
    var bitmap by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var error by remember(file.absolutePath) { mutableStateOf("") }
    var loading by remember(file.absolutePath) { mutableStateOf(false) }
    var ocrBusy by remember(file.absolutePath) { mutableStateOf(false) }
    var ocrText by remember(file.absolutePath) { mutableStateOf("") }
    var ocrMessage by remember(file.absolutePath) { mutableStateOf("") }
    var detectedSections by remember(file.absolutePath) { mutableStateOf(emptyList<BookSection>()) }
    var ocrEditing by remember(file.absolutePath) { mutableStateOf(false) }
    var ocrSaving by remember(file.absolutePath) { mutableStateOf(false) }
    var pageRestored by remember(file.absolutePath) { mutableStateOf(false) }
    val progressKey = remember(file.absolutePath) { intPreferencesKey("book_last_page_" + file.nameWithoutExtension) }
    val bookmarkKey = remember(file.absolutePath) { stringPreferencesKey("bookmark_entries_" + file.nameWithoutExtension) }
    val sectionKey = remember(file.absolutePath) { stringPreferencesKey("sections_for_book_" + file.nameWithoutExtension) }
    val sectionMetadataKey = remember(file.absolutePath) { stringPreferencesKey("section_metadata_for_book_" + file.nameWithoutExtension) }
    val approvedQuestionsKey = remember(file.absolutePath) { stringPreferencesKey("approved_questions_for_book_" + file.nameWithoutExtension) }
    val bookmarkPreferences by context.dataStore.data.collectAsState(initial = emptyPreferences())
    val approvedQuestions = remember(bookmarkPreferences[approvedQuestionsKey]) {
        parseApprovedBookQuestions(bookmarkPreferences[approvedQuestionsKey] ?: "")
    }
    var bookPracticeVisible by remember(file.absolutePath) { mutableStateOf(false) }
    val bookmarks = remember(bookmarkPreferences[bookmarkKey]) { parseBookBookmarks(bookmarkPreferences[bookmarkKey] ?: "") }
    val sections = remember(bookmarkPreferences[sectionKey]) { parseBookSections(bookmarkPreferences[sectionKey] ?: "") }
    val sectionMetadata = remember(bookmarkPreferences[sectionMetadataKey]) { parseBookSectionMetadata(bookmarkPreferences[sectionMetadataKey] ?: "") }
    var bookmarkTitle by remember(file.absolutePath) { mutableStateOf("") }
    var bookmarkMessage by remember(file.absolutePath) { mutableStateOf("") }
    var sectionTitle by remember(file.absolutePath) { mutableStateOf("") }
    var sectionStartPage by remember(file.absolutePath) { mutableStateOf("1") }
    var sectionEndPage by remember(file.absolutePath) { mutableStateOf("1") }
    var sectionMessage by remember(file.absolutePath) { mutableStateOf("") }
    var editingMetadataStartPage by remember(file.absolutePath) { mutableStateOf<Int?>(null) }
    var metadataGoal by remember(file.absolutePath) { mutableStateOf("") }
    var metadataParentNote by remember(file.absolutePath) { mutableStateOf("") }
    var metadataMessage by remember(file.absolutePath) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val sectionStartNumber = normalizeWeeklyPlanDigits(sectionStartPage).toIntOrNull()
    val sectionEndNumber = normalizeWeeklyPlanDigits(sectionEndPage).toIntOrNull()
    val sectionExistsAtStart = sectionStartNumber != null && sections.any { it.startPage == sectionStartNumber }
    val canSaveSection = sectionTitle.trim().isNotEmpty() && sectionTitle.trim().length <= 60 &&
        sectionStartNumber != null && sectionEndNumber != null && sectionStartNumber >= 1 &&
        sectionEndNumber >= sectionStartNumber && sectionEndNumber <= pageCount &&
        (sections.size < MAX_BOOK_SECTIONS || sectionExistsAtStart)

    LaunchedEffect(file.absolutePath) {
        val storedPage = context.dataStore.data.first()[progressKey] ?: 0
        pageIndex = storedPage.coerceAtLeast(0)
        pageRestored = true
    }

    LaunchedEffect(file.absolutePath, pageIndex, pageRestored) {
        if (pageRestored) context.dataStore.edit { it[progressKey] = pageIndex.coerceAtLeast(0) }
    }

    LaunchedEffect(file.absolutePath, pageIndex, pageRestored) {
        if (!pageRestored) return@LaunchedEffect
        ocrText = withContext(Dispatchers.IO) { ocrTextFile(file, pageIndex + 1).takeIf { it.isFile }?.readText(Charsets.UTF_8)?.let { normalizeOcrEditableText(it) } ?: "" }
        ocrEditing = false
        ocrMessage = ""
    }

    LaunchedEffect(file.absolutePath, pageIndex, pageRestored) {
        if (!pageRestored) return@LaunchedEffect
        loading = true
        val rendered = withContext(Dispatchers.IO) {
            runCatching {
                if (!file.exists()) throw IOException("فایل کتاب پیدا نشد.")
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        if (renderer.pageCount == 0) throw IOException("این فایل صفحه قابل نمایش ندارد.")
                        val safeIndex = pageIndex.coerceIn(0, renderer.pageCount - 1)
                        renderer.openPage(safeIndex).use { page ->
                            val width = minOf(1100, page.width.coerceAtLeast(1))
                            val height = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                            val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            renderer.pageCount to image
                        }
                    }
                }
            }
        }
        rendered.onSuccess {
            pageCount = it.first
            bitmap = it.second
            error = ""
        }.onFailure {
            error = "نمایش این PDF ممکن نیست: " + (it.message ?: "خطای ناشناخته")
        }
        loading = false
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("بازگشت") }
            Text(title, Modifier.weight(1f), maxLines = 1, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { pageIndex = (pageIndex - 1).coerceAtLeast(0) }, enabled = pageRestored && pageIndex > 0) { Text("صفحه قبل") }
            Text(if (pageCount > 0) "صفحه " + (pageIndex + 1) + " از " + pageCount else "در حال آماده‌سازی", fontSize = 12.sp)
            OutlinedButton(onClick = { pageIndex = (pageIndex + 1).coerceAtMost(pageCount - 1) }, enabled = pageRestored && pageCount > 0 && pageIndex < pageCount - 1) { Text("صفحه بعد") }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(15.dp)) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("نشانک‌های این کتاب", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = bookmarkTitle,
                        onValueChange = { bookmarkTitle = it.take(60) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("نام نشانک؛ مثلاً درس اول") }
                    )
                    Button(
                        onClick = {
                            val titleToSave = bookmarkTitle.trim().ifBlank { "صفحه " + (pageIndex + 1) }
                            scope.launch {
                                runCatching {
                                    context.dataStore.edit { preferences ->
                                        val current = parseBookBookmarks(preferences[bookmarkKey] ?: "")
                                        preferences[bookmarkKey] = serializeBookBookmarks(
                                            upsertBookBookmark(current, BookBookmark(pageIndex + 1, titleToSave))
                                        )
                                    }
                                }.onSuccess {
                                    bookmarkTitle = ""
                                    bookmarkMessage = "نشانک صفحه " + (pageIndex + 1) + " ذخیره شد."
                                }.onFailure {
                                    bookmarkMessage = "ذخیره نشانک انجام نشد."
                                }
                            }
                        },
                        enabled = pageRestored && pageCount > 0 && (bookmarks.size < 50 || bookmarks.any { it.page == pageIndex + 1 })
                    ) { Text("ذخیره") }
                }
                if (bookmarks.isEmpty()) {
                    Text("هنوز نشانکی برای این کتاب ثبت نشده است.", fontSize = 10.sp, color = Color.Gray)
                } else {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        bookmarks.forEach { bookmark ->
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF3F6F3)), shape = RoundedCornerShape(12.dp)) {
                                Column(Modifier.padding(horizontal = 7.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    TextButton(
                                        onClick = { pageIndex = (bookmark.page - 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0)) },
                                        enabled = pageCount > 0
                                    ) {
                                        Text(bookmark.title + " · " + bookmark.page, fontSize = 10.sp)
                                    }
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                context.dataStore.edit { preferences ->
                                                    preferences[bookmarkKey] = serializeBookBookmarks(
                                                        parseBookBookmarks(preferences[bookmarkKey] ?: "").filterNot { it.page == bookmark.page }
                                                    )
                                                }
                                            }
                                            bookmarkMessage = "نشانک حذف شد."
                                        }
                                    ) { Text("حذف", fontSize = 9.sp, color = Color(0xFFB05B68)) }
                                }
                            }
                        }
                    }
                }
                if (bookmarkMessage.isNotBlank()) Text(bookmarkMessage, fontSize = 10.sp, color = Forest)
                Text("حداکثر ۵۰ نشانک برای هر کتاب؛ نشانک‌ها فقط روی همین گوشی ذخیره می‌شوند.", fontSize = 10.sp, color = Color.Gray)
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF0EB)), shape = RoundedCornerShape(15.dp)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("فهرست فصل‌ها و درس‌های این کتاب", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("عنوان هر فصل یا درس را همراه بازه صفحه‌های PDF ثبت کن. این فهرست را والد یا کاربر وارد می‌کند و محتوای رسمی خودکار تشخیص داده نمی‌شود.", fontSize = 10.sp, color = Color.Gray)
                OutlinedTextField(
                    value = sectionTitle,
                    onValueChange = { sectionTitle = it.take(60) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("عنوان فصل یا درس") }
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sectionStartPage,
                        onValueChange = { sectionStartPage = normalizeWeeklyPlanDigits(it).filter { char -> char.isDigit() }.take(4) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text("از صفحه") }
                    )
                    OutlinedTextField(
                        value = sectionEndPage,
                        onValueChange = { sectionEndPage = normalizeWeeklyPlanDigits(it).filter { char -> char.isDigit() }.take(4) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text("تا صفحه") }
                    )
                }
                Button(
                    onClick = {
                        val newSection = BookSection(sectionStartNumber ?: 1, sectionEndNumber ?: 1, sectionTitle.trim())
                        scope.launch {
                            runCatching {
                                context.dataStore.edit { preferences ->
                                    val current = parseBookSections(preferences[sectionKey] ?: "")
                                    preferences[sectionKey] = serializeBookSections(upsertBookSection(current, newSection))
                                }
                            }.onSuccess {
                                sectionMessage = "فصل/درس «" + newSection.title + "» ذخیره شد."
                                sectionTitle = ""
                            }.onFailure {
                                sectionMessage = "ذخیره فهرست فصل‌ها انجام نشد."
                            }
                        }
                    },
                    enabled = pageCount > 0 && canSaveSection,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("ثبت در فهرست کتاب") }
                Text(sections.size.toString() + " عنوان ثبت‌شده از حداکثر " + MAX_BOOK_SECTIONS, fontSize = 10.sp, color = Color.Gray)
                if (sections.isEmpty()) {
                    Text("هنوز فصلی ثبت نشده است.", fontSize = 11.sp, color = Color.Gray)
                } else {
                    sections.forEach { section ->
                        val metadata = sectionMetadata.firstOrNull { it.startPage == section.startPage }
                        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(11.dp)) {
                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = { pageIndex = (section.startPage - 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0)) },
                                        enabled = pageCount > 0,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(Modifier.fillMaxWidth()) {
                                            Text(section.title, color = Ink, fontWeight = FontWeight.SemiBold)
                                            Text("صفحه " + section.startPage + " تا " + section.endPage, fontSize = 10.sp, color = Forest)
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                context.dataStore.edit { preferences ->
                                                    preferences[sectionKey] = serializeBookSections(
                                                        parseBookSections(preferences[sectionKey] ?: "").filterNot { it.startPage == section.startPage }
                                                    )
                                                    preferences[sectionMetadataKey] = serializeBookSectionMetadata(
                                                        parseBookSectionMetadata(preferences[sectionMetadataKey] ?: "").filterNot { it.startPage == section.startPage }
                                                    )
                                                }
                                            }
                                            if (editingMetadataStartPage == section.startPage) editingMetadataStartPage = null
                                            sectionMessage = "عنوان و یادداشت مرتبط با آن حذف شد."
                                        }
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "حذف فصل یا درس", tint = Color(0xFFB05B68))
                                    }
                                }
                                if (metadata != null) {
                                    if (metadata.learningGoal.isNotBlank()) {
                                        Text("هدف یادگیری: " + metadata.learningGoal, fontSize = 11.sp, color = Forest)
                                    }
                                    if (metadata.parentNote.isNotBlank()) {
                                        Text("یادداشت راهنما: " + metadata.parentNote, fontSize = 11.sp, color = Ink)
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        if (editingMetadataStartPage == section.startPage) {
                                            editingMetadataStartPage = null
                                        } else {
                                            editingMetadataStartPage = section.startPage
                                            metadataGoal = metadata?.learningGoal.orEmpty()
                                            metadataParentNote = metadata?.parentNote.orEmpty()
                                            metadataMessage = ""
                                        }
                                    },
                                    modifier = Modifier.align(Alignment.End)
                                ) { Text(if (editingMetadataStartPage == section.startPage) "بستن ویرایش" else "هدف و یادداشت") }
                                if (editingMetadataStartPage == section.startPage) {
                                    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedTextField(
                                            value = metadataGoal,
                                            onValueChange = { metadataGoal = it.take(100) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true,
                                            label = { Text("هدف یادگیری این فصل") }
                                        )
                                        OutlinedTextField(
                                            value = metadataParentNote,
                                            onValueChange = { metadataParentNote = it.take(500) },
                                            modifier = Modifier.fillMaxWidth(),
                                            minLines = 2,
                                            maxLines = 4,
                                            label = { Text("یادداشت راهنما برای والد یا کودک") }
                                        )
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    val entry = BookSectionMetadata(section.startPage, metadataGoal.trim(), metadataParentNote.trim())
                                                    scope.launch {
                                                        runCatching {
                                                            context.dataStore.edit { preferences ->
                                                                val current = parseBookSectionMetadata(preferences[sectionMetadataKey] ?: "")
                                                                preferences[sectionMetadataKey] = serializeBookSectionMetadata(
                                                                    upsertBookSectionMetadata(current, entry)
                                                                )
                                                            }
                                                        }.onSuccess {
                                                            editingMetadataStartPage = null
                                                            metadataMessage = "هدف و یادداشت این بخش ذخیره شد."
                                                        }.onFailure {
                                                            metadataMessage = "ذخیره یادداشت انجام نشد."
                                                        }
                                                    }
                                                },
                                                enabled = metadataGoal.length <= 100 && metadataParentNote.length <= 500,
                                                modifier = Modifier.weight(1f)
                                            ) { Text("ذخیره") }
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        context.dataStore.edit { preferences ->
                                                            preferences[sectionMetadataKey] = serializeBookSectionMetadata(
                                                                parseBookSectionMetadata(preferences[sectionMetadataKey] ?: "").filterNot { it.startPage == section.startPage }
                                                            )
                                                        }
                                                        metadataGoal = ""
                                                        metadataParentNote = ""
                                                        editingMetadataStartPage = null
                                                        metadataMessage = "هدف و یادداشت پاک شد."
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("پاک‌کردن") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (metadataMessage.isNotBlank()) Text(metadataMessage, fontSize = 10.sp, color = Forest)
                if (sectionMessage.isNotBlank()) Text(sectionMessage, fontSize = 10.sp, color = Forest)
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        bitmap?.let {
            Image(bitmap = it.asImageBitmap(), contentDescription = "صفحه PDF", modifier = Modifier.fillMaxWidth().height(360.dp), contentScale = ContentScale.Fit)
        }
        Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("استخراج متن فارسی از کتاب", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("OCR کاملاً آفلاین است. هر نوبت حداکثر پنج صفحه پردازش می‌شود؛ آخرین صفحه مطالعه هم روی همین گوشی ذخیره می‌شود.", fontSize = 11.sp)
                Button(
                    onClick = {
                        scope.launch {
                            ocrBusy = true
                            ocrMessage = "در حال آماده‌سازی موتور OCR فارسی..."
                            val first = pageIndex + 1
                            val last = minOf(pageCount, first + 4)
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    val results = PersianBookOcr.extractPages(context, file, first, last)
                                    results.forEach { result ->
                                        val target = ocrTextFile(file, result.pageNumber)
                                        target.parentFile?.mkdirs()
                                        target.writeText(result.text, Charsets.UTF_8)
                                    }
                                    results
                                }
                            }.onSuccess { results ->
                                ocrText = results.firstOrNull { it.pageNumber == first }?.text.orEmpty()
                                detectedSections = detectBookSections(results)
                                ocrMessage = "استخراج صفحات " + first + " تا " + last + " تمام شد. متن هر صفحه به‌صورت محلی ذخیره شد."
                            }.onFailure {
                                ocrMessage = it.message ?: "استخراج متن انجام نشد."
                            }
                            ocrBusy = false
                        }
                    },
                    enabled = !ocrBusy && pageCount > 0,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (ocrBusy) "در حال استخراج متن..." else "استخراج متن این صفحه و چهار صفحه بعد")
                }
                if (ocrMessage.isNotBlank()) Text(ocrMessage, fontSize = 11.sp, color = Forest)
                if (detectedSections.isNotEmpty()) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("عنوان‌های احتمالی شناسایی‌شده", fontWeight = FontWeight.Bold, color = Ink, fontSize = 12.sp)
                            detectedSections.forEach { suggestion ->
                                Text("صفحه ${suggestion.startPage}: ${suggestion.title}", fontSize = 11.sp)
                            }
                            Text("تشخیص بر اساس عبارت‌های صریح «فصل/درس/بخش» است؛ قبل از ثبت، عنوان‌ها را با فهرست PDF تطبیق بده.", fontSize = 10.sp, color = Color.Gray)
                            Button(
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            context.dataStore.edit { preferences ->
                                                val current = parseBookSections(preferences[sectionKey] ?: "")
                                                val merged = detectedSections.fold(current) { acc, item -> upsertBookSection(acc, item) }
                                                preferences[sectionKey] = serializeBookSections(merged)
                                            }
                                        }.onSuccess {
                                            sectionMessage = "عنوان‌های شناسایی‌شده به فهرست اضافه شدند؛ بازه صفحه‌ها را بازبینی کن."
                                            detectedSections = emptyList()
                                        }.onFailure {
                                            sectionMessage = "ثبت عنوان‌های شناسایی‌شده انجام نشد."
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("افزودن عنوان‌ها به فهرست کتاب") }
                        }
                    }
                }
                if (sectionMessage.isNotBlank()) Text(sectionMessage, fontSize = 10.sp, color = Forest)
            }
        }
        if (ocrText.isNotBlank()) {
            val drafts = createTextbookQuestionDrafts(ocrText, pageIndex + 1)
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("متن استخراج‌شده — صفحه " + (pageIndex + 1), fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { speech.speak(ocrText) }, enabled = speech.available && speech.enabled, modifier = Modifier.weight(1f)) { Text("خواندن متن") }
                        OutlinedButton(onClick = { speech.stop() }) { Text("توقف صدا") }
                    }
                    Text(speech.status, fontSize = 10.sp, color = Color.Gray)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (ocrEditing) {
                                    val savedPage = pageIndex + 1
                                    scope.launch {
                                        ocrText = withContext(Dispatchers.IO) {
                                            ocrTextFile(file, savedPage).takeIf { it.isFile }?.readText(Charsets.UTF_8)?.let { normalizeOcrEditableText(it) } ?: ""
                                        }
                                        ocrEditing = false
                                    }
                                } else {
                                    ocrEditing = true
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (ocrEditing) "لغو تغییرات" else "اصلاح متن OCR")
                        }
                        Button(
                            onClick = {
                                val pageToSave = pageIndex + 1
                                scope.launch {
                                    ocrSaving = true
                                    val editedText = normalizeOcrEditableText(ocrText)
                                    runCatching {
                                        withContext(Dispatchers.IO) {
                                            val target = ocrTextFile(file, pageToSave)
                                            target.parentFile?.mkdirs()
                                            target.writeText(editedText, Charsets.UTF_8)
                                        }
                                    }.onSuccess {
                                        ocrText = editedText
                                        ocrEditing = false
                                        ocrMessage = "متن اصلاح‌شده این صفحه روی گوشی ذخیره شد."
                                    }.onFailure {
                                        ocrMessage = "ذخیره متن انجام نشد: " + (it.message ?: "خطای فایل")
                                    }
                                    ocrSaving = false
                                }
                            },
                            enabled = ocrEditing && !ocrSaving,
                            modifier = Modifier.weight(1f)
                        ) { Text(if (ocrSaving) "در حال ذخیره..." else "ذخیره اصلاحات") }
                    }
                    if (ocrEditing) {
                        OutlinedTextField(
                            value = ocrText,
                            onValueChange = { value -> ocrText = normalizeOcrEditableText(value) },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 5,
                            maxLines = 12,
                            label = { Text("متن OCR را با کمک والد اصلاح کن") }
                        )
                        Text("حداکثر ۲۰٬۰۰۰ نویسه؛ تغییرات تا زمان فشردن ذخیره اصلاحات ماندگار نمی‌شوند.", fontSize = 10.sp, color = Color.Gray)
                    } else {
                        Text(ocrText, fontSize = 12.sp)
                    }
                    if (ocrMessage.isNotBlank()) Text(ocrMessage, fontSize = 10.sp, color = Forest)
                    Divider()
                    Text("تمرین‌های پیشنهادی برای بازبینی والد", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    if (drafts.isEmpty()) {
                        Text("از این صفحه جمله کافی برای ساخت تمرین جای‌خالی پیدا نشد. متن را می‌توان دستی بررسی کرد.", fontSize = 11.sp, color = Color.Gray)
                    } else {
                        drafts.forEachIndexed { index, draft ->
                            val alreadyApproved = approvedQuestions.any {
                                normalizeApprovedQuestionPrompt(it.prompt) == normalizeApprovedQuestionPrompt(draft.prompt)
                            }
                            Card(colors = CardDefaults.cardColors(containerColor = Canvas), shape = RoundedCornerShape(12.dp)) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text((index + 1).toString() + ". " + draft.prompt, fontSize = 12.sp)
                                    Text("پاسخ پیشنهادی: " + draft.answer + " — منبع: صفحه " + draft.sourcePage, fontSize = 11.sp, color = Forest)
                                    if (canApproveQuestions) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    scope.launch {
                                                        runCatching {
                                                            context.dataStore.edit { preferences ->
                                                                val current = parseApprovedBookQuestions(preferences[approvedQuestionsKey] ?: "")
                                                                preferences[approvedQuestionsKey] = serializeApprovedBookQuestions(
                                                                    upsertApprovedBookQuestion(
                                                                        current,
                                                                        ApprovedBookQuestion(draft.sourcePage, draft.sourceSentence, draft.prompt, draft.answer)
                                                                    )
                                                                )
                                                            }
                                                        }.onSuccess {
                                                            ocrMessage = "تمرین تأییدشده در بانک همین کتاب ذخیره شد."
                                                        }.onFailure {
                                                            ocrMessage = "ذخیره تمرین تأییدشده انجام نشد."
                                                        }
                                                    }
                                                },
                                                enabled = !alreadyApproved,
                                                modifier = Modifier.weight(1f)
                                            ) { Text(if (alreadyApproved) "تأیید شده" else "تأیید و ذخیره") }
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        context.dataStore.edit { preferences ->
                                                            val current = parseApprovedBookQuestions(preferences[approvedQuestionsKey] ?: "")
                                                            preferences[approvedQuestionsKey] = serializeApprovedBookQuestions(
                                                                removeApprovedBookQuestion(current, draft.prompt)
                                                            )
                                                        }
                                                        ocrMessage = "تمرین از بانک تأییدشده حذف شد."
                                                    }
                                                },
                                                enabled = alreadyApproved,
                                                modifier = Modifier.weight(1f)
                                            ) { Text("لغو تأیید") }
                                        }
                                    } else {
                                        Text("برای تأیید و ذخیره، والد باید وارد بخش والدین شود.", fontSize = 10.sp, color = Color.Gray)
                                    }
                                }
                            }
                        }
                    }
                    Text("بانک تأییدشده این کتاب: " + approvedQuestions.size + " تمرین", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Forest)
                    Text("این تمرین‌ها قاعده‌محور ساخته شده‌اند و قبل از استفاده آموزشی باید توسط والد بررسی شوند؛ OCR ممکن است اشتباه داشته باشد.", fontSize = 10.sp, color = Color.Gray)
                    Button(
                        onClick = { bookPracticeVisible = !bookPracticeVisible },
                        enabled = approvedQuestions.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (bookPracticeVisible) "بستن تمرین کتاب" else "شروع تمرین کودک از سؤال‌های تأییدشده") }
                    if (bookPracticeVisible && approvedQuestions.isNotEmpty()) {
                        ApprovedBookPracticePanel(
                            questions = approvedQuestions,
                            speech = speech,
                            bookTitle = title,
                            onSessionCompleted = { session ->
                                scope.launch {
                                    context.dataStore.edit { preferences ->
                                        preferences[PRACTICE_COUNT] = addDailyCountSafely(preferences[PRACTICE_COUNT] ?: 0, session.totalQuestions)
                                        preferences[CORRECT_COUNT] = addDailyCountSafely(preferences[CORRECT_COUNT] ?: 0, session.correctAnswers)
                                        val dateKey = java.time.LocalDate.now().toString()
                                        val dailyAttemptsKey = intPreferencesKey(dailyPracticeAttemptsPreferenceName(dateKey))
                                        val dailyCorrectKey = intPreferencesKey(dailyPracticeCorrectPreferenceName(dateKey))
                                        preferences[dailyAttemptsKey] = addDailyCountSafely(preferences[dailyAttemptsKey] ?: 0, session.totalQuestions)
                                        preferences[dailyCorrectKey] = addDailyCountSafely(preferences[dailyCorrectKey] ?: 0, session.correctAnswers)
                                        val currentMistakes = parseMistakeRecords(preferences[MISTAKE_RECORDS] ?: "")
                                        val outcomes = session.results.map { result ->
                                            QuestionOutcome(result.question.prompt.take(500), result.isCorrect)
                                        }
                                        preferences[MISTAKE_RECORDS] = serializeMistakeRecords(
                                            applyQuestionOutcomes(
                                                currentMistakes,
                                                title.take(80).ifBlank { "تمرین کتاب" },
                                                outcomes,
                                                System.currentTimeMillis()
                                            )
                                        )
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

internal fun normalizeOcrEditableText(value: String, maxChars: Int = 20000): String {
    require(maxChars >= 0) { "maxChars must not be negative" }
    return value.replace("\r\n", "\n").replace("\r", "\n").take(maxChars)
}

private fun ocrTextFile(pdfFile: File, pageNumber: Int): File =
    File(pdfFile.parentFile, pdfFile.nameWithoutExtension + "_ocr/page-" + pageNumber.toString().padStart(4, '0') + ".txt")



@Composable
private fun HomePage(done: Int, total: Int, speech: PersianSpeechController, speechInstallMessage: String, onInstallSpeech: () -> Unit, mistakeCount: Int, studyLimitMessage: String, onDismissStudyLimitMessage: () -> Unit, onReviewMistakes: () -> Unit, onLesson: (Lesson) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(13.dp), contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("صدای آوا 🎧", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text(if (speech.enabled) speech.status else "صدای آوا با تنظیم والدین خاموش است.", fontSize = 11.sp, color = if (speech.available && speech.enabled) Forest else Color.Gray)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { speech.speak("سلام قهرمان کوچولو. من آوا هستم. امروز با آرامش و شادی یک قدم تازه برمی‌داریم.") },
                            enabled = speech.available && speech.enabled,
                            modifier = Modifier.weight(1f)
                        ) { Text("شنیدن خوشامدگویی") }
                        OutlinedButton(onClick = { speech.stop() }) { Text("توقف") }
                    }
                    if (!speech.enabled) {
                        Text("برای روشن‌کردن دوباره صدا، والدین می‌توانند از پنل تنظیمات اقدام کنند.", fontSize = 10.sp, color = Ink)
                    } else if (!speech.available) {
                        Text("برای خواندن فارسی بدون اینترنت، باید صدای فارسی محلی در موتور گفتار گوشی نصب باشد.", fontSize = 10.sp, color = Ink)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = onInstallSpeech, modifier = Modifier.weight(1f)) { Text("تنظیم داده گفتار", fontSize = 10.sp) }
                            TextButton(onClick = { speech.refresh() }) { Text("بررسی دوباره", fontSize = 10.sp) }
                        }
                    } else {
                        TextButton(onClick = { speech.refresh() }) { Text("بررسی دوباره موتور گفتار") }
                    }
                    if (speechInstallMessage.isNotBlank()) Text(speechInstallMessage, fontSize = 10.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (studyLimitMessage.isNotBlank()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Rose), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("زمان آموزشی امروز به پایان رسیده", fontWeight = FontWeight.Bold, color = Ink)
                        Text(studyLimitMessage, fontSize = 11.sp, color = Ink)
                        TextButton(onClick = onDismissStudyLimitMessage) { Text("متوجه شدم") }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE7EEE9)), shape = RoundedCornerShape(26.dp)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("سلام قهرمان کوچولو 🌷", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
                            Text("آوا امروز هم کنار توست؛ آرام و قدم‌به‌قدم.", fontSize = 12.sp, color = Ink)
                        }
                        Text("🧸", fontSize = 42.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("قدم‌های امروز", fontSize = 11.sp, color = Ink)
                            Text("$done از $total فعالیت", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Forest)
                        }
                        CircularProgressIndicator(progress = { if (total == 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f) }, color = Forest, trackColor = Color(0xFFD4DED7), strokeWidth = 7.dp, modifier = Modifier.size(48.dp))
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                QuickInfoCard("📚", "۷ حوزه درسی", "یادگیری و تمرین", Modifier.weight(1f))
                QuickInfoCard("🌼", "همراه آوا", "قدم‌به‌قدم", Modifier.weight(1f))
            }
        }
        if (mistakeCount > 0) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF5DF)), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("مرور دوباره با آوا 🌱", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                        Text("$mistakeCount سؤال برای تمرین دوباره نگه داشته شده است. با تلاش دوباره می‌توانی آن‌ها را از فهرست مرور خارج کنی.", fontSize = 11.sp, color = Ink)
                        Button(onClick = onReviewMistakes, modifier = Modifier.fillMaxWidth()) {
                            Text("شروع مرور سؤال‌های من")
                        }
                    }
                }
            }
        }
        item { SectionTitle("از کجا شروع کنیم؟", "یک درس را انتخاب کن و با حوصله پیش برو") }
        items(lessons) { LessonCard(it) { onLesson(it) } }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Rose), shape = RoundedCornerShape(18.dp)) {
                Text("بعد از هر بخش کمی استراحت کن، آب بنوش و بازی و تحرک را فراموش نکن. 🌸", Modifier.padding(15.dp), fontSize = 12.sp, color = Ink)
            }
        }
    }
}

@Composable
private fun MistakeReviewPage(
    records: List<MistakeRecord>,
    onSelect: (MistakeRecord) -> Unit,
    onBack: () -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(21.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("دفتر مرور آوا 🌱", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text("سؤال‌هایی که قبلاً اشتباه پاسخ داده شده‌اند اینجا می‌مانند تا دوباره تمرین شوند.", fontSize = 11.sp, color = Ink)
                    Text("با پاسخ درست در جلسه مرور، همان سؤال از این فهرست حذف می‌شود.", fontSize = 10.sp, color = Forest)
                }
            }
        }
        item {
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                Text("بازگشت به خانه")
            }
        }
        if (records.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("آفرین! 🌸", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Forest)
                        Text("فعلاً سؤالی برای مرور باقی نمانده است.", fontSize = 12.sp, color = Ink)
                    }
                }
            }
        } else {
            items(records, key = { it.lessonTitle + "|" + it.questionPrompt }) { record ->
                Card(
                    Modifier.fillMaxWidth().clickable { onSelect(record) },
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(record.lessonTitle, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Forest)
                            Text("${record.wrongAttempts} بار نیاز به مرور", fontSize = 10.sp, color = Color(0xFF9A6B37))
                        }
                        Text(record.questionPrompt, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                        Text("برای تمرین دوباره انتخاب کن", fontSize = 10.sp, color = Color.Gray)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickInfoCard(icon: String, title: String, subtitle: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(icon, fontSize = 22.sp)
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text(subtitle, fontSize = 10.sp, color = Forest)
        }
    }
}

@Composable
private fun LessonsPage(onSelect: (Lesson) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(top = 4.dp, bottom = 18.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(21.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("جعبه یادگیری آوا ✨", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                    Text("درس موردنظرت را انتخاب کن. تمرین‌های فعلی نمونه‌اند و جایگزین محتوای کامل کتاب‌ها نیستند.", fontSize = 12.sp, color = Ink)
                }
            }
        }
        items(lessons) { LessonCard(it) { onSelect(it) } }
    }
}

@Composable
private fun LessonCard(item: Lesson, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(14.dp)) {
                Text(item.icon, Modifier.padding(11.dp), fontSize = 25.sp)
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.title, fontWeight = FontWeight.Bold, color = Ink, fontSize = 14.sp)
                Text(item.description, fontSize = 11.sp, color = Color.Gray)
                Text("تمرین کوتاه · آفلاین", fontSize = 10.sp, color = Forest)
            }
            Icon(Icons.Default.ChevronLeft, contentDescription = "ورود به درس", tint = Forest)
        }
    }
}
@Composable
private fun PinSetupPage(pin: String, onPin: (String) -> Unit, confirm: String, onConfirm: (String) -> Unit, message: String, busy: Boolean, onSave: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("امنیت پنل والدین", "ساخت رمز اختصاصی شش‌رقمی")
        Text("رمز پیش‌فرضی وجود ندارد. رمز را در اختیار کودک نگذارید.", fontSize = 13.sp)
        OutlinedTextField(pin, onPin, label = { Text("رمز شش‌رقمی") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(confirm, onConfirm, label = { Text("تکرار رمز") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(), singleLine = true)
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        Button(onClick = onSave, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "در حال ذخیره..." else "ذخیره رمز") }
    }
}

@Composable
private fun PinLoginPage(pin: String, onPin: (String) -> Unit, message: String, locked: Boolean, busy: Boolean, onEnter: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("ورود والدین", "این بخش برای بزرگسالان است")
        OutlinedTextField(pin, onPin, label = { Text("رمز والدین") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(), singleLine = true)
        if (locked) Text("ورود موقتاً متوقف شده است. کمی بعد دوباره تلاش کنید.", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        Button(onClick = onEnter, enabled = !busy && !locked && pin.length == 6, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "در حال بررسی..." else "ورود به پنل") }
        Text("پس از پنج تلاش ناموفق، ورود برای یک دقیقه متوقف می‌شود.", color = Color.Gray, fontSize = 11.sp)
    }
}



@Composable
private fun SchedulePage(
    done: Set<String>,
    mode: String,
    scheduleTasks: List<String>,
    defaultTasks: List<String>,
    weeklyPlan: List<WeeklyPlanItem>,
    todayWeekday: Int,
    onToggle: (String, Boolean) -> Unit,
    onAddTask: (String) -> Unit,
    onRemoveTask: (String) -> Unit,
    onAddWeeklyItem: (WeeklyPlanItem) -> Unit,
    onRemoveWeeklyItem: (WeeklyPlanItem) -> Unit
) {
    var newTask by remember { mutableStateOf("") }
    var selectedDay by remember(todayWeekday) { mutableIntStateOf(todayWeekday) }
    var weeklyTitle by remember { mutableStateOf("") }
    var weeklyTime by remember { mutableStateOf("16:00") }
    val selectedDayItems = weeklyPlan.filter { it.day == selectedDay }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE7EEE9)), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("برنامه روزانه من 🌷", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text("کارها را پس از انجام علامت بزن. استراحت و بازی هم بخشی از رشد هستند.", fontSize = 11.sp, color = Ink)
                    Text("حالت آموزش: $mode", fontSize = 11.sp, color = Forest, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("تقویم هفتگی من 📅", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink)
                        Text("تکرار هر هفته", fontSize = 10.sp, color = Forest, fontWeight = FontWeight.SemiBold)
                    }
                    Text("برای هر روز، کلاس، تکلیف، بازی و زمان استراحت را با ساعت مشخص ثبت کن.", fontSize = 11.sp, color = Color.Gray)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        weekDayNames.forEachIndexed { index, dayName ->
                            FilterChip(
                                selected = selectedDay == index,
                                onClick = { selectedDay = index },
                                label = { Text(dayName, fontSize = 11.sp) }
                            )
                        }
                    }
                    Text(
                        if (selectedDay == todayWeekday) "برنامه امروز · " + weekDayNames[selectedDay] else "برنامه " + weekDayNames[selectedDay],
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Forest
                    )
                    if (selectedDayItems.isEmpty()) {
                        Text("برای این روز هنوز برنامه‌ای ثبت نشده است.", fontSize = 11.sp, color = Color.Gray)
                    } else {
                        selectedDayItems.forEach { entry ->
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF4F7F4)), shape = RoundedCornerShape(12.dp)) {
                                Row(Modifier.fillMaxWidth().padding(start = 11.dp, end = 3.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(entry.time, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Forest)
                                    Spacer(Modifier.width(10.dp))
                                    Text(entry.title, Modifier.weight(1f), fontSize = 12.sp, color = Ink)
                                    IconButton(onClick = { onRemoveWeeklyItem(entry) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "حذف از برنامه هفتگی", tint = Color(0xFFB05B68))
                                    }
                                }
                            }
                        }
                    }
                    Divider(color = Color(0xFFEDEFEA))
                    Text("افزودن برنامه برای " + weekDayNames[selectedDay], fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink)
                    OutlinedTextField(
                        value = weeklyTitle,
                        onValueChange = { weeklyTitle = it.take(60) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("عنوان؛ مثلاً کلاس ریاضی یا بازی") }
                    )
                    OutlinedTextField(
                        value = weeklyTime,
                        onValueChange = { value ->
                            val digits = normalizeWeeklyPlanDigits(value).filter { it.isDigit() }.take(4)
                            weeklyTime = if (digits.length == 4) digits.substring(0, 2) + ":" + digits.substring(2) else digits
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text("ساعت شروع؛ مانند 16:00") }
                    )
                    val normalizedTime = normalizeWeeklyPlanTime(weeklyTime)
                    val duplicate = selectedDayItems.any { it.time == normalizedTime && it.title == weeklyTitle.trim() }
                    Button(
                        onClick = {
                            onAddWeeklyItem(WeeklyPlanItem(selectedDay, normalizedTime, weeklyTitle.trim()))
                            weeklyTitle = ""
                        },
                        enabled = weeklyTitle.trim().isNotEmpty() &&
                            isValidWeeklyPlanTime(normalizedTime) &&
                            weeklyPlan.size < MAX_WEEKLY_PLAN_ITEMS &&
                            selectedDayItems.size < MAX_WEEKLY_ITEMS_PER_DAY &&
                            !duplicate,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("افزودن به برنامه هفتگی") }
                    Text("حداکثر ۱۰ برنامه برای هر روز و ۵۰ برنامه در کل هفته؛ ساعت به وقت محلی گوشی است.", fontSize = 10.sp, color = Color.Gray)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("پیشرفت امروز", fontWeight = FontWeight.Bold, color = Ink)
                        Text(done.size.toString() + " از " + scheduleTasks.size, color = Forest, fontWeight = FontWeight.Bold)
                    }
                    LinearProgressIndicator(
                        progress = { if (scheduleTasks.isEmpty()) 0f else (done.size.toFloat() / scheduleTasks.size).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = Forest,
                        trackColor = Color(0xFFE8ECE9)
                    )
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("افزودن کار دلخواه روزانه", fontWeight = FontWeight.Bold, color = Ink, fontSize = 13.sp)
                    OutlinedTextField(
                        value = newTask,
                        onValueChange = { newTask = it.take(60) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("مثلاً تمرین نقاشی یا مرور علوم") }
                    )
                    Button(
                        onClick = { val value = newTask.trim(); if (value.isNotEmpty()) { onAddTask(value); newTask = "" } },
                        enabled = newTask.trim().isNotEmpty() && scheduleTasks.size < 28,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("افزودن به برنامه امروز") }
                    Text("تا ۲۰ فعالیت دلخواه روزانه می‌توانی اضافه کنی.", fontSize = 10.sp, color = Color.Gray)
                }
            }
        }
        items(scheduleTasks) { task ->
            val checked = task in done
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (checked) Color(0xFFEAF1EC) else Color.White), shape = RoundedCornerShape(15.dp)) {
                Row(Modifier.fillMaxWidth().clickable { onToggle(task, !checked) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = checked, onCheckedChange = { onToggle(task, it) }, colors = CheckboxDefaults.colors(checkedColor = Forest))
                    Spacer(Modifier.width(8.dp))
                    Text(task, Modifier.weight(1f), fontSize = 13.sp, color = Ink, fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal)
                    if (checked) Icon(Icons.Default.CheckCircle, contentDescription = "انجام شد", tint = Forest)
                    if (task !in defaultTasks) IconButton(onClick = { onRemoveTask(task) }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "حذف فعالیت دلخواه", tint = Color(0xFFB05B68))
                    }
                }
            }
        }
        item { Text("فعالیت‌های روزانه و برنامه هفتگی روی همین گوشی ذخیره می‌شوند و برای مشاهده به اینترنت نیاز ندارند.", fontSize = 10.sp, color = Color.Gray) }
    }
}

@Composable
private fun PracticePage(lesson:Lesson,speech:PersianSpeechController,isMistakeReview:Boolean,practiceMode:String,priorMistakes:List<MistakeRecord>,onFinish:(Int,Int,List<QuestionOutcome>)->Unit) {
 val questions=prioritizePracticeQuestions(lesson.questions, priorMistakes)
 var questionIndex by remember(lesson.title,questions) { mutableIntStateOf(0) }
 var selected by remember(lesson.title,questions) { mutableIntStateOf(-1) }
 var answerChecked by remember(lesson.title,questions) { mutableStateOf(false) }
 var finished by remember(lesson.title,questions) { mutableStateOf(false) }
 var hintVisible by remember(lesson.title,questions,practiceMode) { mutableStateOf(showPracticeHintInitially(practiceMode)) }
 val answers=remember(lesson.title,questions) { mutableStateListOf<Int>().apply { repeat(questions.size) { add(-1) } } }
 val question=questions[questionIndex]
 val correctCount=calculateQuizScore(questions,answers)
 LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(top=4.dp,bottom=24.dp)) {
  item {
   Card(colors=CardDefaults.cardColors(containerColor=Lilac),shape=RoundedCornerShape(22.dp)) {
    Column(Modifier.fillMaxWidth().padding(17.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
     Text("${lesson.icon} ${if(isMistakeReview) "مرور با آوا" else "تمرین با آوا"}",fontSize=19.sp,fontWeight=FontWeight.Bold,color=Ink)
     Text(lesson.title,fontSize=12.sp,color=Forest)
     Text(if(finished) "جلسه تمام شد؛ نتیجه‌ات را با هم مرور کنیم." else if(isMistakeReview) "این سؤال قبلاً پاسخ نادرست داشته؛ این بار با آرامش دوباره امتحان کن." else "آرام فکر کن. هر سؤال یک فرصت تازه برای یادگیری است.",fontSize=11.sp,color=Ink)
     if(!finished) {
      Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
       Text("سؤال ${questionIndex+1} از ${questions.size}",fontSize=11.sp,color=Ink)
       Text("${correctCount} پاسخ درست تا اینجا",fontSize=11.sp,color=Forest)
      }
      LinearProgressIndicator(progress={ (questionIndex+1).toFloat()/questions.size },modifier=Modifier.fillMaxWidth().height(7.dp),color=Forest,trackColor=Color(0xFFE8ECE9))
     }
    }
   }
  }
  if(!finished) {
   item {
    Card(colors=CardDefaults.cardColors(containerColor=Color.White),shape=RoundedCornerShape(18.dp)) {
     Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
      Text("با دقت بخوان 🌼",fontSize=12.sp,fontWeight=FontWeight.Bold,color=Forest)
      Text(question.prompt,fontSize=15.sp,fontWeight=FontWeight.SemiBold,color=Ink)
      Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
       OutlinedButton(onClick={ speech.speak(question.prompt + ". گزینه‌ها: " + question.options.joinToString(". ")) },enabled=speech.available && speech.enabled,modifier=Modifier.weight(1f)) { Text("شنیدن سؤال و گزینه‌ها",fontSize=10.sp) }
       OutlinedButton(onClick={ speech.stop() }) { Text("توقف",fontSize=10.sp) }
      }
      if (canOpenPracticeHint(practiceMode, answerChecked, selected == question.correctIndex)) {
       OutlinedButton(
        onClick={ hintVisible=!hintVisible },
        modifier=Modifier.fillMaxWidth()
       ) { Text(if(hintVisible) "بستن راهنمای آوا" else if(practiceMode == PRACTICE_MODE_CHALLENGE) "دیدن راهنما پس از تلاش" else "راهنمایی مرحله‌ای آوا 🌱") }
      }
      if(hintVisible) {
       Card(colors=CardDefaults.cardColors(containerColor=Color(0xFFFFF5DF)),shape=RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
         Text("سرنخ آوا؛ اول خودت فکر کن",fontSize=12.sp,fontWeight=FontWeight.Bold,color=Ink)
         Text(question.hint,fontSize=12.sp,color=Ink)
         OutlinedButton(
          onClick={ speech.speak(question.hint) },
          enabled=speech.available && speech.enabled,
          modifier=Modifier.fillMaxWidth()
         ) { Text("شنیدن سرنخ آوا") }
        }
       }
      }
      question.options.forEachIndexed { index,option ->
       val isCorrect=answerChecked && index==question.correctIndex
       val isWrong=answerChecked && index==selected && selected!=question.correctIndex
       Card(Modifier.fillMaxWidth().clickable(enabled=!answerChecked) { selected=index },
        colors=CardDefaults.cardColors(containerColor=when {
         isCorrect -> Color(0xFFE5F1E8)
         isWrong -> Rose
         selected==index -> Lilac
         else -> Color(0xFFF7F8F6)
        }),shape=RoundedCornerShape(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(11.dp),verticalAlignment=Alignment.CenterVertically) {
         RadioButton(selected=selected==index,onClick={ if(!answerChecked) selected=index },enabled=!answerChecked)
         Text(option,Modifier.weight(1f),fontSize=13.sp,color=Ink)
         if(isCorrect) Icon(Icons.Default.CheckCircle,contentDescription="پاسخ درست",tint=Forest)
         if(isWrong) Icon(Icons.Default.Close,contentDescription="پاسخ انتخاب‌شده نادرست",tint=Color(0xFFB05B68))
        }
       }
      }
      if(answerChecked) {
       val isCorrect=selected==question.correctIndex
       Text(if(isCorrect) "آفرین! پاسخ درست بود 🌟" else "اشکالی ندارد؛ با توضیح آوا یاد می‌گیریم 🌱",fontWeight=FontWeight.Bold,color=Forest,fontSize=13.sp)
       Text(question.explanation,fontSize=12.sp,color=Ink)
       Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick={ speech.speak(question.explanation) },enabled=speech.available && speech.enabled,modifier=Modifier.weight(1f)) { Text("شنیدن توضیح آوا",fontSize=10.sp) }
        OutlinedButton(onClick={ speech.stop() }) { Text("توقف",fontSize=10.sp) }
       }
       Button(onClick={
        if(questionIndex==questions.lastIndex) finished=true
        else { questionIndex++; selected=-1; answerChecked=false; hintVisible=showPracticeHintInitially(practiceMode) }
       },modifier=Modifier.fillMaxWidth()) { Text(if(questionIndex==questions.lastIndex) "دیدن نتیجه جلسه" else "سؤال بعدی") }
      } else {
       Button(onClick={ answers[questionIndex]=selected; answerChecked=true },enabled=selected>=0,modifier=Modifier.fillMaxWidth()) { Text("بررسی پاسخ") }
      }
     }
    }
   }
  } else {
   item {
    Card(colors=CardDefaults.cardColors(containerColor=Color.White),shape=RoundedCornerShape(20.dp)) {
     Column(Modifier.fillMaxWidth().padding(17.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
      Text("نتیجه تمرین تو 🌟",fontSize=18.sp,fontWeight=FontWeight.Bold,color=Ink)
      Text("${correctCount} پاسخ درست از ${questions.size} سؤال",fontSize=15.sp,color=Forest,fontWeight=FontWeight.Bold)
      LinearProgressIndicator(progress={ calculateAccuracyPercent(correctCount,questions.size)/100f },modifier=Modifier.fillMaxWidth().height(9.dp),color=Forest,trackColor=Color(0xFFE8ECE9))
      Text(when {
       correctCount==questions.size -> "فوق‌العاده بود! همه پاسخ‌ها درست بود. 🌈"
       correctCount==0 -> "نگران نباش. با مرور توضیح‌ها و تمرین دوباره بهتر می‌شوی. 🌱"
       else -> "تلاش خوبی کردی. پاسخ‌های نادرست را مرور کن و دوباره تمرین کن. 💛"
      },fontSize=12.sp,color=Ink)
     }
    }
   }
   item {
    Card(colors=CardDefaults.cardColors(containerColor=Lilac),shape=RoundedCornerShape(18.dp)) {
     Column(Modifier.fillMaxWidth().padding(15.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
      Text("مرور پاسخ‌ها",fontWeight=FontWeight.Bold,color=Ink)
      questions.forEachIndexed { index,item ->
       val isCorrect=answers[index]==item.correctIndex
       Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
        Text("${index+1}. ${if(isCorrect) "✓" else "•"} ${item.prompt}",fontSize=11.sp,fontWeight=FontWeight.SemiBold,color=Ink)
        if(!isCorrect) {
         Text("پاسخ درست: ${item.options[item.correctIndex]}",fontSize=11.sp,color=Forest)
         Text("سرنخ آوا: " + item.hint,fontSize=10.sp,color=Forest)
         Text(item.explanation,fontSize=10.sp,color=Color.Gray)
        }
       }
       if(index!=questions.lastIndex) Divider(color=Color(0xFFE5E8E3))
      }
     }
    }
   }
   item {
    Button(
     onClick={
      val outcomes=questions.mapIndexed { index,item -> QuestionOutcome(item.prompt,answers[index]==item.correctIndex) }
      onFinish(correctCount,questions.size,outcomes)
     },
     modifier=Modifier.fillMaxWidth()
    ) { Text(if(isMistakeReview) "ثبت نتیجه و بازگشت به فهرست مرور" else "ثبت نتیجه و بازگشت به درس‌ها") }
    OutlinedButton(onClick={
     answers.indices.forEach { answers[it]=-1 }
     questionIndex=0; selected=-1; answerChecked=false; finished=false; hintVisible=showPracticeHintInitially(practiceMode)
    },modifier=Modifier.fillMaxWidth()) { Text("یک بار دیگر تمرین می‌کنم") }
   }
  }
  item { Text("این پرسش‌ها تألیفی و تمرینی‌اند؛ هنوز با فصل‌ها و صفحه‌های نسخه رسمی کتاب تطبیق داده نشده‌اند.",fontSize=10.sp,color=Color.Gray) }
 }
}

@Composable
private fun BackupPage(
    password: String,
    onPassword: (String) -> Unit,
    confirmPassword: String,
    onConfirmPassword: (String) -> Unit,
    selectedFileName: String,
    message: String,
    busy: Boolean,
    onCreateBackup: () -> Unit,
    onChooseRestore: () -> Unit,
    onRestore: () -> Unit,
    onBack: () -> Unit
) {
    val passwordValid = validateBackupPassword(password)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("پشتیبان امن دنیای رشد من 🔐", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("تنظیمات، برنامه‌ها، آمار، دفتر مرور، PDFهای واردشده و متن‌های OCR در یک فایل رمزگذاری‌شده ذخیره می‌شوند.", fontSize = 11.sp, color = Ink)
                Text("رمزگذاری AES-256-GCM با کلید مشتق‌شده از گذرواژه؛ فایل بدون گذرواژه قابل بازیابی نیست.", fontSize = 10.sp, color = Forest)
            }
        }
        OutlinedTextField(
            value = password,
            onValueChange = onPassword,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("گذرواژه پشتیبان") },
            supportingText = { Text("حداقل ۱۲ نویسه و شامل حداقل یک حرف و یک عدد") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        OutlinedTextField(
            value = confirmPassword,
            onValueChange = onConfirmPassword,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("تکرار گذرواژه برای ساخت فایل") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ساخت پشتیبان جدید", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("پشتیبان قبلی تغییر نمی‌کند؛ محل ذخیره را خودت در فایل‌منیجر انتخاب می‌کنی.", fontSize = 10.sp, color = Color.Gray)
                Button(
                    onClick = onCreateBackup,
                    enabled = !busy && passwordValid && password == confirmPassword,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (busy) "در حال پردازش..." else "ساخت و ذخیره پشتیبان رمزگذاری‌شده")
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("بازیابی از فایل پشتیبان", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink)
                OutlinedButton(onClick = onChooseRestore, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("انتخاب فایل پشتیبان")
                }
                if (selectedFileName.isNotBlank()) {
                    Text("فایل انتخاب‌شده: $selectedFileName", fontSize = 10.sp, color = Forest)
                }
                Text("بازیابی، اطلاعات و کتابخانه فعلی را با نسخه داخل فایل جایگزین می‌کند. ابتدا از اطلاعات فعلی پشتیبان بگیر.", fontSize = 10.sp, color = Color(0xFF9A6B37))
                OutlinedButton(
                    onClick = onRestore,
                    enabled = !busy && selectedFileName.isNotBlank() && passwordValid,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (busy) "در حال بازیابی..." else "تأیید و بازیابی اطلاعات")
                }
            }
        }
        if (message.isNotBlank()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF1EC)), shape = RoundedCornerShape(14.dp)) {
                Text(message, Modifier.fillMaxWidth().padding(12.dp), fontSize = 11.sp, color = Ink)
            }
        }
        OutlinedButton(onClick = onBack, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("بازگشت به پنل والدین")
        }
        Text("گذرواژه را با رمز ورود والدین یکی انتخاب نکن؛ آن را در جای امن جداگانه نگه دار. بازیابی بدون گذرواژه ممکن نیست.", fontSize = 10.sp, color = Color.Gray)
    }
}

@Composable
private fun ParentPage(
    mode: String,
    onMode: (String) -> Unit,
    completed: Int,
    practiceCount: Int,
    correctCount: Int,
    mistakeRecords: List<MistakeRecord>,
    weeklyActivity: List<Pair<String, Int>>,
    lessonStats: List<Triple<String, Int, Int>>,
    weeklyLearningReport: LearningPeriodReport,
    monthlyLearningReport: LearningPeriodReport,
    speechStatus: String,
    onChangePin: () -> Unit,
    onBackup: () -> Unit,
    dailyStudyLimitMinutes: Int,
    todayStudySeconds: Long,
    practiceSupportMode: String,
    speechEnabled: Boolean,
    speechRate: Float,
    onStudyLimitChange: (Int) -> Unit,
    onPracticeModeChange: (String) -> Unit,
    onSpeechEnabledChange: (Boolean) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onDataManagement: () -> Unit,
    onLock: () -> Unit,
    weeklyRemindersEnabled: Boolean,
    weeklyReminderStatus: String,
    onWeeklyRemindersChange: (Boolean) -> Unit,
    weeklyPlan: List<WeeklyPlanItem>,
    onSaveWeeklyPlan: (List<WeeklyPlanItem>) -> Unit
) {
    var tab by remember { mutableStateOf("نمای کلی") }
    val accuracy = calculateAccuracyPercent(correctCount, practiceCount) / 100f
    val mistakeCount = mistakeRecords.size
    val mistakeSummaries = summarizeMistakesByLesson(mistakeRecords)
    val frequentMistakes = mostFrequentMistakes(mistakeRecords, 5)
    val maxActivity = weeklyActivity.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    LazyColumn(verticalArrangement = Arrangement.spacedBy(11.dp), contentPadding = PaddingValues(top = 3.dp, bottom = 20.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE7EEE9)), shape = RoundedCornerShape(23.dp)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("داشبورد والدین", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
                        Text("همراهی آگاهانه با مسیر رشد کودک", fontSize = 11.sp, color = Forest)
                        Text("داده‌ها از فعالیت‌های ثبت‌شده روی همین دستگاه هستند.", fontSize = 10.sp, color = Ink)
                    }
                    Text("👨‍👩‍👧", fontSize = 34.sp)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("نمای کلی", "گزارش", "آوا", "تنظیمات").forEach { label ->
                    val active = tab == label
                    Card(Modifier.weight(1f).clickable { tab = label }, colors = CardDefaults.cardColors(containerColor = if (active) Forest else Color.White), shape = RoundedCornerShape(12.dp)) {
                        Text(label, Modifier.fillMaxWidth().padding(vertical = 11.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (active) Color.White else Ink)
                    }
                }
            }
        }
        if (tab == "نمای کلی") {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ParentMetric("فعالیت امروز", completed.toString(), "✓", Modifier.weight(1f))
                    ParentMetric("کل پاسخ‌ها", practiceCount.toString(), "✎", Modifier.weight(1f))
                    ParentMetric("نیازمند مرور", mistakeCount.toString(), "↻", Modifier.weight(1f))
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("وضعیت تمرین‌ها", fontWeight = FontWeight.Bold, color = Ink)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("پاسخ درست ثبت‌شده", fontSize = 12.sp, color = Color.Gray)
                            Text("$correctCount از $practiceCount", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Forest)
                        }
                        LinearProgressIndicator(progress = { accuracy }, modifier = Modifier.fillMaxWidth().height(8.dp), color = Forest, trackColor = Color(0xFFE8ECE9))
                        Text(if (practiceCount == 0) "هنوز تمرینی ثبت نشده است." else "درستی پاسخ‌ها: " + (accuracy * 100).toInt() + "٪", fontSize = 11.sp, color = Color.Gray)
                        Text("این شاخص به‌تنهایی معیار تسلط درسی نیست.", fontSize = 10.sp, color = Color.Gray)
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(17.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("تنظیم سریع آموزش", fontWeight = FontWeight.Bold, color = Ink)
                        Text("حالت فعلی: $mode", fontSize = 12.sp, color = Ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("حضوری", "آنلاین").forEach { value -> FilterChip(selected = mode == value, onClick = { onMode(value) }, label = { Text(value) }) }
                        }
                        Text("این انتخاب برای شخصی‌سازی برنامه است و اتصال به سامانه مدرسه ایجاد نمی‌کند.", fontSize = 10.sp, color = Color.Gray)
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("دسترسی‌های والدین", fontWeight = FontWeight.Bold, color = Ink)
                        ParentActionRow("🔐", "تغییر رمز والدین", "به‌روزرسانی قفل اختصاصی", onChangePin)
                        Divider(color = Color(0xFFEDEFEA))
                        ParentActionRow("🔒", "قفل پنل والدین", "بازگشت امن به فضای کودک", onLock)
                    }
                }
            }
        } else if (tab == "گزارش") {
            item {
                LearningReportCard(weeklyLearningReport, monthlyLearningReport)
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                        Text("تکمیل فعالیت‌های برنامه در هفت روز اخیر", fontWeight = FontWeight.Bold, color = Ink)
                        weeklyActivity.forEachIndexed { index, item ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(if (index == 0) "امروز" else item.first, fontSize = 11.sp, color = Ink)
                                    Text(item.second.toString() + " فعالیت", fontSize = 11.sp, color = Forest, fontWeight = FontWeight.SemiBold)
                                }
                                LinearProgressIndicator(progress = { item.second.toFloat() / maxActivity }, modifier = Modifier.fillMaxWidth().height(7.dp), color = Forest, trackColor = Color(0xFFE9EEEA))
                            }
                        }
                        Text("نمودار تعداد فعالیت‌های علامت‌خورده را نشان می‌دهد، نه نمره یا کیفیت یادگیری.", fontSize = 10.sp, color = Color.Gray)
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("گزارش تفکیکی درس‌ها", fontWeight = FontWeight.Bold, color = Ink)
                        lessonStats.forEach { stat ->
                            val rate = calculateAccuracyPercent(stat.third, stat.second) / 100f
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(stat.first, fontSize = 12.sp, color = Ink)
                                    Text(if (stat.second == 0) "بدون تمرین" else "${stat.third} از ${stat.second} پاسخ درست", fontSize = 10.sp, color = Forest)
                                }
                                LinearProgressIndicator(progress = { rate }, modifier = Modifier.fillMaxWidth().height(6.dp), color = Forest, trackColor = Color(0xFFE9EEEA))
                            }
                        }
                        Text("این درصد از پاسخ‌های ثبت‌شده در تمرین‌های تألیفی برنامه محاسبه شده است؛ معیار رسمی تسلط درسی نیست.", fontSize = 10.sp, color = Color.Gray)
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("خطاهای نیازمند مرور", fontWeight = FontWeight.Bold, color = Ink)
                        if (mistakeSummaries.isEmpty()) {
                            Text("در حال حاضر سؤال حل‌نشده‌ای در دفتر مرور ثبت نشده است.", fontSize = 11.sp, color = Forest)
                        } else {
                            mistakeSummaries.forEach { summary ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(summary.lessonTitle, fontSize = 11.sp, color = Ink)
                                    Text("${summary.questionCount} سؤال · ${summary.wrongAttempts} بار اشتباه", fontSize = 10.sp, color = Forest)
                                }
                            }
                            Divider(color = Color(0xFFEDEFEA))
                            Text("پرسش‌های پرتکرار", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                            frequentMistakes.forEach { record ->
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(record.questionPrompt, fontSize = 10.sp, color = Ink)
                                    Text("${record.lessonTitle} · ${record.wrongAttempts} بار اشتباه", fontSize = 9.sp, color = Forest)
                                }
                            }
                        }
                        Text("این فهرست خطاهای حل‌نشدهٔ تمرین‌های تألیفی برنامه و سؤال‌های کتابیِ تأییدشده توسط والدین را نشان می‌دهد؛ پس از پاسخ درست مجدد، سؤال از دفتر مرور حذف می‌شود.", fontSize = 10.sp, color = Color.Gray)
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Rose), shape = RoundedCornerShape(17.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("حدود گزارش", fontWeight = FontWeight.Bold, color = Ink)
                        Text("ثبت زمان از نسخه ۱.۱۸ به بعد و فقط هنگام حضور برنامه در صفحه تمرین یا مطالعه PDF انجام می‌شود. داده‌های قبلی به گذشته نسبت داده نمی‌شوند. درصد پاسخ درست نیز به‌دلیل محدود بودن بانک تألیفی، معیار رسمی تسلط نیست.", fontSize = 11.sp, color = Ink)
                    }
                }
            }
        } else if (tab == "آوا") {
            item {
                AdaptiveWeeklyPlanSection(
                    lessonStats = lessonStats,
                    mistakeRecords = mistakeRecords,
                    weeklyPlan = weeklyPlan,
                    schoolMode = mode,
                    onSaveWeeklyPlan = onSaveWeeklyPlan
                )
            }
        } else {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("امنیت و حریم خصوصی", fontWeight = FontWeight.Bold, color = Ink)
                        Text("اطلاعات آموزشی فعلی روی دستگاه ذخیره می‌شود؛ حساب ابری یا همگام‌سازی سرور در این نسخه وجود ندارد.", fontSize = 11.sp, color = Color.Gray)
                        ParentActionRow("🔑", "تغییر رمز والدین", "رمز شش‌رقمی اختصاصی", onChangePin)
                        Divider(color = Color(0xFFEDEFEA))
                        ParentActionRow("🗄️", "پشتیبان‌گیری و بازیابی", "ذخیره رمزگذاری‌شده تنظیمات و کتاب‌ها", onBackup)
                        Divider(color = Color(0xFFEDEFEA))
                        ParentActionRow("🧹", "مدیریت و حذف داده‌ها", "پاک‌سازی انتخابی آمار یا فایل‌های کتاب", onDataManagement)
                        Divider(color = Color(0xFFEDEFEA))
                        ParentActionRow("🚪", "خروج و قفل پنل", "بستن دسترسی والدین", onLock)
                    }
                }
            }
            item {
                ParentLearningControls(
                    dailyStudyLimitMinutes = dailyStudyLimitMinutes,
                    todayStudySeconds = todayStudySeconds,
                    practiceSupportMode = practiceSupportMode,
                    speechEnabled = speechEnabled,
                    speechRate = speechRate,
                    speechStatus = speechStatus,
                    onStudyLimitChange = onStudyLimitChange,
                    onPracticeModeChange = onPracticeModeChange,
                    onSpeechEnabledChange = onSpeechEnabledChange,
                    onSpeechRateChange = onSpeechRateChange,
                    weeklyRemindersEnabled = weeklyRemindersEnabled,
                    weeklyReminderStatus = weeklyReminderStatus,
                    onWeeklyRemindersChange = onWeeklyRemindersChange
                )
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(17.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("وضعیت امکانات برنامه", fontWeight = FontWeight.Bold, color = Ink)
                        ParentStatus("کتابخانه PDF و OCR فارسی", "فعال؛ خروجی OCR نیازمند بازبینی والد")
                        ParentStatus("بانک تمرین تألیفی", "۲۸ پرسش چندمرحله‌ای فعال؛ تطبیق رسمی فصل‌به‌فصل انجام نشده")
                        ParentStatus("صدای فارسی آفلاین", speechStatus)
                        ParentStatus("مربی هوشمند مکالمه‌ای", "در این نسخه پیاده‌سازی نشده")
                        ParentStatus("گزارش خطاهای حل‌نشده", "فعال؛ تمرین‌های تألیفی و سؤال‌های کتابی تأییدشده")
                        ParentStatus("زمان مطالعه", "ثبت تعامل صفحه تا ۲ دقیقه پس از آخرین لمس؛ توقف هنگام پس‌زمینه یا خروج")
                        ParentStatus("گزارش هفتگی/ماهانه", "۷ و ۳۰ روز اخیر؛ تلاش و پاسخ به تفکیک درس، بدون ادعای تسلط رسمی")
                        ParentStatus("یادآوری برنامه", weeklyReminderStatus)
                        ParentStatus("گزارش تحلیلی تسلط", "هنوز معتبر نیست؛ بانک سؤال جامع و تطبیق فصل‌به‌فصل لازم است")
                    }
                }
            }
        }
    }
}



@Composable
private fun ParentLearningControls(
    dailyStudyLimitMinutes: Int,
    todayStudySeconds: Long,
    practiceSupportMode: String,
    speechEnabled: Boolean,
    speechRate: Float,
    speechStatus: String,
    onStudyLimitChange: (Int) -> Unit,
    onPracticeModeChange: (String) -> Unit,
    onSpeechEnabledChange: (Boolean) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    weeklyRemindersEnabled: Boolean,
    weeklyReminderStatus: String,
    onWeeklyRemindersChange: (Boolean) -> Unit
) {
    val progress = if (dailyStudyLimitMinutes <= 0) 0f else {
        (todayStudySeconds.toFloat() / (dailyStudyLimitMinutes * 60f)).coerceIn(0f, 1f)
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("کنترل مطالعه کودک", fontWeight = FontWeight.Bold, color = Ink)
            Text("سقف روزانه زمان تعامل در تمرین و مطالعه PDF", fontSize = 12.sp, color = Ink)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                dailyStudyLimitOptions.forEach { minutes ->
                    FilterChip(
                        selected = dailyStudyLimitMinutes == minutes,
                        onClick = { onStudyLimitChange(minutes) },
                        label = { Text(if (minutes == 0) "بدون سقف" else "${minutes} دقیقه") }
                    )
                }
            }
            Text(
                if (dailyStudyLimitMinutes == 0) {
                    "محدودیت روزانه خاموش است؛ زمان تعامل همچنان ثبت می‌شود."
                } else {
                    "امروز ${formatStudyDuration(todayStudySeconds)} از سقف ${dailyStudyLimitMinutes} دقیقه تعامل ثبت شده است."
                },
                fontSize = 10.sp,
                color = Forest
            )
            if (dailyStudyLimitMinutes > 0) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(7.dp),
                    color = Forest,
                    trackColor = Color(0xFFE9EEEA)
                )
                Text(
                    if (progress >= 1f) "سقف امروز تکمیل شده؛ صفحه تمرین و PDF تا روز بعد قفل می‌شود."
                    else "با رسیدن به سقف، ورود به تمرین و PDF تا روز بعد متوقف می‌شود.",
                    fontSize = 10.sp,
                    color = Color.Gray
                )
            }
            Divider(color = Color(0xFFEDEFEA))
            Text("حالت کمک آوا در تمرین", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                practiceModeOptions.forEach { option ->
                    FilterChip(
                        selected = practiceSupportMode == option,
                        onClick = { onPracticeModeChange(option) },
                        label = { Text(option) }
                    )
                }
            }
            Text(
                when (normalizePracticeMode(practiceSupportMode)) {
                    PRACTICE_MODE_GUIDED -> "راهنمای آوا از ابتدای هر سؤال باز است؛ کودک می‌تواند آن را ببندد."
                    PRACTICE_MODE_CHALLENGE -> "راهنما تا زمانی که پاسخ اشتباه بررسی نشود پنهان می‌ماند."
                    else -> "راهنما به انتخاب کودک و با زدن دکمه نمایش داده می‌شود."
                },
                fontSize = 10.sp,
                color = Color.Gray
            )
            Divider(color = Color(0xFFEDEFEA))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("صدای فارسی آوا", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Text(
                        if (speechEnabled) speechStatus else "صدا خاموش است؛ متن و تمرین‌ها همچنان قابل استفاده‌اند.",
                        fontSize = 10.sp,
                        color = Color.Gray
                    )
                }
                Switch(checked = speechEnabled, onCheckedChange = onSpeechEnabledChange)
            }
            Text("سرعت خواندن: ${speechRate.toString().replace('.', '٫')}×", fontSize = 11.sp, color = Ink)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                speechRateOptions.forEach { rate ->
                    FilterChip(
                        selected = kotlin.math.abs(speechRate - rate) < 0.01f,
                        onClick = { onSpeechRateChange(rate) },
                        enabled = speechEnabled,
                        label = { Text("${rate.toString().replace('.', '٫')}×") }
                    )
                }
            }
            Text("سرعت و روشن/خاموش بودن صدا روی همین گوشی ذخیره می‌شود. در دسترس بودن گفتار فارسی به موتور و صدای نصب‌شده در Android وابسته است.", fontSize = 10.sp, color = Color.Gray)
            Divider(color = Color(0xFFEDEFEA))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("یادآوری برنامه هفتگی", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Text(weeklyReminderStatus, fontSize = 10.sp, color = if (weeklyRemindersEnabled) Forest else Color.Gray)
                }
                Switch(
                    checked = weeklyRemindersEnabled,
                    onCheckedChange = onWeeklyRemindersChange
                )
            }
            Text(
                "در زمان هر رویداد ثبت‌شده، یک اعلان روی همین گوشی نمایش داده می‌شود. زمان اعلان تقریبی است و ممکن است مدیریت باتری Android آن را به تأخیر بیندازد.",
                fontSize = 10.sp,
                color = Color.Gray
            )
        }
    }
}

@Composable
private fun DataManagementPage(
    bookCount: Int,
    practiceCount: Int,
    mistakeCount: Int,
    todayStudySeconds: Long,
    message: String,
    busy: Boolean,
    onClearLearningData: () -> Unit,
    onDeleteAllBooks: () -> Unit,
    onBack: () -> Unit
) {
    var confirmation by remember { mutableStateOf("") }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(11.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 22.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE7EEE9)), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("مدیریت داده‌های کودک", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text("پاک‌سازی‌ها فقط روی همین دستگاه انجام می‌شوند. هر عملیات جداگانه تأیید می‌خواهد.", fontSize = 11.sp, color = Ink)
                    Text("پیش از حذف، در صورت نیاز از پنل والدین پشتیبان رمزگذاری‌شده بساز.", fontSize = 10.sp, color = Forest)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("آمار و پیشرفت آموزشی", fontWeight = FontWeight.Bold, color = Ink)
                    Text("کل پاسخ‌های ثبت‌شده: $practiceCount", fontSize = 11.sp, color = Ink)
                    Text("سؤال‌های نیازمند مرور: $mistakeCount", fontSize = 11.sp, color = Ink)
                    Text("زمان تعامل ثبت‌شده امروز: ${formatStudyDuration(todayStudySeconds)}", fontSize = 11.sp, color = Ink)
                    Text("این عملیات آمار تمرین، گزارش‌های روزانه/ماهانه و دفتر مرور را پاک می‌کند؛ رمز والدین، تنظیمات صدا، سقف مطالعه، برنامه هفتگی و PDFها باقی می‌مانند.", fontSize = 10.sp, color = Color.Gray)
                    Button(
                        onClick = { confirmation = "learning" },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("پاک‌کردن آمار و زمان‌های ثبت‌شده") }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("کتاب‌های واردشده", fontWeight = FontWeight.Bold, color = Ink)
                    Text("$bookCount فایل PDF در کتابخانه ثبت شده است.", fontSize = 11.sp, color = Ink)
                    Text("این عملیات همه PDFهای واردشده، پوشه‌های OCR، نشانک‌ها، آخرین صفحه مطالعه و فهرست فصل‌های ثبت‌شده را حذف می‌کند. کتاب‌های اصلی دستگاه یا فایل‌های خارج از برنامه تغییر نمی‌کنند.", fontSize = 10.sp, color = Color.Gray)
                    OutlinedButton(
                        onClick = { confirmation = "books" },
                        enabled = !busy && bookCount > 0,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("حذف همه PDFها و داده‌های OCR") }
                }
            }
        }
        if (message.isNotBlank()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF1EC)), shape = RoundedCornerShape(14.dp)) {
                    Text(message, Modifier.fillMaxWidth().padding(12.dp), fontSize = 11.sp, color = Ink)
                }
            }
        }
        item {
            OutlinedButton(onClick = onBack, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("بازگشت به پنل والدین")
            }
        }
    }

    if (confirmation == "learning") {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmation = "" },
            title = { Text("پاک‌کردن آمار آموزشی؟") },
            text = { Text("تعداد تمرین‌ها، پاسخ‌های درست، زمان‌های ثبت‌شده و دفتر مرور حذف می‌شوند. این کار قابل بازگردانی نیست مگر اینکه فایل پشتیبان داشته باشی.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmation = ""
                        onClearLearningData()
                    },
                    enabled = !busy
                ) { Text("تأیید و پاک‌کردن") }
            },
            dismissButton = {
                TextButton(onClick = { confirmation = "" }, enabled = !busy) { Text("انصراف") }
            }
        )
    }

    if (confirmation == "books") {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmation = "" },
            title = { Text("حذف همه کتاب‌های واردشده؟") },
            text = { Text("تمام PDFهای کتابخانه و فایل‌های OCR و نشانک‌های وابسته حذف می‌شوند. این عملیات روی فایل‌های اصلی خارج از برنامه اثری ندارد و بدون پشتیبان قابل بازگشت نیست.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmation = ""
                        onDeleteAllBooks()
                    },
                    enabled = !busy
                ) { Text("تأیید و حذف کتاب‌ها") }
            },
            dismissButton = {
                TextButton(onClick = { confirmation = "" }, enabled = !busy) { Text("انصراف") }
            }
        )
    }
}

@Composable
private fun LearningReportCard(
    weeklyReport: LearningPeriodReport,
    monthlyReport: LearningPeriodReport
) {
    var periodDays by remember { mutableIntStateOf(7) }
    val report = if (periodDays == 7) weeklyReport else monthlyReport
    val today = java.time.LocalDate.now()
    val maxStudySeconds = report.days.maxOfOrNull { it.studySeconds }?.coerceAtLeast(1L) ?: 1L
    val accuracy = calculateAccuracyPercent(report.correctAnswers, report.practiceAttempts)

    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(17.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Text("زمان مطالعه و تلاش آموزشی", fontWeight = FontWeight.Bold, color = Ink)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = periodDays == 7,
                    onClick = { periodDays = 7 },
                    label = { Text("۷ روز اخیر") }
                )
                FilterChip(
                    selected = periodDays == 30,
                    onClick = { periodDays = 30 },
                    label = { Text("۳۰ روز اخیر") }
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("زمان مطالعه ثبت‌شده", fontSize = 10.sp, color = Color.Gray)
                    Text(formatStudyDuration(report.totalStudySeconds), fontSize = 15.sp, color = Forest, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("روزهای فعال", fontSize = 10.sp, color = Color.Gray)
                    Text("${report.activeDays} از ${periodDays} روز", fontSize = 15.sp, color = Forest, fontWeight = FontWeight.Bold)
                }
            }
            Divider(color = Color(0xFFEDEFEA))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("پاسخ‌های ثبت‌شده", fontSize = 10.sp, color = Color.Gray)
                    Text(report.practiceAttempts.toString(), fontSize = 15.sp, color = Ink, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("درستی پاسخ‌ها", fontSize = 10.sp, color = Color.Gray)
                    Text(if (report.practiceAttempts == 0) "بدون تمرین" else "${accuracy}٪", fontSize = 15.sp, color = Ink, fontWeight = FontWeight.Bold)
                }
            }
            Text("زمان هر روز", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            report.days.asReversed().forEach { day ->
                val progress = (day.studySeconds.toFloat() / maxStudySeconds.toFloat()).coerceIn(0f, 1f)
                val weekday = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")[(day.date.dayOfWeek.value + 1) % 7]
                val dayLabel = if (day.date == today) "امروز" else "${weekday} ${day.date.dayOfMonth}"
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(dayLabel, fontSize = 10.sp, color = Ink)
                        Text("${formatStudyDuration(day.studySeconds)} · ${day.practiceAttempts} پاسخ", fontSize = 10.sp, color = Forest)
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = Forest,
                        trackColor = Color(0xFFE9EEEA)
                    )
                }
            }
            Divider(color = Color(0xFFEDEFEA))
            Text("تلاش به تفکیک درس", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            if (report.lessons.isEmpty()) {
                Text("در این بازه جلسه تمرینی ثبت‌شده‌ای وجود ندارد.", fontSize = 10.sp, color = Color.Gray)
            } else {
                report.lessons.forEach { lesson ->
                    val lessonAccuracy = calculateAccuracyPercent(lesson.correctAnswers, lesson.attempts)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(lesson.lessonTitle, fontSize = 11.sp, color = Ink)
                            Text("${lesson.correctAnswers} از ${lesson.attempts} · ${lessonAccuracy}٪", fontSize = 10.sp, color = Forest)
                        }
                        LinearProgressIndicator(
                            progress = { lessonAccuracy / 100f },
                            modifier = Modifier.fillMaxWidth().height(5.dp),
                            color = Forest,
                            trackColor = Color(0xFFE9EEEA)
                        )
                    }
                }
            }
            Text(
                "زمان فقط در صفحه تمرین و PDF و تا دو دقیقه پس از آخرین لمس/حرکت ثبت می‌شود؛ مطالعه طولانی بدون لمس ممکن است کمتر محاسبه شود. این عدد معیار قطعی توجه یا یادگیری نیست.",
                fontSize = 10.sp,
                color = Color.Gray
            )
        }
    }
}

@Composable
private fun ParentMetric(title: String, value: String, icon: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(icon, fontSize = 20.sp)
            Text(value, fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Forest)
            Text(title, fontSize = 10.sp, color = Color.Gray)
        }
    }
}

@Composable
private fun ParentActionRow(icon: String, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(icon, fontSize = 22.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = Ink)
            Text(subtitle, fontSize = 10.sp, color = Color.Gray)
        }
        Icon(Icons.Default.ChevronLeft, contentDescription = null, tint = Forest)
    }
}

@Composable
private fun ParentStatus(title: String, status: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
        Text(status, fontSize = 10.sp, color = Color.Gray)
    }
}

@Composable
private fun MetricCard(title: String, value: String) {
    ParentMetric(title, value, "•", Modifier.fillMaxWidth())
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text(subtitle, fontSize = 11.sp, color = Forest)
    }
}