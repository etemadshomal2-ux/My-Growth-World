package ir.mygrowthworld.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val adaptiveWeekdayNames = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")

@Composable
internal fun AdaptiveWeeklyPlanSection(
    lessonStats: List<Triple<String, Int, Int>>,
    mistakeRecords: List<MistakeRecord>,
    weeklyPlan: List<WeeklyPlanItem>,
    schoolMode: String,
    onSaveWeeklyPlan: (List<WeeklyPlanItem>) -> Unit
) {
    val insights = remember(lessonStats, mistakeRecords) {
        buildAdaptiveLessonInsights(lessonStats, mistakeRecords)
    }
    val suggestions = remember(lessonStats, mistakeRecords, weeklyPlan, schoolMode) {
        buildAdaptiveWeeklySuggestions(lessonStats, mistakeRecords, weeklyPlan, schoolMode)
    }
    var message by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFFE7EEE9)),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("برنامه هفتگی پیشنهادی آوا 🌱", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF303A38))
                Text(
                    "آوا از آمار تمرین و دفتر مرور همین گوشی، حداکثر سه جلسه کوتاه پیشنهاد می‌دهد. هیچ پیشنهادی بدون تأیید والد به برنامه کودک اضافه نمی‌شود.",
                    fontSize = 11.sp,
                    color = Color(0xFF303A38)
                )
                Text(
                    if (schoolMode.equals("آنلاین", ignoreCase = true))
                        "حالت آنلاین: ساعت کلاس‌ها را پیش از تأیید با تقویم تطبیق بده."
                    else "پیشنهادها در بازه صبح هستند و با برنامه ثبت‌شده مقایسه می‌شوند.",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(17.dp)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text("وضعیت هفت درس", fontWeight = FontWeight.Bold, color = Color(0xFF303A38))
                insights.forEachIndexed { index, insight ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(insight.lessonTitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF303A38))
                                Text(insight.statusLabel, fontSize = 10.sp, color = if (insight.priority >= 600) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            }
                            Text(
                                insight.accuracyPercent?.let { "${it}٪" } ?: "بدون داده",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF688B78)
                            )
                        }
                        if (insight.accuracyPercent != null) {
                            LinearProgressIndicator(
                                progress = { (insight.accuracyPercent / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                color = Color(0xFF688B78),
                                trackColor = Color(0xFFE8ECE9)
                            )
                            Text(
                                "${insight.correctAnswers} پاسخ درست از ${insight.attempts} پاسخ · ${insight.unresolvedQuestions} پرسش حل‌نشده",
                                fontSize = 9.sp,
                                color = Color.Gray
                            )
                        } else {
                            Text("هنوز تمرینی ثبت نشده است؛ نبود داده نشانه ضعف نیست.", fontSize = 9.sp, color = Color.Gray)
                        }
                    }
                    if (index != insights.lastIndex) Divider(color = Color(0xFFEDEFEA))
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(17.dp)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text("پیشنهادهای این هفته", fontWeight = FontWeight.Bold, color = Color(0xFF303A38))
                if (suggestions.isEmpty()) {
                    Text(
                        "پیشنهاد تازه‌ای نداریم؛ ممکن است عملکرد ثبت‌شده مناسب باشد یا زمان‌های صبح در تقویم پر شده باشند.",
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                } else {
                    suggestions.forEachIndexed { index, suggestion ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${adaptiveWeekdayNames[suggestion.day]} · ${suggestion.time}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF688B78)
                                )
                                Spacer(Modifier.weight(1f))
                                Text("${suggestion.durationMinutes} دقیقه", fontSize = 10.sp, color = Color.Gray)
                            }
                            Text(suggestion.lessonTitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF303A38))
                            Text(suggestion.reason, fontSize = 10.sp, color = Color.Gray)
                        }
                        if (index != suggestions.lastIndex) Divider(color = Color(0xFFEDEFEA))
                    }
                    Button(
                        onClick = {
                            val merged = mergeAdaptiveWeeklySuggestions(weeklyPlan, suggestions)
                            val added = (merged.size - weeklyPlan.size).coerceAtLeast(0)
                            if (added > 0) {
                                onSaveWeeklyPlan(merged)
                                message = "${added} پیشنهاد برای ثبت در تقویم هفتگی ارسال شد. نتیجه را در بخش «برنامه» ببین."
                            } else {
                                message = "پیشنهاد تازه‌ای قابل افزودن نبود؛ ظرفیت یا زمان‌های تقویم را بررسی کن."
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("تأیید و افزودن به تقویم هفتگی")
                    }
                }
                if (message.isNotBlank()) {
                    Text(message, fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
                }
                OutlinedButton(
                    onClick = {
                        message = "پیشنهادها از آخرین آمار ذخیره‌شده روی گوشی ساخته می‌شوند؛ برای تغییر آن‌ها به تقویم هفتگی برو."
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("راهنمای پیشنهادها")
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFFF9E5EB)),
            shape = RoundedCornerShape(15.dp)
        ) {
            Text(
                "محدودیت تحلیل: پیشنهادها فقط بر پایه بانک ۲۸ سؤال تألیفی فعلی و خطاهای ثبت‌شده‌اند؛ نمره رسمی مدرسه یا تسلط بر کل کتاب را نشان نمی‌دهند. برنامه به سامانه مدرسه وصل نیست.",
                Modifier.fillMaxWidth().padding(12.dp),
                fontSize = 10.sp,
                color = Color(0xFF303A38)
            )
        }
    }
}
