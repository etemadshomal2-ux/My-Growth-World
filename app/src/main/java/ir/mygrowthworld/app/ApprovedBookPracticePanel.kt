package ir.mygrowthworld.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ApprovedBookPracticePanel(
    questions: List<ApprovedBookQuestion>,
    speech: PersianSpeechController,
    bookTitle: String,
    onSessionCompleted: (BookPracticeSessionResult) -> Unit
) {
    val safeQuestions = remember(questions) { questions.take(MAX_APPROVED_BOOK_QUESTIONS) }
    if (safeQuestions.isEmpty()) return

    var questionIndex by remember(bookTitle, safeQuestions) { mutableIntStateOf(0) }
    var answer by remember(bookTitle, safeQuestions) { mutableStateOf("") }
    var checked by remember(bookTitle, safeQuestions) { mutableStateOf(false) }
    var finished by remember(bookTitle, safeQuestions) { mutableStateOf(false) }
    val submittedAnswers = remember(bookTitle, safeQuestions) {
        mutableStateListOf<String>().apply { repeat(safeQuestions.size) { add("") } }
    }
    val result = remember(finished, submittedAnswers.toList(), safeQuestions) {
        if (finished) evaluateBookPracticeSession(safeQuestions, submittedAnswers.toList()) else null
    }
    val question = safeQuestions[questionIndex]

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF1F2EF))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("تمرین کتاب با آوا 🌱", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF303A38))
            Text(bookTitle, fontSize = 12.sp, color = Color(0xFF688B78))
            if (!finished) {
                Text("سؤال ${questionIndex + 1} از ${safeQuestions.size}", fontSize = 11.sp, color = Color(0xFF303A38))
                LinearProgressIndicator(
                    progress = { (questionIndex + 1).toFloat() / safeQuestions.size },
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFF688B78),
                    trackColor = Color(0xFFB8C9BD)
                )
                Text(question.prompt, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF303A38))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { speech.speak(question.prompt) },
                        enabled = speech.available && speech.enabled,
                        modifier = Modifier.weight(1f)
                    ) { Text("شنیدن سؤال") }
                    OutlinedButton(onClick = { speech.stop() }) { Text("توقف صدا") }
                }
                OutlinedTextField(
                    value = answer,
                    onValueChange = { if (!checked) answer = it.take(100) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !checked,
                    singleLine = true,
                    label = { Text("پاسخت را بنویس") },
                    supportingText = { Text("پاسخ را با واژه یا عبارت کوتاه بنویس.") }
                )
                if (checked) {
                    val correct = isBookPracticeAnswerCorrect(question.answer, answer)
                    Text(
                        if (correct) "آفرین! پاسخ درست بود 🌟" else "اشکالی ندارد؛ پاسخ درست را با دقت بخوان و یاد بگیر.",
                        color = if (correct) Color(0xFF39734D) else Color(0xFF9A5A36),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text("پاسخ درست: ${question.answer}", fontSize = 13.sp, color = Color(0xFF303A38))
                    Text("از متن کتاب: ${question.sourceSentence}", fontSize = 11.sp, color = Color(0xFF303A38))
                    Text("منبع: صفحه ${question.sourcePage} کتاب", fontSize = 11.sp, color = Color(0xFF688B78))
                    OutlinedButton(
                        onClick = { speech.speak("پاسخ درست: ${question.answer}. متن کتاب: ${question.sourceSentence}") },
                        enabled = speech.available && speech.enabled,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("شنیدن پاسخ و متن کتاب") }
                    Button(
                        onClick = {
                            if (questionIndex == safeQuestions.lastIndex) {
                                val completedAnswers = submittedAnswers.toList()
                                val session = evaluateBookPracticeSession(safeQuestions, completedAnswers)
                                onSessionCompleted(session)
                                finished = true
                            } else {
                                questionIndex += 1
                                answer = ""
                                checked = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (questionIndex == safeQuestions.lastIndex) "دیدن نتیجه تمرین" else "سؤال بعدی") }
                } else {
                    Button(
                        onClick = {
                            submittedAnswers[questionIndex] = answer.trim()
                            checked = true
                        },
                        enabled = answer.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("بررسی پاسخ") }
                }
            } else {
                val session = result ?: evaluateBookPracticeSession(safeQuestions, submittedAnswers.toList())
                Text("آفرین، تمرین تمام شد! 🌟", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF303A38))
                Text("${session.correctAnswers} پاسخ درست از ${session.totalQuestions}", fontSize = 15.sp, color = Color(0xFF688B78))
                Text("درصد پاسخ درست: ${session.accuracyPercent}٪", fontSize = 13.sp, color = Color(0xFF303A38))
                Text("این نتیجه در این مرحله فقط روی صفحه نمایش داده می‌شود و هنوز در گزارش والدین ذخیره نمی‌شود.", fontSize = 10.sp, color = Color.Gray)
                OutlinedButton(
                    onClick = {
                        questionIndex = 0
                        answer = ""
                        checked = false
                        finished = false
                        for (index in submittedAnswers.indices) submittedAnswers[index] = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("تمرین دوباره") }
            }
        }
    }
}
