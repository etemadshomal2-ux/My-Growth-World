package ir.mygrowthworld.app

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal data class BackupSetting(
    val name: String,
    val type: String,
    val values: List<String>
)

internal const val MIN_BACKUP_PASSWORD_LENGTH = 12
internal const val MAX_BACKUP_PASSWORD_LENGTH = 128
private const val BACKUP_FORMAT_VERSION = 1
private const val KDF_ITERATIONS = 600_000
private const val SALT_LENGTH = 16
private const val IV_LENGTH = 12
private const val GCM_TAG_BITS = 128
private const val MAX_SETTINGS = 20_000
private const val MAX_SETTING_VALUE_BYTES = 2 * 1024 * 1024
private const val MAX_BACKUP_FILES = 10_000
private const val MAX_SINGLE_FILE_BYTES = 120L * 1024L * 1024L
private const val MAX_TOTAL_BACKUP_BYTES = 1024L * 1024L * 1024L
private const val MAX_ENCRYPTED_ARCHIVE_BYTES = 1100L * 1024L * 1024L
private const val BUFFER_SIZE = 64 * 1024
private val BACKUP_MAGIC = "MYGWBACKUP".toByteArray(Charsets.US_ASCII)
private const val MANIFEST_CONTENT = "MY-GROWTH-WORLD\n1\n"

internal fun validateBackupPassword(password: CharArray): Boolean =
    password.size in MIN_BACKUP_PASSWORD_LENGTH..MAX_BACKUP_PASSWORD_LENGTH &&
        password.any { it.isLetter() } &&
        password.any { it.isDigit() }

internal fun validateBackupPassword(password: String): Boolean {
    val characters = password.toCharArray()
    return try {
        validateBackupPassword(characters)
    } finally {
        characters.fill(0.toChar())
    }
}

internal fun encodeBackupSettings(settings: List<BackupSetting>): ByteArray {
    if (settings.size > MAX_SETTINGS) throw IOException("تعداد تنظیمات پشتیبان بیش از حد مجاز است.")
    val uniqueNames = HashSet<String>()
    val bytes = ByteArrayOutputStream()
    DataOutputStream(BufferedOutputStream(bytes)).use { output ->
        output.writeInt(settings.size)
        settings.sortedBy { it.name }.forEach { setting ->
            if (setting.name.isBlank() || setting.name.length > 256 || !uniqueNames.add(setting.name)) {
                throw IOException("نام تنظیم ذخیره‌شده معتبر یا یکتا نیست.")
            }
            if (setting.type !in setOf("s", "b", "i", "l", "f", "d", "ss")) {
                throw IOException("نوع داده پشتیبان پشتیبانی نمی‌شود.")
            }
            val expectedValues = if (setting.type == "ss") setting.values.size in 0..1000 else setting.values.size == 1
            if (!expectedValues) throw IOException("ساختار مقدار پشتیبان معتبر نیست.")
            validateBackupSettingValues(setting)
            writeBackupString(output, setting.name)
            output.writeUTF(setting.type)
            output.writeInt(setting.values.size)
            setting.values.forEach { writeBackupString(output, it) }
        }
        output.flush()
    }
    return bytes.toByteArray()
}

internal fun decodeBackupSettings(bytes: ByteArray): List<BackupSetting> {
    if (bytes.size > 64 * 1024 * 1024) throw IOException("فایل تنظیمات پشتیبان بیش از حد بزرگ است.")
    DataInputStream(BufferedInputStream(ByteArrayInputStream(bytes))).use { input ->
        val count = input.readInt()
        if (count !in 0..MAX_SETTINGS) throw IOException("تعداد تنظیمات پشتیبان معتبر نیست.")
        val names = HashSet<String>()
        val result = ArrayList<BackupSetting>(count)
        repeat(count) {
            val name = readBackupString(input)
            val type = input.readUTF()
            if (name.isBlank() || name.length > 256 || !names.add(name)) {
                throw IOException("نام تنظیم تکراری یا نامعتبر است.")
            }
            if (type !in setOf("s", "b", "i", "l", "f", "d", "ss")) {
                throw IOException("نوع داده ناشناخته در پشتیبان.")
            }
            val valueCount = input.readInt()
            if (if (type == "ss") valueCount !in 0..1000 else valueCount != 1) {
                throw IOException("تعداد مقدارهای تنظیم معتبر نیست.")
            }
            val values = List(valueCount) { readBackupString(input) }
            when (type) {
                "b" -> if (values.singleOrNull() != "true" && values.singleOrNull() != "false") throw IOException("مقدار منطقی نامعتبر است.")
                "i" -> if (values.singleOrNull()?.toIntOrNull() == null) throw IOException("عدد صحیح نامعتبر است.")
                "l" -> if (values.singleOrNull()?.toLongOrNull() == null) throw IOException("عدد طولانی نامعتبر است.")
                "f" -> if (values.singleOrNull()?.toFloatOrNull()?.isFinite() != true) throw IOException("عدد اعشاری نامعتبر است.")
                "d" -> if (values.singleOrNull()?.toDoubleOrNull()?.isFinite() != true) throw IOException("عدد اعشاری نامعتبر است.")
            }
            result += BackupSetting(name, type, values)
        }
        if (input.read() != -1) throw IOException("داده اضافی در فایل تنظیمات پشتیبان وجود دارد.")
        return result
    }
}

private fun validateBackupSettingValues(setting: BackupSetting) {
    val value = setting.values.singleOrNull()
    when (setting.type) {
        "b" -> if (value != "true" && value != "false") throw IOException("مقدار منطقی پشتیبان معتبر نیست.")
        "i" -> if (value?.toIntOrNull() == null) throw IOException("عدد صحیح پشتیبان معتبر نیست.")
        "l" -> if (value?.toLongOrNull() == null) throw IOException("عدد پشتیبان معتبر نیست.")
        "f" -> if (value?.toFloatOrNull()?.isFinite() != true) throw IOException("عدد اعشاری پشتیبان معتبر نیست.")
        "d" -> if (value?.toDoubleOrNull()?.isFinite() != true) throw IOException("عدد اعشاری پشتیبان معتبر نیست.")
        "s", "ss" -> Unit
    }
}

private fun writeBackupString(output: DataOutputStream, value: String) {
    val bytes = value.toByteArray(Charsets.UTF_8)
    if (bytes.size > MAX_SETTING_VALUE_BYTES) throw IOException("یکی از مقادیر پشتیبان بیش از حد بزرگ است.")
    output.writeInt(bytes.size)
    output.write(bytes)
}

private fun readBackupString(input: DataInputStream): String {
    val length = input.readInt()
    if (length !in 0..MAX_SETTING_VALUE_BYTES) throw IOException("طول متن پشتیبان معتبر نیست.")
    val bytes = ByteArray(length)
    input.readFully(bytes)
    return String(bytes, Charsets.UTF_8)
}

internal fun preferencesToBackupSettings(preferences: Preferences): List<BackupSetting> =
    preferences.asMap().map { (key, value) ->
        when (value) {
            is String -> BackupSetting(key.name, "s", listOf(value))
            is Boolean -> BackupSetting(key.name, "b", listOf(value.toString()))
            is Int -> BackupSetting(key.name, "i", listOf(value.toString()))
            is Long -> BackupSetting(key.name, "l", listOf(value.toString()))
            is Float -> BackupSetting(key.name, "f", listOf(value.toString()))
            is Double -> BackupSetting(key.name, "d", listOf(value.toString()))
            is Set<*> -> {
                val strings = value.map {
                    it as? String ?: throw IOException("مجموعه تنظیمات شامل مقدار غیرمتنی است.")
                }.sorted()
                BackupSetting(key.name, "ss", strings)
            }
            else -> throw IOException("نوع یکی از تنظیمات برای پشتیبان‌گیری پشتیبانی نمی‌شود: ${key.name}")
        }
    }

internal fun restoreBackupSettings(settings: List<BackupSetting>, target: androidx.datastore.preferences.core.MutablePreferences) {
    settings.forEach { setting ->
        when (setting.type) {
            "s" -> target[androidx.datastore.preferences.core.stringPreferencesKey(setting.name)] = setting.values.single()
            "b" -> target[androidx.datastore.preferences.core.booleanPreferencesKey(setting.name)] = setting.values.single().toBooleanStrict()
            "i" -> target[androidx.datastore.preferences.core.intPreferencesKey(setting.name)] = setting.values.single().toInt()
            "l" -> target[androidx.datastore.preferences.core.longPreferencesKey(setting.name)] = setting.values.single().toLong()
            "f" -> target[androidx.datastore.preferences.core.floatPreferencesKey(setting.name)] = setting.values.single().toFloat()
            "d" -> target[androidx.datastore.preferences.core.doublePreferencesKey(setting.name)] = setting.values.single().toDouble()
            "ss" -> target[androidx.datastore.preferences.core.stringSetPreferencesKey(setting.name)] = setting.values.toSet()
            else -> throw IOException("نوع داده پشتیبان پشتیبانی نمی‌شود.")
        }
    }
}

internal fun writeEncryptedBackup(
    context: Context,
    output: OutputStream,
    preferences: Preferences,
    password: CharArray
) {
    if (!validateBackupPassword(password)) throw IOException("گذرواژه باید حداقل ۱۰ نویسه و شامل حرف و عدد باشد.")
    val settingsBytes = encodeBackupSettings(preferencesToBackupSettings(preferences))
    val booksDirectory = File(context.filesDir, "books")
    val files = collectBackupFiles(booksDirectory)
    val totalBytes = files.sumOf { it.length() } + settingsBytes.size
    if (totalBytes > MAX_TOTAL_BACKUP_BYTES) throw IOException("حجم پشتیبان از سقف یک گیگابایت بیشتر است.")
    preferencesToBackupSettings(preferences)
        .filter { it.type == "s" && it.name.startsWith("book_") }
        .forEach { setting ->
            val filename = setting.name.removePrefix("book_")
            if (!isSafeBackupPath(filename) || !filename.endsWith(".pdf", ignoreCase = true)) {
                throw IOException("نام یکی از کتاب‌های ثبت‌شده معتبر نیست.")
            }
            val file = File(booksDirectory, filename)
            if (!file.isFile || !hasPdfHeader(file)) {
                throw IOException("یکی از کتاب‌های ثبت‌شده در حافظه یافت نشد یا PDF معتبر نیست.")
            }
        }

    val random = SecureRandom()
    val salt = ByteArray(SALT_LENGTH).also(random::nextBytes)
    val iv = ByteArray(IV_LENGTH).also(random::nextBytes)
    val header = ByteArrayOutputStream().apply {
        write(BACKUP_MAGIC)
        write(BACKUP_FORMAT_VERSION)
        write(intToBytes(KDF_ITERATIONS))
        write(salt)
        write(iv)
    }.toByteArray()

    output.write(header)
    output.flush()
    val cipher = createBackupCipher(Cipher.ENCRYPT_MODE, password, salt, iv, header)
    val encrypted = CipherOutputStream(BufferedOutputStream(output), cipher)
    ZipOutputStream(encrypted).use { zip ->
        zip.putNextEntry(ZipEntry("manifest.txt"))
        zip.write(MANIFEST_CONTENT.toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        zip.putNextEntry(ZipEntry("preferences.bin"))
        zip.write(settingsBytes)
        zip.closeEntry()

        var streamedTotal = settingsBytes.size.toLong()
        files.forEach { file ->
            val relative = booksDirectory.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/')
            if (!isSafeBackupPath(relative)) throw IOException("نام فایل کتاب معتبر نیست.")
            zip.putNextEntry(ZipEntry("books/$relative"))
            val copied = FileInputStream(file).use { input -> copyLimited(input, zip, MAX_SINGLE_FILE_BYTES) }
            streamedTotal += copied
            if (streamedTotal > MAX_TOTAL_BACKUP_BYTES) throw IOException("حجم پشتیبان از سقف یک گیگابایت بیشتر است.")
            zip.closeEntry()
        }
        zip.finish()
    }
}

internal suspend fun restoreEncryptedBackup(
    context: Context,
    input: InputStream,
    password: CharArray,
    applyPreferences: suspend (List<BackupSetting>) -> Unit
) {
    if (!validateBackupPassword(password)) throw IOException("گذرواژه باید حداقل ۱۰ نویسه و شامل حرف و عدد باشد.")
    val encryptedZip = File(context.cacheDir, "growth_world_restore_encrypted.tmp")
    val stagedBooks = File(context.filesDir, "books_restore_staging")
    val currentBooks = File(context.filesDir, "books")
    val previousBooks = File(context.filesDir, "books_restore_previous")
    encryptedZip.delete()
    stagedBooks.deleteRecursively()
    if (previousBooks.exists()) {
        throw IOException("پوشه بازیابی قبلی برای محافظت از داده‌ها حفظ شده است؛ بازیابی تازه متوقف شد.")
    }
    var restoreCommitted = false

    try {
        decryptToFile(input, encryptedZip, password)
        val restoredSettings = mutableListOf<BackupSetting>()
        val seenEntries = HashSet<String>()
        var totalUnpacked = 0L
        var fileCount = 0
        stagedBooks.mkdirs()
        ZipFile(encryptedZip).use { zip ->
            val entries = zip.entries()
            var hasManifest = false
            var hasPreferences = false
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (!seenEntries.add(name) || !isSafeZipEntryName(name)) {
                    throw IOException("ساختار فایل پشتیبان معتبر نیست.")
                }
                if (entry.isDirectory) continue
                when (name) {
                    "manifest.txt" -> {
                        val content = zip.getInputStream(entry).use { it.readBoundedBytes(1024) }
                        if (!content.contentEquals(MANIFEST_CONTENT.toByteArray(Charsets.UTF_8))) {
                            throw IOException("نسخه یا شناسه فایل پشتیبان شناخته‌شده نیست.")
                        }
                        hasManifest = true
                    }
                    "preferences.bin" -> {
                        val content = zip.getInputStream(entry).use { it.readBoundedBytes(64 * 1024 * 1024) }
                        restoredSettings += decodeBackupSettings(content)
                        hasPreferences = true
                    }
                    else -> {
                        if (!name.startsWith("books/")) throw IOException("فایل ناشناخته در پشتیبان وجود دارد.")
                        fileCount++
                        if (fileCount > MAX_BACKUP_FILES) throw IOException("تعداد فایل‌های پشتیبان بیش از حد مجاز است.")
                        val relative = name.removePrefix("books/")
                        if (!isSafeBackupPath(relative)) throw IOException("مسیر یکی از فایل‌های پشتیبان نامعتبر است.")
                        val destination = File(stagedBooks, relative)
                        val canonicalRoot = stagedBooks.canonicalFile
                        if (!destination.canonicalFile.path.startsWith(canonicalRoot.path + File.separator)) {
                            throw IOException("مسیر استخراج فایل از پوشه مجاز خارج می‌شود.")
                        }
                        destination.parentFile?.mkdirs()
                        var copied = 0L
                        zip.getInputStream(entry).use { source ->
                            FileOutputStream(destination).use { target ->
                                val buffer = ByteArray(BUFFER_SIZE)
                                while (true) {
                                    val read = source.read(buffer)
                                    if (read < 0) break
                                    copied += read
                                    totalUnpacked += read
                                    if (copied > MAX_SINGLE_FILE_BYTES || totalUnpacked > MAX_TOTAL_BACKUP_BYTES) {
                                        throw IOException("حجم داده استخراج‌شده از حد مجاز بیشتر است.")
                                    }
                                    target.write(buffer, 0, read)
                                }
                            }
                        }
                        if (relative.endsWith(".pdf", ignoreCase = true) && !hasPdfHeader(destination)) {
                            throw IOException("یکی از کتاب‌های داخل پشتیبان فایل PDF معتبر نیست.")
                        }
                    }
                }
            }
            if (!hasManifest || !hasPreferences) throw IOException("فایل پشتیبان ناقص است.")
        }
        restoredSettings
            .filter { it.type == "s" && it.name.startsWith("book_") }
            .forEach { setting ->
                val filename = setting.name.removePrefix("book_")
                if (!isSafeBackupPath(filename) || !filename.endsWith(".pdf", ignoreCase = true)) {
                    throw IOException("نام یکی از کتاب‌های ثبت‌شده در پشتیبان معتبر نیست.")
                }
                val pdf = File(stagedBooks, filename)
                if (!pdf.isFile || !hasPdfHeader(pdf)) {
                    throw IOException("یکی از کتاب‌های ثبت‌شده در پشتیبان وجود ندارد یا معتبر نیست.")
                }
            }

        if (currentBooks.exists() && !currentBooks.renameTo(previousBooks)) {
            throw IOException("امکان نگهداری امن کتابخانه فعلی پیش از بازیابی وجود ندارد.")
        }
        if (!stagedBooks.renameTo(currentBooks)) {
            if (previousBooks.exists()) previousBooks.renameTo(currentBooks)
            throw IOException("انتقال کتابخانه پشتیبان انجام نشد.")
        }
        try {
            applyPreferences(restoredSettings)
        } catch (error: Throwable) {
            currentBooks.deleteRecursively()
            if (previousBooks.exists()) previousBooks.renameTo(currentBooks)
            throw error
        }
        restoreCommitted = true
        previousBooks.deleteRecursively()
    } finally {
        encryptedZip.delete()
        stagedBooks.deleteRecursively()
        if (restoreCommitted) previousBooks.deleteRecursively()
    }
}

private fun collectBackupFiles(root: File): List<File> {
    if (!root.exists()) return emptyList()
    if (!root.isDirectory) throw IOException("مسیر کتابخانه کتاب‌ها معتبر نیست.")
    val canonicalRoot = root.canonicalFile
    val result = mutableListOf<File>()
    val visitedDirectories = HashSet<String>()
    fun visit(directory: File) {
        val canonical = directory.canonicalFile
        if (!canonical.path.startsWith(canonicalRoot.path)) throw IOException("مسیر فایل خارج از کتابخانه قرار دارد.")
        if (!visitedDirectories.add(canonical.path)) return
        val children = directory.listFiles() ?: throw IOException("خواندن فهرست کتابخانه انجام نشد.")
        children.forEach { child ->
            if (java.nio.file.Files.isSymbolicLink(child.toPath())) return@forEach
            val childCanonical = child.canonicalFile
            if (!childCanonical.path.startsWith(canonicalRoot.path + File.separator)) {
                throw IOException("مسیر فایل خارج از کتابخانه قرار دارد.")
            }
            if (child.isDirectory) visit(child)
            else if (child.isFile) {
                if (child.length() > MAX_SINGLE_FILE_BYTES) throw IOException("یکی از فایل‌های کتابخانه بیش از حد مجاز است.")
                result += child
                if (result.size > MAX_BACKUP_FILES) throw IOException("تعداد فایل‌های کتابخانه بیش از حد مجاز است.")
            }
        }
    }
    visit(root)
    return result.sortedBy { it.relativeTo(root).invariantSeparatorsPath }
}

internal fun isSafeZipEntryName(value: String): Boolean {
    if (value.isBlank() || value.startsWith('/') || value.contains('\\') || value.contains(':')) return false
    if (value == "manifest.txt" || value == "preferences.bin") return true
    if (!value.startsWith("books/")) return false
    return isSafeBackupPath(value.removePrefix("books/"))
}

internal fun isSafeBackupPath(value: String): Boolean {
    if (value.isBlank() || value.startsWith('/') || value.contains('\\') || value.contains(':')) return false
    val parts = value.split('/')
    return parts.all { it.isNotBlank() && it != "." && it != ".." }
}

private fun hasPdfHeader(file: File): Boolean =
    FileInputStream(file).use { input ->
        val expected = "%PDF-".toByteArray(Charsets.US_ASCII)
        val actual = ByteArray(expected.size)
        var offset = 0
        while (offset < actual.size) {
            val read = input.read(actual, offset, actual.size - offset)
            if (read <= 0) return@use false
            offset += read
        }
        actual.contentEquals(expected)
    }

private fun decryptToFile(input: InputStream, destination: File, password: CharArray) {
    val headerLength = BACKUP_MAGIC.size + 1 + 4 + SALT_LENGTH + IV_LENGTH
    val header = ByteArray(headerLength)
    val data = DataInputStream(BufferedInputStream(input))
    data.readFully(header)
    val headerInput = DataInputStream(ByteArrayInputStream(header))
    val magic = ByteArray(BACKUP_MAGIC.size).also(headerInput::readFully)
    if (!magic.contentEquals(BACKUP_MAGIC)) throw IOException("این فایل، پشتیبان دنیای رشد من نیست.")
    val version = headerInput.readUnsignedByte()
    if (version != BACKUP_FORMAT_VERSION) throw IOException("نسخه فایل پشتیبان پشتیبانی نمی‌شود.")
    val iterations = headerInput.readInt()
    if (iterations != KDF_ITERATIONS) throw IOException("پارامتر امنیتی فایل پشتیبان معتبر نیست.")
    val salt = ByteArray(SALT_LENGTH).also(headerInput::readFully)
    val iv = ByteArray(IV_LENGTH).also(headerInput::readFully)
    val cipher = createBackupCipher(Cipher.DECRYPT_MODE, password, salt, iv, header)
    val encrypted = CipherInputStream(data, cipher)
    var total = 0L
    FileOutputStream(destination).use { output ->
        val buffer = ByteArray(BUFFER_SIZE)
        encrypted.use { source ->
            while (true) {
                val read = source.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_ENCRYPTED_ARCHIVE_BYTES) throw IOException("حجم فایل پشتیبان از حد مجاز بیشتر است.")
                output.write(buffer, 0, read)
            }
        }
    }
}

internal fun createBackupCipher(
    mode: Int,
    password: CharArray,
    salt: ByteArray,
    iv: ByteArray,
    authenticatedHeader: ByteArray
): Cipher {
    if (salt.size != SALT_LENGTH || iv.size != IV_LENGTH) throw IOException("پارامترهای رمزنگاری پشتیبان معتبر نیستند.")
    if (!validateBackupPassword(password)) throw IOException("گذرواژه پشتیبان معتبر نیست.")
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(mode, deriveBackupKey(password, salt), GCMParameterSpec(GCM_TAG_BITS, iv))
    cipher.updateAAD(authenticatedHeader)
    return cipher
}

private fun deriveBackupKey(password: CharArray, salt: ByteArray): SecretKeySpec {
    val spec = PBEKeySpec(password, salt, KDF_ITERATIONS, 256)
    val keyBytes = try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } finally {
        spec.clearPassword()
    }
    val key = SecretKeySpec(keyBytes.copyOf(), "AES")
    keyBytes.fill(0)
    return key
}

private fun intToBytes(value: Int): ByteArray =
    byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte()
    )

private fun copyLimited(input: InputStream, output: OutputStream, maximumBytes: Long): Long {
    var copied = 0L
    val buffer = ByteArray(BUFFER_SIZE)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        copied += read
        if (copied > maximumBytes) throw IOException("یکی از فایل‌های پشتیبان بیش از حد مجاز است.")
        output.write(buffer, 0, read)
    }
    return copied
}

private fun InputStream.readBoundedBytes(maximumBytes: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val read = this.read(buffer)
        if (read < 0) break
        total += read
        if (total > maximumBytes) throw IOException("یکی از بخش‌های پشتیبان بیش از حد مجاز است.")
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}
