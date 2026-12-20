package ir.mygrowthworld.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal object PersianBookOcr {
    private const val MODEL_NAME = "fas.traineddata"
    private const val MAX_RENDER_WIDTH = 1500

    fun extractPage(context: Context, pdfFile: File, pageNumber: Int): String {
        require(pdfFile.isFile) { "فایل PDF پیدا نشد." }
        require(pageNumber >= 1) { "شماره صفحه معتبر نیست." }

        val tessRoot = File(context.filesDir, "tesseract")
        val tessData = File(tessRoot, "tessdata")
        val model = File(tessData, MODEL_NAME)
        installModel(context, model)

        val api = TessBaseAPI()
        try {
            if (!api.init(tessRoot.absolutePath, "fas")) {
                throw IOException("راه‌اندازی موتور OCR فارسی ناموفق بود.")
            }
            return ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    if (pageNumber > renderer.pageCount) {
                        throw IOException("شماره صفحه از تعداد صفحه‌های کتاب بیشتر است.")
                    }
                    renderer.openPage(pageNumber - 1).use { page ->
                        val width = minOf(MAX_RENDER_WIDTH, (page.width * 2).coerceAtLeast(1))
                        val height = ((width.toDouble() * page.height) / page.width).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        try {
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            api.setImage(bitmap)
                            normalizePersian(api.uTF8Text ?: "")
                        } finally {
                            bitmap.recycle()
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
            if (temporary.length() <= 300_000L) {
                throw IOException("مدل OCR فارسی ناقص است.")
            }
            if (destination.exists() && !destination.delete()) {
                throw IOException("به‌روزرسانی مدل OCR ممکن نیست.")
            }
            if (!temporary.renameTo(destination)) {
                throw IOException("ذخیره مدل OCR انجام نشد.")
            }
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
