package com.moji.xauusd.image

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File

data class ChartTextAssessment(
    val rawText: String,
    val detectedSymbol: String?,
    val detectedTimeframe: String?,
    val priceLabels: List<String>,
    val timeLabels: List<String>,
    val accepted: Boolean,
    val rejectionReasons: List<String>
)

/** On-device OCR. Missing labels are rejected rather than inferred from the requested upload slot. */
object ChartOcrInspector {
    fun inspect(context: Context, file: File, callback: (Result<ChartTextAssessment>) -> Unit) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val image = runCatching { InputImage.fromFilePath(context, Uri.fromFile(file)) }
            .getOrElse {
                recognizer.close()
                callback(Result.failure(it))
                return
            }
        recognizer.process(image)
            .addOnSuccessListener { result ->
                val lines = result.textBlocks.flatMap { it.lines }.map { it.text.trim() }.filter { it.isNotEmpty() }
                callback(Result.success(assess(lines)))
            }
            .addOnFailureListener { callback(Result.failure(it)) }
            .addOnCompleteListener { recognizer.close() }
    }

    internal fun assess(lines: List<String>): ChartTextAssessment {
        val text = lines.joinToString("\n")
        val normalized = text.uppercase().replace(" ", "").replace("-", "")
        val symbol = if (Regex("XAUUSD").containsMatchIn(normalized)) "XAUUSD" else null
        val timeframePatterns = listOf(
            "M5" to Regex("(?i)(?:^|\\W)M\\s*5(?:\\W|$)|(?:^|\\W)5\\s*(?:MIN|M)(?:UTE)?(?:\\W|$)"),
            "M15" to Regex("(?i)(?:^|\\W)M\\s*15(?:\\W|$)|(?:^|\\W)15\\s*(?:MIN|M)(?:UTE)?(?:\\W|$)"),
            "H1" to Regex("(?i)(?:^|\\W)H\\s*1(?:\\W|$)|(?:^|\\W)1\\s*(?:H|HR)(?:\\W|$)"),
            "H4" to Regex("(?i)(?:^|\\W)H\\s*4(?:\\W|$)|(?:^|\\W)4\\s*(?:H|HR)(?:\\W|$)"),
            "D1" to Regex("(?i)(?:^|\\W)D\\s*1(?:\\W|$)|(?:^|\\W)1\\s*(?:D|DAY)(?:\\W|$)")
        )
        val timeframe = timeframePatterns.firstOrNull { (_, pattern) -> lines.any(pattern::containsMatchIn) }?.first
        val priceRegex = Regex("(?<![A-Za-z])\\d{1,5}\\.\\d{1,5}(?![A-Za-z])")
        val timeRegex = Regex("(?<!\\d)(?:[01]?\\d|2[0-3]):[0-5]\\d(?!\\d)")
        val prices = lines.flatMap { priceRegex.findAll(it).map { m -> m.value }.toList() }.distinct()
        val times = lines.flatMap { timeRegex.findAll(it).map { m -> m.value }.toList() }.distinct()
        val reasons = buildList {
            if (symbol == null) add("برچسب دقیق XAUUSD در تصویر خوانده نشد.")
            if (timeframe == null) add("تایم‌فریم از نوشتهٔ تصویر قابل تشخیص نیست.")
            if (prices.size < 2) add("حداقل دو برچسب قیمت خوانا از محور قیمت پیدا نشد.")
            if (times.size < 2) add("حداقل دو برچسب زمان خوانا از محور زمان پیدا نشد.")
        }
        return ChartTextAssessment(text, symbol, timeframe, prices, times, reasons.isEmpty(), reasons)
    }
}
