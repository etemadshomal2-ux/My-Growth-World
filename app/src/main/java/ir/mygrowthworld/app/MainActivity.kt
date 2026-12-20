package ir.mygrowthworld.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.launch

private val ComponentActivity.dataStore by preferencesDataStore(name = "growth_world")
private val Forest = Color(0xFF688B78)
private val Ink = Color(0xFF303A38)
private val Canvas = Color(0xFFF1F2EF)
private val Lilac = Color(0xFFEDE7F6)
private val Rose = Color(0xFFF9E5EB)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GrowthApp() }
    }
}

private data class Lesson(val title: String, val subject: String, val icon: String)
private val lessons = listOf(
    Lesson("ریاضی", "تمرین عددها و مسئله‌ها", "🔢"),
    Lesson("فارسی و نگارش", "خواندن، واژه‌ها و نوشتن", "📚"),
    Lesson("علوم", "کشف دنیای اطراف", "🔬"),
    Lesson("مطالعات اجتماعی", "زندگی و جامعه", "🌍"),
    Lesson("قرآن", "روخوانی و پیام‌های قرآنی", "🌱"),
    Lesson("هدیه‌های آسمان", "مهربانی و ارزش‌ها", "💛"),
    Lesson("انگلیسی", "واژه‌های ساده و روزمره", "🔤")
)

@Composable
private fun GrowthApp() {
    var page by remember { mutableStateOf("خانه") }
    var parentUnlocked by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var selectedLesson by remember { mutableStateOf(lessons.first()) }
    var answer by remember { mutableStateOf("") }
    var showHint by remember { mutableStateOf(false) }
    val activity = androidx.compose.ui.platform.LocalContext.current as ComponentActivity
    val scope = rememberCoroutineScope()
    val done by activity.dataStore.data.collectAsState(initial = androidx.datastore.preferences.core.emptyPreferences())
    val completed = done.asMap().filterKeys { it.name.startsWith("task_") }.filterValues { it == true }.keys.map { it.name.removePrefix("task_") }.toSet()
    val tasks = listOf("آماده شدن و صبحانه", "مرور کوتاه درس‌ها", "مدرسه و کلاس‌ها", "استراحت و بازی آزاد", "انجام تکالیف", "مطالعه و تمرین با آوا", "آماده‌سازی وسایل فردا")

    MaterialTheme(colorScheme = lightColorScheme(primary = Forest, background = Canvas, surface = Color.White, onSurface = Ink)) {
        Scaffold(
            containerColor = Canvas,
            bottomBar = {
                NavigationBar(containerColor = Color.White) {
                    listOf("خانه", "درس‌ها", "برنامه", "والدین").forEach { item ->
                        NavigationBarItem(
                            selected = page == item,
                            onClick = { if (item == "والدین" && !parentUnlocked) page = "ورود والدین" else page = item },
                            icon = { Icon(when (item) { "خانه" -> Icons.Default.Home; "درس‌ها" -> Icons.Default.MenuBook; "برنامه" -> Icons.Default.CalendarMonth; else -> Icons.Default.FamilyRestroom }, null) },
                            label = { Text(item, fontSize = 11.sp) }
                        )
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("دنیای رشد من", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink)
                        Text("هر روز یک قدم به سوی رشد 🌷", fontSize = 12.sp, color = Forest)
                    }
                    Text("آوا 🌼", modifier = Modifier.background(Rose, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 9.dp), color = Ink, fontWeight = FontWeight.SemiBold)
                }
                when (page) {
                    "خانه" -> HomePage(onLesson = { selectedLesson = it; page = "تمرین" }, onSchedule = { page = "برنامه" })
                    "درس‌ها" -> LessonsPage(onSelect = { selectedLesson = it; page = "تمرین" })
                    "برنامه" -> SchedulePage(tasks, completed) { task, checked -> scope.launch { activity.dataStore.edit { it[booleanPreferencesKey("task_$task")] = checked } } }
                    "ورود والدین" -> ParentLogin(pin, { pin = it }, { if (pin == "2468") { parentUnlocked = true; page = "والدین" } }, { page = "خانه" })
                    "والدین" -> ParentPage(onLock = { parentUnlocked = false; page = "خانه" })
                    "تمرین" -> PracticePage(selectedLesson, answer, { answer = it }, showHint, { showHint = !showHint }, { answer = ""; showHint = false; page = "درس‌ها" })
                    else -> HomePage(onLesson = { selectedLesson = it; page = "تمرین" }, onSchedule = { page = "برنامه" })
                }
            }
        }
    }
}

@Composable
private fun HomePage(onLesson: (Lesson) -> Unit, onSchedule: () -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(24.dp)) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("سلام قهرمان کوچولو! 💜", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("من آوا هستم. امروز با هم چیزهای تازه یاد می‌گیریم.", fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onSchedule) { Text("برنامه امروز") }
                    }
                    Text("🧸", fontSize = 48.sp)
                }
            }
        }
        item { SectionTitle("شروع یادگیری", "پایه چهارم ابتدایی") }
        items(lessons.take(4)) { lesson -> LessonCard(lesson, onClick = { onLesson(lesson) }) }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Rose), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("یادت نرود 🌸", fontWeight = FontWeight.Bold)
                    Text("بین درس‌ها کمی استراحت کن، آب بنوش و بازی آزاد داشته باش.", fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun LessonsPage(onSelect: (Lesson) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { SectionTitle("کتابخانه درس‌ها", "محتوای پایه چهارم") }
        items(lessons) { LessonCard(it, onClick = { onSelect(it) }) }
        item { Text("محتوای کامل کتاب‌های رسمی و بانک پرسش‌ها هنوز به این نسخه اضافه نشده است.", color = Color.Gray, fontSize = 11.sp) }
    }
}

@Composable
private fun LessonCard(lesson: Lesson, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(lesson.icon, fontSize = 28.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(lesson.title, fontWeight = FontWeight.Bold, color = Ink)
                Text(lesson.subject, fontSize = 12.sp, color = Color.Gray)
            }
            Icon(Icons.Default.ChevronLeft, null, tint = Forest)
        }
    }
}

@Composable
private fun SchedulePage(tasks: List<String>, completed: Set<String>, onToggle: (String, Boolean) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
        item { SectionTitle("برنامه روزانه من", "قابل تنظیم با ساعت واقعی مدرسه") }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(18.dp)) {
                Text("این برنامه پیشنهادی است؛ والدین می‌توانند آن را با برنامه مدرسه و کلاس‌های آنلاین هماهنگ کنند.", Modifier.padding(14.dp), fontSize = 12.sp)
            }
        }
        items(tasks) { task ->
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(15.dp)) {
                Row(Modifier.fillMaxWidth().clickable { onToggle(task, task !in completed) }.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = task in completed, onCheckedChange = { onToggle(task, it) })
                    Text(task, Modifier.weight(1f), fontSize = 13.sp)
                    if (task in completed) Icon(Icons.Default.CheckCircle, null, tint = Forest)
                }
            }
        }
    }
}

@Composable
private fun PracticePage(lesson: Lesson, answer: String, onAnswer: (String) -> Unit, hint: Boolean, onHint: () -> Unit, onDone: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionTitle("تمرین با آوا", lesson.title)
        Card(colors = CardDefaults.cardColors(containerColor = Lilac), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(18.dp)) {
                Text("🌼 آوا می‌پرسد:", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(if (lesson.title == "ریاضی") "اگر ۲۴ شکلات را بین ۴ نفر به طور مساوی تقسیم کنیم، سهم هر نفر چند شکلات می‌شود؟" else "یک چیز تازه که امروز درباره «${lesson.title}» یاد گرفتی، با زبان خودت توضیح بده.")
            }
        }
        OutlinedTextField(value = answer, onValueChange = onAnswer, modifier = Modifier.fillMaxWidth(), label = { Text("پاسخ من") }, minLines = 2)
        OutlinedButton(onClick = onHint) { Text(if (hint) "پنهان کردن راهنمایی" else "یک راهنمایی می‌خواهم") }
        if (hint) Text(if (lesson.title == "ریاضی") "راهنمایی: ۴ گروه مساوی بساز و ۲۴ را به ۴ قسمت برابر تقسیم کن." else "راهنمایی: به مثال‌های کتاب و چیزهایی که در زندگی دیده‌ای فکر کن.", color = Forest)
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("پایان تمرین") }
        Text("این تمرین نمونه است و هنوز از متن کتاب رسمی استخراج نشده است.", color = Color.Gray, fontSize = 11.sp)
    }
}

@Composable
private fun ParentLogin(pin: String, onPin: (String) -> Unit, onEnter: () -> Unit, onCancel: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("ورود والدین", "بخش مدیریت بزرگسالان")
        Text("رمز آزمایشی این نسخه ۲۴۶۸ است؛ برای حفاظت واقعی مناسب نیست.", fontSize = 12.sp, color = Color.Gray)
        OutlinedTextField(value = pin, onValueChange = onPin, label = { Text("رمز والدین") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = onEnter, modifier = Modifier.fillMaxWidth()) { Text("ورود") }
        TextButton(onClick = onCancel) { Text("بازگشت") }
    }
}

@Composable
private fun ParentPage(onLock: () -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SectionTitle("پنل والدین", "مدیریت و همراهی کودک") }
        item { ParentInfo("برنامه و زمان‌بندی", "تنظیم برنامه باید با ساعات واقعی مدرسه هماهنگ شود.") }
        item { ParentInfo("کتاب‌ها و محتوای آموزشی", "واردسازی PDF و OCR در این نسخه پیاده‌سازی نشده است.") }
        item { ParentInfo("گزارش پیشرفت", "گزارش تحلیلی چندجلسه‌ای در نسخه توسعه‌یافته اضافه می‌شود.") }
        item { ParentInfo("حریم خصوصی", "اطلاعات این نمونه روی دستگاه ذخیره می‌شود و مجوز اینترنت درخواست نمی‌کند.") }
        item { Button(onClick = onLock, modifier = Modifier.fillMaxWidth()) { Text("قفل پنل و بازگشت") } }
    }
}

@Composable
private fun ParentInfo(title: String, detail: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(15.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Text(detail, fontSize = 12.sp, color = Color.Gray)
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text(subtitle, fontSize = 12.sp, color = Forest)
    }
}
