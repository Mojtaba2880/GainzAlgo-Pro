package com.moji.xauusd.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Looper
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

internal data class OcrElementBox(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

internal data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val elements: List<OcrElementBox> = emptyList()
)

enum class PriceAxisSide { LEFT, RIGHT }
enum class TimeAxisLabelKind { CLOCK, DATE, DATE_TIME }
enum class AxisAnchorPositionMethod { OCR_LINE_CENTER, TEXT_OFFSET_ESTIMATE }

data class PriceAxisAnchor(
    val value: Double,
    val label: String,
    val xCenterPx: Int,
    val yCenterPx: Int,
    val side: PriceAxisSide,
    val sourceText: String,
    val positionMethod: AxisAnchorPositionMethod,
    val labelLeftPx: Int? = null,
    val labelTopPx: Int? = null,
    val labelRightPx: Int? = null,
    val labelBottomPx: Int? = null
)

data class TimeAxisAnchor(
    val label: String,
    val xCenterPx: Int,
    val yCenterPx: Int,
    val kind: TimeAxisLabelKind,
    val sourceText: String,
    val positionMethod: AxisAnchorPositionMethod,
    val labelLeftPx: Int? = null,
    val labelTopPx: Int? = null,
    val labelRightPx: Int? = null,
    val labelBottomPx: Int? = null
)

data class ChartTextAssessment(
    val rawText: String,
    val detectedSymbol: String?,
    val detectedTimeframe: String?,
    val priceLabels: List<String>,
    val timeLabels: List<String>,
    val accepted: Boolean,
    val rejectionReasons: List<String>,
    val ignoredUiStatusLines: List<String> = emptyList(),
    val dateLabels: List<String> = emptyList(),
    // Coordinates are expressed in the decoded OCR bitmap's pixel space.
    // These are axis-label anchors, not calibrated OHLC values or candle coordinates.
    val imageWidthPx: Int = 0,
    val imageHeightPx: Int = 0,
    val priceAxisAnchors: List<PriceAxisAnchor> = emptyList(),
    val timeAxisAnchors: List<TimeAxisAnchor> = emptyList(),
    // Content provenance binds OCR anchors to the exact screenshot bytes they were read from.
    val sourceImageSha256: String? = null
)

/**
 * Conservative on-device OCR. Only text positioned at chart edges can qualify as axis labels.
 * This is metadata screening, not candle/OHLC extraction or image-to-price calibration.
 */
object ChartOcrInspector {
    private const val MAX_OCR_DIMENSION = 2048

    private fun sha256(file: File): String {
        require(file.isFile && file.length() > 0L) { "Screenshot file is missing or empty." }
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Ensure the file still contains the bytes represented by the OCR provenance hash. */
    internal fun matchesSourceSha256(file: File, expectedSha256: String): Boolean {
        if (!expectedSha256.matches(Regex("[a-fA-F0-9]{64}"))) return false
        return runCatching { sha256(file).equals(expectedSha256, ignoreCase = true) }
            .getOrDefault(false)
    }

    fun inspect(context: Context, file: File, callback: (Result<ChartTextAssessment>) -> Unit) {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Screenshot OCR decoding must run off the Android main thread."
        }
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        var sourceWidth = 0
        var sourceHeight = 0
        var sourceImageSha256: String? = null
        val bitmap = runCatching {
            sourceImageSha256 = sha256(file)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "فایل تصویر قابل رمزگشایی نیست." }
            sourceWidth = bounds.outWidth
            sourceHeight = bounds.outHeight
            var sample = 1
            while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > MAX_OCR_DIMENSION) {
                sample *= 2
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }) ?: error("خواندن bitmap تصویر ناموفق بود.")
            if (sourceImageSha256 == null || !matchesSourceSha256(file, sourceImageSha256!!)) {
                decoded.recycle()
                error("Screenshot changed while its OCR bitmap was being decoded.")
            }
            decoded
        }.getOrElse {
            recognizer.close()
            callback(Result.failure(it))
            return
        }
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { result ->
                val chartLines = result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                    val box = line.boundingBox ?: return@mapNotNull null
                    OcrLine(
                        line.text.trim(), box.left, box.top, box.right, box.bottom,
                        line.elements.mapNotNull { element ->
                            element.boundingBox?.let { elementBox ->
                                OcrElementBox(
                                    element.text.trim(), elementBox.left, elementBox.top,
                                    elementBox.right, elementBox.bottom
                                )
                            }
                        }
                    )
                }.filter { it.text.isNotEmpty() }
                // A tight top-left crop improves timeframe recognition (notably M15 versus M5)
                // when the full chart contains dense candles and a small title.
                val cropWidth = (bitmap.width * 0.38f).toInt().coerceAtLeast(320).coerceAtMost(bitmap.width)
                val cropHeight = (bitmap.height * 0.17f).toInt().coerceAtLeast(100).coerceAtMost(bitmap.height)
                val headerBitmap = Bitmap.createBitmap(bitmap, 0, 0, cropWidth, cropHeight)
                recognizer.process(InputImage.fromBitmap(headerBitmap, 0))
                    .addOnSuccessListener { headerResult ->
                        val headerLines = headerResult.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                            val box = line.boundingBox ?: return@mapNotNull null
                            OcrLine(line.text.trim(), box.left, box.top, box.right, box.bottom)
                        }.filter { it.text.isNotEmpty() }
                        val assessment = assess(chartLines, bitmap.width, bitmap.height, headerLines)
                            .copy(sourceImageSha256 = sourceImageSha256)
                        callback(Result.success(assessment.toSourceCoordinates(sourceWidth, sourceHeight)))
                    }
                    .addOnFailureListener {
                        // Full-frame OCR remains a conservative fallback if crop OCR fails.
                        val assessment = assess(chartLines, bitmap.width, bitmap.height)
                            .copy(sourceImageSha256 = sourceImageSha256)
                        callback(Result.success(assessment.toSourceCoordinates(sourceWidth, sourceHeight)))
                    }
                    .addOnCompleteListener {
                        headerBitmap.recycle()
                        bitmap.recycle()
                        recognizer.close()
                    }
            }
            .addOnFailureListener {
                bitmap.recycle()
                recognizer.close()
                callback(Result.failure(it))
            }
    }

    /**
     * OCR may run on a downsampled bitmap for memory safety. Convert every anchor and
     * reported dimension back to the original decoded screenshot coordinate space before
     * those coordinates are combined with full-resolution pixel geometry.
     */
    internal fun ChartTextAssessment.toSourceCoordinates(
        sourceWidthPx: Int,
        sourceHeightPx: Int
    ): ChartTextAssessment {
        require(sourceWidthPx > 0 && sourceHeightPx > 0)
        require(imageWidthPx > 0 && imageHeightPx > 0)
        val scaleX = sourceWidthPx.toDouble() / imageWidthPx
        val scaleY = sourceHeightPx.toDouble() / imageHeightPx
        fun x(value: Int) = (value * scaleX).toInt().coerceIn(0, sourceWidthPx - 1)
        fun y(value: Int) = (value * scaleY).toInt().coerceIn(0, sourceHeightPx - 1)
        return copy(
            imageWidthPx = sourceWidthPx,
            imageHeightPx = sourceHeightPx,
            priceAxisAnchors = priceAxisAnchors.map {
                it.copy(
                    xCenterPx = x(it.xCenterPx), yCenterPx = y(it.yCenterPx),
                    labelLeftPx = it.labelLeftPx?.let(::x),
                    labelTopPx = it.labelTopPx?.let(::y),
                    labelRightPx = it.labelRightPx?.let(::x),
                    labelBottomPx = it.labelBottomPx?.let(::y)
                )
            },
            timeAxisAnchors = timeAxisAnchors.map {
                it.copy(
                    xCenterPx = x(it.xCenterPx), yCenterPx = y(it.yCenterPx),
                    labelLeftPx = it.labelLeftPx?.let(::x),
                    labelTopPx = it.labelTopPx?.let(::y),
                    labelRightPx = it.labelRightPx?.let(::x),
                    labelBottomPx = it.labelBottomPx?.let(::y)
                )
            }
        )
    }

    private fun normalizeOcrText(value: String): String = buildString(value.length) {
        value.forEach { character ->
            append(
                when (character) {
                    in '۰'..'۹' -> ('0'.code + character.code - '۰'.code).toChar()
                    in '٠'..'٩' -> ('0'.code + character.code - '٠'.code).toChar()
                    '٫' -> '.'
                    '٬', '،' -> ','
                    '−', '–', '—' -> '-'
                    '\u00a0' -> ' '
                    else -> character
                }
            )
        }
    }

    private fun normalizeOcrLine(line: OcrLine): OcrLine = line.copy(
        text = normalizeOcrText(line.text),
        elements = line.elements.map { element ->
            element.copy(text = normalizeOcrText(element.text))
        }
    )

    private fun isMarketStatusOverlay(text: String): Boolean {
        val normalized = text.lowercase()
            .replace(Regex("[\\s\\u200c\\p{Punct}«»]+"), "")
            .replace('ي', 'ی')
            .replace('ك', 'ک')
        return normalized.contains("بازاربسته‌است".replace("‌", "")) ||
            normalized.contains("بازاربسته") ||
            normalized.contains("marketclosed") ||
            normalized.contains("marketisclosed")
    }

    internal fun assess(lines: List<OcrLine>, imageWidth: Int, imageHeight: Int, headerCandidates: List<OcrLine> = lines): ChartTextAssessment {
        require(imageWidth > 0 && imageHeight > 0)
        // Normalize localized digits one code point at a time to preserve OCR token offsets.
        val normalizedLines = lines.map(::normalizeOcrLine)
        val normalizedHeaderCandidates = headerCandidates.map(::normalizeOcrLine)
        // Remove platform UI overlays before retaining or interpreting any OCR text.
        // They are not chart evidence and are intentionally absent from the assessment.
        val chartLines = normalizedLines.filterNot { isMarketStatusOverlay(it.text) }
        val rawText = chartLines.joinToString("\n") { it.text }
        val headerLines = (normalizedHeaderCandidates + chartLines.filter { it.top <= imageHeight * 0.18 })
            .filterNot { isMarketStatusOverlay(it.text) }
            .distinctBy { Triple(it.text, it.left, it.top) }
        val normalizedHeader = headerLines.joinToString(" ") { it.text }.uppercase().replace(" ", "").replace("-", "").replace("/", "")
        val symbol = if (Regex("XAUUSD").containsMatchIn(normalizedHeader)) "XAUUSD" else null
        val timeframePatterns = listOf(
            "M5" to Regex("(?i)M\\s*[5S](?!\\d)|(?<!\\d)5\\s*(?:MIN|M)(?:UTE)?(?![A-Z0-9])"),
            "M15" to Regex("(?i)M\\s*15(?!\\d)|(?<!\\d)15\\s*(?:MIN|M)(?:UTE)?(?![A-Z0-9])"),
            "H1" to Regex("(?i)H\\s*1(?!\\d)|(?<!\\d)1\\s*(?:H|HR)(?![A-Z0-9])"),
            "H4" to Regex("(?i)H\\s*4(?!\\d)|(?<!\\d)4\\s*(?:H|HR)(?![A-Z0-9])"),
            "D1" to Regex("(?i)D\\s*1(?!\\d)|(?<!\\d)1\\s*(?:D|DAY)(?![A-Z0-9])")
        )
        val timeframe = timeframePatterns.firstOrNull { (_, pattern) -> headerLines.any { pattern.containsMatchIn(it.text) } }?.first

        val priceRegex = Regex("(?<![A-Za-z0-9])(?:\\d{1,3}(?:,\\d{3})+|\\d{1,5})\\.\\d{1,5}(?![A-Za-z0-9])")
        val timeRegex = Regex("(?<!\\d)(?:[01]?\\d|2[0-3]):[0-5]\\d(?!\\d)")
        val dateRegex = Regex("(?i)(?<!\\d)(?:\\d{1,2}\\s+[A-Za-z]{3}(?:\\s+\\d{4})?|[A-Za-z]{3}\\s+\\d{1,2}(?:\\s+\\d{4})?|\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2})(?!\\d)")
        val priceLines = chartLines.filter { line ->
            val nearSideAxis = line.left <= imageWidth * 0.10 || line.right >= imageWidth * 0.90
            val insidePriceScale = line.top >= imageHeight * 0.08 && line.bottom <= imageHeight * 0.88
            nearSideAxis && insidePriceScale
        }
        val timeAxisLines = chartLines.filter { it.top >= imageHeight * 0.82 }
        data class MatchLocation(
            val xCenter: Int,
            val method: AxisAnchorPositionMethod,
            val leftPx: Int?,
            val topPx: Int?,
            val rightPx: Int?,
            val bottomPx: Int?
        )

        fun matchLocation(
            line: OcrLine,
            start: Int,
            endExclusive: Int,
            matchCount: Int
        ): MatchLocation {
            val matchedText = line.text.substring(start, endExclusive).trim()
            if (matchCount <= 1 && matchedText == line.text.trim()) {
                return MatchLocation(
                    ((line.left + line.right) / 2).coerceIn(0, imageWidth - 1),
                    AxisAnchorPositionMethod.OCR_LINE_CENTER,
                    line.left.coerceIn(0, imageWidth - 1),
                    line.top.coerceIn(0, imageHeight - 1),
                    line.right.coerceIn(0, imageWidth - 1),
                    line.bottom.coerceIn(0, imageHeight - 1)
                )
            }

            val elementRanges = mutableListOf<Pair<IntRange, OcrElementBox>>()
            var searchFrom = 0
            line.elements.forEach { element ->
                val token = element.text.trim()
                if (token.isNotEmpty()) {
                    val tokenStart = line.text.indexOf(token, searchFrom, ignoreCase = true)
                    if (tokenStart >= 0) {
                        val tokenEnd = tokenStart + token.length
                        elementRanges += (tokenStart until tokenEnd) to element
                        searchFrom = tokenEnd
                    }
                }
            }
            val relevantElements = elementRanges.filter { (range, _) ->
                range.first < endExclusive && range.last + 1 > start
            }
            if (relevantElements.isNotEmpty()) {
                val coveredCharacters = relevantElements.flatMap { (range, _) ->
                    (maxOf(range.first, start) until minOf(range.last + 1, endExclusive)).toList()
                }.toSet()
                val allLabelCharactersCovered = (start until endExclusive)
                    .filter { !line.text[it].isWhitespace() }
                    .all { it in coveredCharacters }
                if (allLabelCharactersCovered) {
                    val left = relevantElements.minOf { it.second.left }.coerceIn(0, imageWidth - 1)
                    val top = relevantElements.minOf { it.second.top }.coerceIn(0, imageHeight - 1)
                    val right = relevantElements.maxOf { it.second.right }.coerceIn(0, imageWidth - 1)
                    val bottom = relevantElements.maxOf { it.second.bottom }.coerceIn(0, imageHeight - 1)
                    return MatchLocation(
                        (left + right) / 2,
                        AxisAnchorPositionMethod.OCR_LINE_CENTER,
                        left, top, right, bottom
                    )
                }
            }

            val textLength = line.text.length.coerceAtLeast(1)
            val fraction = ((start + endExclusive) / 2.0 / textLength).coerceIn(0.0, 1.0)
            val estimatedX = (line.left + (line.right - line.left) * fraction).toInt()
                .coerceIn(0, imageWidth - 1)
            return MatchLocation(
                estimatedX, AxisAnchorPositionMethod.TEXT_OFFSET_ESTIMATE,
                null, null, null, null
            )
        }

        val priceAxisAnchors = priceLines.flatMap { line ->
            val matches = priceRegex.findAll(line.text).toList()
            matches.mapNotNull { match ->
                val normalizedLabel = match.value.replace(",", "")
                val value = normalizedLabel.toDoubleOrNull() ?: return@mapNotNull null
                val side = when {
                    line.left <= imageWidth * 0.10 -> PriceAxisSide.LEFT
                    line.right >= imageWidth * 0.90 -> PriceAxisSide.RIGHT
                    else -> return@mapNotNull null
                }
                val (xCenter, positionMethod, labelLeftPx, labelTopPx, labelRightPx, labelBottomPx) = matchLocation(
                    line, match.range.first, match.range.last + 1, matches.size
                )
                PriceAxisAnchor(
                    value = value,
                    label = normalizedLabel,
                    xCenterPx = xCenter,
                    yCenterPx = ((line.top + line.bottom) / 2).coerceIn(0, imageHeight - 1),
                    side = side,
                    sourceText = line.text,
                    positionMethod = positionMethod,
                    labelLeftPx = labelLeftPx,
                    labelTopPx = labelTopPx,
                    labelRightPx = labelRightPx,
                    labelBottomPx = labelBottomPx
                )
            }
        }.distinctBy { Triple(it.value, it.yCenterPx, it.side) }

        val timeAxisAnchors = timeAxisLines.flatMap { line ->
            val dateMatches = dateRegex.findAll(line.text).toList()
            val clockMatches = timeRegex.findAll(line.text).toList()
            when {
                dateMatches.isNotEmpty() && clockMatches.isNotEmpty() &&
                    dateMatches.size == clockMatches.size -> {
                    val pairCount = minOf(dateMatches.size, clockMatches.size)
                    (0 until pairCount).map { index ->
                        val dateMatch = dateMatches[index]
                        val clockMatch = clockMatches[index]
                        val start = minOf(dateMatch.range.first, clockMatch.range.first)
                        val end = maxOf(dateMatch.range.last, clockMatch.range.last) + 1
                        val (xCenter, method, labelLeftPx, labelTopPx, labelRightPx, labelBottomPx) = matchLocation(line, start, end, pairCount)
                        TimeAxisAnchor(
                            label = "${dateMatch.value} ${clockMatch.value}",
                            xCenterPx = xCenter,
                            yCenterPx = ((line.top + line.bottom) / 2).coerceIn(0, imageHeight - 1),
                            kind = TimeAxisLabelKind.DATE_TIME,
                            sourceText = line.text,
                            positionMethod = method,
                            labelLeftPx = labelLeftPx,
                            labelTopPx = labelTopPx,
                            labelRightPx = labelRightPx,
                            labelBottomPx = labelBottomPx
                        )
                    }
                }
                dateMatches.isNotEmpty() && clockMatches.isNotEmpty() -> {
                    val dateAnchors = dateMatches.map { match ->
                        val (xCenter, method, labelLeftPx, labelTopPx, labelRightPx, labelBottomPx) = matchLocation(
                            line, match.range.first, match.range.last + 1, dateMatches.size
                        )
                        TimeAxisAnchor(
                            label = match.value,
                            xCenterPx = xCenter,
                            yCenterPx = ((line.top + line.bottom) / 2).coerceIn(0, imageHeight - 1),
                            kind = TimeAxisLabelKind.DATE,
                            sourceText = line.text,
                            positionMethod = method,
                            labelLeftPx = labelLeftPx,
                            labelTopPx = labelTopPx,
                            labelRightPx = labelRightPx,
                            labelBottomPx = labelBottomPx
                        )
                    }
                    val clockAnchors = clockMatches.map { match ->
                        val (xCenter, method, labelLeftPx, labelTopPx, labelRightPx, labelBottomPx) = matchLocation(
                            line, match.range.first, match.range.last + 1, clockMatches.size
                        )
                        TimeAxisAnchor(
                            label = match.value,
                            xCenterPx = xCenter,
                            yCenterPx = ((line.top + line.bottom) / 2).coerceIn(0, imageHeight - 1),
                            kind = TimeAxisLabelKind.CLOCK,
                            sourceText = line.text,
                            positionMethod = method,
                            labelLeftPx = labelLeftPx,
                            labelTopPx = labelTopPx,
                            labelRightPx = labelRightPx,
                            labelBottomPx = labelBottomPx
                        )
                    }
                    dateAnchors + clockAnchors
                }
                dateMatches.isNotEmpty() -> dateMatches.map { match ->
                    val (xCenter, method, labelLeftPx, labelTopPx, labelRightPx, labelBottomPx) = matchLocation(
                        line, match.range.first, match.range.last + 1, dateMatches.size
                    )
                    TimeAxisAnchor(
                        label = match.value,
                        xCenterPx = xCenter,
                        yCenterPx = ((line.top + line.bottom) / 2).coerceIn(0, imageHeight - 1),
                        kind = TimeAxisLabelKind.DATE,
                        sourceText = line.text,
                        positionMethod = method,
                        labelLeftPx = labelLeftPx,
                        labelTopPx = labelTopPx,
                        labelRightPx = labelRightPx,
                        labelBottomPx = labelBottomPx
                    )
                }
                else -> clockMatches.map { match ->
                    val (xCenter, method, labelLeftPx, labelTopPx, labelRightPx, labelBottomPx) = matchLocation(
                        line, match.range.first, match.range.last + 1, clockMatches.size
                    )
                    TimeAxisAnchor(
                        label = match.value,
                        xCenterPx = xCenter,
                        yCenterPx = ((line.top + line.bottom) / 2).coerceIn(0, imageHeight - 1),
                        kind = TimeAxisLabelKind.CLOCK,
                        sourceText = line.text,
                        positionMethod = method,
                        labelLeftPx = labelLeftPx,
                        labelTopPx = labelTopPx,
                        labelRightPx = labelRightPx,
                        labelBottomPx = labelBottomPx
                    )
                }
            }
        }.distinctBy { Triple(it.label, it.xCenterPx, it.kind) }

        val prices = priceAxisAnchors.map { it.label }.distinct()
        // Keep the original label lists unchanged for intake screening. Composite
        // date-time anchors are additional geometry evidence for later calibration.
        val times = timeAxisLines.flatMap { line ->
            timeRegex.findAll(line.text).map { it.value }.toList()
        }.distinct()
        val dates = timeAxisLines.flatMap { line ->
            dateRegex.findAll(line.text).map { it.value }.toList()
        }.distinct()
        // Keep OCR acceptance aligned with the downstream calibrators. Both price and
        // intraday time fits require at least three exact OCR boxes; a line-level text-offset
        // estimate is not sufficient geometry and clock-only labels cannot define absolute time.
        val exactPriceAnchors = priceAxisAnchors.filter {
            it.positionMethod == AxisAnchorPositionMethod.OCR_LINE_CENTER
        }
        val timeCalibrationAnchors = when (timeframe) {
            "D1" -> timeAxisAnchors.filter {
                it.kind == TimeAxisLabelKind.DATE &&
                    it.positionMethod == AxisAnchorPositionMethod.OCR_LINE_CENTER &&
                    TimeAxisCalibrator.hasStrictFullYearDate(it.label)
            }
            else -> timeAxisAnchors.filter {
                it.kind == TimeAxisLabelKind.DATE_TIME &&
                    it.positionMethod == AxisAnchorPositionMethod.OCR_LINE_CENTER &&
                    TimeAxisCalibrator.hasStrictFullYearDateTime(it.label)
            }
        }

        val reasons = buildList {
            if (symbol == null) add("برچسب دقیق XAUUSD در تصویر خوانده نشد.")
            if (timeframe == null) add("تایم‌فریم از نوشتهٔ تصویر قابل تشخیص نیست.")
            if (priceAxisAnchors.size < 3) {
                add("حداقل سه برچسب قیمت برای کالیبراسیون محور لازم است.")
            }
            if (exactPriceAnchors.size != priceAxisAnchors.size) {
                add("موقعیت حداقل یک برچسب قیمت فقط تخمینی است؛ مختصات دقیق OCR لازم است.")
            }
            if (priceAxisAnchors.map { it.side }.distinct().size > 1) {
                add("برچسب‌های دو محور قیمت چپ و راست قابل ترکیب نیستند.")
            }
            if (timeCalibrationAnchors.size < 3) {
                add(if (timeframe == "D1") {
                    "حداقل سه لنگر دقیق تاریخ برای محور روزانه لازم است."
                } else {
                    "حداقل سه لنگر دقیق شامل تاریخ و ساعت برای کالیبراسیون محور زمان لازم است."
                })
            }
            if (timeCalibrationAnchors.size != timeAxisAnchors.size) {
                add(if (timeframe == "D1") {
                    "همهٔ برچسب‌های روزانه باید تاریخ کاملِ معتبر با سال مشخص داشته باشند."
                } else {
                    "همهٔ برچسب‌های محور زمان باید تاریخ کاملِ معتبر با سال مشخص، ساعت و مختصات دقیق داشته باشند."
                })
            }
        }
        return ChartTextAssessment(
            rawText = rawText,
            detectedSymbol = symbol,
            detectedTimeframe = timeframe,
            priceLabels = prices,
            timeLabels = times,
            accepted = reasons.isEmpty(),
            rejectionReasons = reasons,
            ignoredUiStatusLines = emptyList(),
            dateLabels = dates,
            imageWidthPx = imageWidth,
            imageHeightPx = imageHeight,
            priceAxisAnchors = priceAxisAnchors,
            timeAxisAnchors = timeAxisAnchors
        )
    }
}
