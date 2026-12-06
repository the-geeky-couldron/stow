package dev.stow.backup.util

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Formatters {
    private val numberFormat = NumberFormat.getIntegerInstance(Locale.getDefault())

    fun bytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe < 1024L) return "$safe B"
        val kb = safe / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        if (gb < 1024.0) return String.format(Locale.US, "%.2f GB", gb)
        val tb = gb / 1024.0
        return String.format(Locale.US, "%.2f TB", tb)
    }

    fun speed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "—"
        return "${bytes(bytesPerSec)}/s"
    }

    fun count(value: Int): String = numberFormat.format(value)

    fun duration(seconds: Long?): String {
        if (seconds == null || seconds < 0L) return "Calculating…"
        if (seconds < 60L) return "${seconds}s"
        val mins = seconds / 60L
        val remSec = seconds % 60L
        if (mins < 60L) return "${mins}m ${remSec}s"
        val hrs = mins / 60L
        val remMin = mins % 60L
        return "${hrs}h ${remMin}m"
    }

    fun shortDigest(sha256: String): String {
        val clean = sha256.trim().uppercase(Locale.US)
        if (clean.length <= 12) return if (clean.isEmpty()) "—" else "#$clean"
        return "#${clean.take(6)}···${clean.takeLast(4)}"
    }

    fun timestamp(epochMs: Long?): String {
        if (epochMs == null || epochMs <= 0L) return "Never"
        val diffMs = System.currentTimeMillis() - epochMs
        val absDiff = abs(diffMs)
        val fmtDayTime = SimpleDateFormat("EEE HH:mm", Locale.getDefault())
        val fmtFull = SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.getDefault())
        return when {
            absDiff < 60_000L -> "Just now"
            absDiff < 3_600_000L -> "${absDiff / 60_000L} min ago"
            absDiff < 86_400_000L -> "Today ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMs))}"
            absDiff < 6 * 86_400_000L -> fmtDayTime.format(Date(epochMs))
            else -> fmtFull.format(Date(epochMs))
        }
    }

    fun exactTimestamp(epochMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(epochMs))
    }

    fun snapshotId(nowMs: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(nowMs))
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512, fgColor: Int = Color.parseColor("#165B52"), bgColor: Int = Color.parseColor("#FFFDF9")): Bitmap? {
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix[x, y]) fgColor else bgColor
                }
            }
            bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            bitmap
        }.getOrNull()
    }
}
