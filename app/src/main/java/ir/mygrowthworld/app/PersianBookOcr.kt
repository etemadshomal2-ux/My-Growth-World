package ir.mygrowthworld.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal data class OcrPageText(val pageNumber: Int, val text: String)

internal object PersianBookOcr {
    private const val MODEL_NAME = "fas.traineddata"
    private const val MAX_RENDER_WIDTH = 1500
    private const val MAX_BATCH_PAGES = 5

    fun extractPages(context: Context, pdfFile: File, firstPage: Int, lastPage: Int): List<OcrPageText> {
        require(pdfFile.isFile) { "فایل PDF پیدا نشد." }
        require(firstPage >= 1 && lastPage >= firstPage) { "بازه صفحه معتبر نیست." }
        require(lastPage - firstPage + 1 <= MAX_BATCH_PAGES) { "در هر نوبت حداکثر پنج صفحه پردازش می‌شود تا فشار روی گوشی کم بماند." }

        val tessRoot = File(context.filesDir, "tesseract")
        installModel(context, File(tessRoot, "tessdata/$MODEL_NAME"))
        val api = TessBaseAPI()
        try {
            if (!api.init(tessRoot.absolutePath, "fas", TessBaseAPI.OEM_LSTM_ONLY)) {
                throw IOException("راه‌اندازی موتور OCR فارسی ناموفق بود.")
            }
            return ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    if (lastPage > renderer.pageCount) {
                        throw IOException("شماره صفحه پایانی از تعداد صفحه‌های کتاب بیشتر است.")
                    }
                    (firstPage..lastPage).map { number ->
                        renderer.openPage(number - 1).use { page ->
                            val width = minOf(MAX_RENDER_WIDTH, (page.width * 2).coerceAtLeast(1))
                            val height = ((width.toDouble() * page.height) / page.width).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            try {
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                api.setImage(bitmap)
                                OcrPageText(number, normalizePersian(api.getUTF8Text() ?: ""))
                            } finally {
                                bitmap.recycle()
                                api.clear()
                            }
                        }
                    }
                }
            }
        } finally {
            api.recycle()
        }
    }

    private fun installModel(context: Context, destination: File) {
        if (destination.isFile && destination.length() > 300_000L) return
        destination.parentFile?.mkdirs()
        val temporary = File(destination.parentFile, "$MODEL_NAME.part")
        try {
            context.assets.open("tessdata/$MODEL_NAME").use { input ->
                FileOutputStream(temporary).use { output ->
                    input.copyTo(output, 32 * 1024)
                    output.fd.sync()
                }
            }
            if (temporary.length() <= 300_000L) throw IOException("مدل OCR فارسی ناقص است.")
            if (destination.exists() && !destination.delete()) throw IOException("به‌روزرسانی مدل OCR ممکن نیست.")
            if (!temporary.renameTo(destination)) throw IOException("ذخیره مدل OCR انجام نشد.")
        } finally {
            temporary.delete()
        }
    }

    private fun normalizePersian(input: String): String = input
        .replace('\u064A', '\u06CC')
        .replace('\u0643', '\u06A9')
        .replace('\uFEFF', ' ')
        .replace('\u000C', '\n')
        .lines()
        .map { it.trim().replace(Regex("[\\t ]+"), " ") }
        .filter { it.isNotBlank() }
        .joinToString("\n")
}
