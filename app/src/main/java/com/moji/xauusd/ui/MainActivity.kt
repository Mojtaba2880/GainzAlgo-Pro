package com.moji.xauusd.ui

import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ArrayAdapter
import android.widget.AdapterView
import android.widget.Spinner
import android.widget.RadioButton
import android.widget.RadioGroup
import android.app.AlertDialog
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.moji.xauusd.domain.AnalysisGate
import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.domain.IntakePolicy
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.image.ChartOcrInspector
import com.moji.xauusd.image.BitmapPreviewSampling
import com.moji.xauusd.image.ChartTextAssessment
import com.moji.xauusd.image.CandlePixelColorProfile
import com.moji.xauusd.image.CandlePixelDirection
import com.moji.xauusd.image.ScreenshotTimeAxisSettings
import com.moji.xauusd.image.ScreenshotTimestampConvention
import com.moji.xauusd.image.ScreenshotGeometryDiagnostic
import com.moji.xauusd.image.ScreenshotExtractionConfig
import com.moji.xauusd.image.ScreenshotExtractionCandidate
import com.moji.xauusd.image.ScreenshotExtractionPipeline
import com.moji.xauusd.image.ScreenshotPlotBoundsEstimator
import com.moji.xauusd.image.BitmapPlotBounds
import com.moji.xauusd.market.Direction
import com.moji.xauusd.market.ImageOnlyScenarioEngine
import com.moji.xauusd.market.ImageOnlyScenarioResult
import com.moji.xauusd.market.MultiTimeframeEngine
import com.moji.xauusd.risk.RiskSizingCalculator
import com.moji.xauusd.risk.RiskSizingInput
import com.moji.xauusd.risk.LocalizedRiskNumberParser
import com.moji.xauusd.storage.ChartSessionStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    private lateinit var store: ChartSessionStore
    private lateinit var content: LinearLayout
    private var pendingTimeframe: Timeframe? = null
    private val ocrResults = mutableMapOf<Timeframe, ChartTextAssessment>()

    private companion object {
        // Prevent overlapping writes even if Android recreates the Activity during a save.
        val imageSaveInProgress = java.util.concurrent.atomic.AtomicBoolean(false)
    }

    private val imagePicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val timeframe = pendingTimeframe
        pendingTimeframe = null
        if (uri == null || timeframe == null) return@registerForActivityResult
        if (!imageSaveInProgress.compareAndSet(false, true)) {
            Toast.makeText(this, "ذخیرهٔ تصویر قبلی هنوز در حال انجام است.", Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        Toast.makeText(this, "ذخیرهٔ تصویر در پس‌زمینه آغاز شد.", Toast.LENGTH_SHORT).show()
        Thread({
            val saveResult = runCatching { store.saveImage(uri, timeframe) }
            runOnUiThread {
                try {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    saveResult.onSuccess { record ->
                        ocrResults.keys.filter { key ->
                            key == record.timeframe ||
                                (record.timeframe != Timeframe.D1 && key != Timeframe.D1 && key.order > record.timeframe.order)
                        }.toList().forEach(ocrResults::remove)
                        Toast.makeText(this, "تصویر ${record.timeframe.name} ذخیره شد؛ بررسی نوشته‌های تصویر آغاز شد.", Toast.LENGTH_SHORT).show()
                        render()
                        inspectRecord(record)
                    }.onFailure { error ->
                        Toast.makeText(this, error.message ?: "ذخیره تصویر ناموفق بود.", Toast.LENGTH_LONG).show()
                    }
                } finally {
                    imageSaveInProgress.set(false)
                }
            }
        }, "chart-image-save").start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ChartSessionStore(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(245, 247, 250))
            isFillViewport = true
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(20), dp(18), dp(28))
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, windowInsets ->
            val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            windowInsets
        }
        scroll.addView(content)
        setContentView(scroll)
        render()
        store.records().values.forEach(::inspectRecord)
    }

    private fun inspectRecord(record: ChartImageRecord) {
        Thread({
            // Hashing and BitmapFactory decoding inside inspect() can be expensive.
            // Keep the entire pre-OCR file and bitmap path off the Android main thread.
            val integrityValid = store.verifyIntegrity(record)
            if (store.records()[record.timeframe]?.sha256 != record.sha256) return@Thread
            if (!integrityValid) {
                runOnUiThread {
                    if (isFinishing || isDestroyed ||
                        store.records()[record.timeframe]?.sha256 != record.sha256
                    ) return@runOnUiThread
                    ocrResults[record.timeframe] = ChartTextAssessment(
                        "", null, null, emptyList(), emptyList(), false,
                        listOf("یکپارچگی فایل تصویر با SHA-256 ثبت‌شده مطابقت ندارد؛ تصویر دوباره بارگذاری شود.")
                    )
                    render()
                }
                return@Thread
            }
            ChartOcrInspector.inspect(this, store.imageFile(record)) { result ->
                // Ignore results for an Activity that ended or an image that was replaced.
                runOnUiThread {
                    if (isFinishing || isDestroyed ||
                        store.records()[record.timeframe]?.sha256 != record.sha256
                    ) return@runOnUiThread
                    result.onSuccess { assessment ->
                        ocrResults[record.timeframe] = assessment
                        render()
                    }.onFailure { error ->
                        ocrResults[record.timeframe] = ChartTextAssessment(
                            "", null, null, emptyList(), emptyList(), false,
                            listOf("خواندن تصویر ناموفق بود: ${error.message ?: "خطای نامشخص"}")
                        )
                        render()
                    }
                }
            }
        }, "chart-image-inspection").start()
    }
    override fun onDestroy() {
        if (::content.isInitialized) recycleImageBitmaps(content)
        super.onDestroy()
    }

    /**
     * Images are decoded into app-owned bitmaps for the timeframe previews.
     * Release them before replacing the view tree and when the Activity is destroyed,
     * rather than retaining one decoded bitmap per previous render.
     */
    private fun recycleImageBitmaps(view: View) {
        when (view) {
            is ImageView -> {
                val bitmap = (view.drawable as? BitmapDrawable)?.bitmap
                view.setImageDrawable(null)
                if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
            }
            is ViewGroup -> {
                for (index in 0 until view.childCount) {
                    recycleImageBitmaps(view.getChildAt(index))
                }
            }
        }
    }

    private fun render() {
        recycleImageBitmaps(content)
        content.removeAllViews()
        val records = store.records()

        content.addView(text("تحلیل‌گر طلا", 26, Color.rgb(24, 39, 58), true))
        content.addView(text("XAUUSD فقط · تایم ورود M5", 15, Color.rgb(75, 93, 115), true, top = 4))
        content.addView(text("تصاویر را به ترتیب D1 (اختیاری)، H4، H1، M15 و در آخر M5 اضافه کن.", 14, Color.DKGRAY, top = 14))

        val caution = text(
            "نسخه توسعه ۰٫۳٫۰: دریافت تصاویر چندتایم‌فریمی، OCR، پیشنهاد خودکار محدودهٔ نمودار، تشخیص رنگ متعارف کندل‌ها و استخراج آزمایشی OHLC فعال است. دقت استخراج هنوز با مجموعه‌مرجع مستقل و گوشی واقعی تأیید نشده؛ بنابراین خروجی‌ها کاندیدای پژوهشی‌اند و احتمال برد یا سیگنال تأییدشده محسوب نمی‌شوند. برنامه به بروکر یا قیمت زنده نیاز ندارد.",
            14, Color.rgb(125, 73, 16), top = 14
        ).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(Color.rgb(255, 242, 220))
        }
        content.addView(caution)

        Timeframe.entries.forEach { timeframe ->
            content.addView(timeframeCard(timeframe, records[timeframe], records))
        }

        content.addView(sectionTitle("تحلیل فقط از روی تصاویر", top = 20))
        content.addView(text(
            "ورودی تحلیل فقط تصاویر نمودار D1 (اختیاری)، H4، H1، M15 و M5 است. اتصال بروکر، قیمت زنده و فید بیرونی در این برنامه لازم نیست و استفاده نمی‌شود؛ تمام سطوح باید از خود تصاویر استخراج شوند.",
            14, Color.DKGRAY, top = 6
        ))
        content.addView(text(
            "درصدهای خروجی، قدرت شواهد سناریوهای صعودی، نزولی و عدم معامله را نشان می‌دهند. این امتیازها تا پیش از کالیبراسیون مستقل، احتمال واقعی برد یا رسیدن قیمت به هدف نیستند.",
            14, Color.DKGRAY, top = 6
        ))

        val gate = AnalysisGate.evaluate(records)
        content.addView(sectionTitle("وضعیت تحلیل", top = 20))
        content.addView(text(
            if (gate.mayAnalyze) "آماده بررسی" else "فعلاً تحلیل معتبر صادر نمی‌شود",
            16, Color.rgb(147, 63, 26), true, top = 8
        ))
        val reason = when {
            gate.reasons.any { it.contains("تصویر") } -> "ابتدا تصاویر ضروری را کامل کن."
            gate.reasons.any { it.contains("استخراج") } ->
                "تشخیص پیکسلی کندل‌ها و تبدیل آن‌ها به OHLC از خود تصویر هنوز کامل و اعتبارسنجی نشده است؛ بنابراین فعلاً درصد یا سناریوی ساختگی نمایش داده نمی‌شود."
            else -> "ورودی تصویری هنوز تمام شروط لازم برای تحلیل را ندارد."
        }
        content.addView(text(reason, 14, Color.DKGRAY, top = 6))

        val reviewButton = Button(this).apply {
            text = "بررسی اعتبار ورودی‌ها"
            isAllCaps = false
            setOnClickListener {
                val latest = AnalysisGate.evaluate(store.records())
                val message = if (latest.mayAnalyze) "ورودی‌ها برای تحلیل آماده‌اند." else latest.reasons.joinToString("\n")
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
            }
        }
        content.addView(reviewButton, layoutParams(top = 14))

        val candidatePreviewReady = records[Timeframe.M5]?.let { record ->
            ocrResults[Timeframe.M5]?.let { assessment ->
                assessment.accepted && automaticPlotBounds(record, assessment) != null &&
                    effectiveTimeAxisSettings(record) != null
            } == true
        } == true
        val candidatePreviewButton = Button(this).apply {
            text = "تحلیل آزمایشی چندتایم‌فریمی و سناریوها"
            isAllCaps = false
            isEnabled = candidatePreviewReady
            alpha = if (isEnabled) 1f else 0.45f
            setOnClickListener { runCandidateAnalysisPreview(records) }
        }
        content.addView(candidatePreviewButton, layoutParams(top = 8))
        content.addView(text(
            "این گزارش از OHLC کاندیدا ساخته می‌شود؛ درصدها امتیاز شواهد هستند، نه احتمال برد. تا اعتبارسنجی مستقل، برای معامله قابل استفاده نیست.",
            12, Color.rgb(125, 73, 16), top = 4
        ))

        val resetButton = Button(this).apply {
            text = "پاک‌کردن تصاویر این پرونده"
            isAllCaps = false
            setOnClickListener {
                if (!imageSaveInProgress.compareAndSet(false, true)) {
                    Toast.makeText(this@MainActivity, "عملیات فایل قبلی هنوز در حال انجام است.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                isEnabled = false
                Thread({
                    val result = runCatching { store.clearAll() }
                    runOnUiThread {
                        try {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            result.onSuccess {
                                ocrResults.clear()
                                Toast.makeText(this@MainActivity, "تصاویر پرونده پاک شد.", Toast.LENGTH_SHORT).show()
                                render()
                            }.onFailure {
                                Toast.makeText(this@MainActivity, it.message ?: "پاک‌کردن تصاویر ناموفق بود.", Toast.LENGTH_LONG).show()
                                render()
                            }
                        } finally {
                            imageSaveInProgress.set(false)
                        }
                    }
                }, "chart-session-clear").start()
            }
        }
        content.addView(resetButton, layoutParams(top = 4))
        content.addView(text("فایل‌ها فقط در فضای داخلی همین برنامه ذخیره می‌شوند. هش شناسهٔ هر فایل برای کنترل تغییرناپذیری ثبت می‌شود.", 12, Color.GRAY, top = 10))
    }

    private fun timeframeCard(
        timeframe: Timeframe,
        record: ChartImageRecord?,
        records: Map<Timeframe, ChartImageRecord>
    ): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(Color.WHITE)
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val title = TextView(this).apply {
            text = timeframe.label + if (timeframe.required) " · ضروری" else " · اختیاری"
            textSize = 15f
            setTextColor(Color.rgb(30, 45, 65))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        head.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val button = Button(this).apply {
            text = if (record == null) "افزودن تصویر" else "جایگزینی"
            isAllCaps = false
            isEnabled = IntakePolicy.canAdd(timeframe, records)
            alpha = if (isEnabled) 1f else 0.45f
            setOnClickListener {
                if (imageSaveInProgress.get()) {
                    Toast.makeText(this@MainActivity, "ذخیرهٔ تصویر قبلی هنوز در حال انجام است.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                pendingTimeframe = timeframe
                imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        }
        head.addView(button)
        card.addView(head)

        if (record == null) {
            card.addView(text("هنوز تصویری ثبت نشده است.", 12, Color.GRAY, top = 4))
        } else {
            val meta = "${record.widthPx}×${record.heightPx} · ${if (record.horizontalLayout) "افقی" else "غیراستاندارد"} · ${if (record.resolutionAdequate) "وضوح پایه مناسب" else "وضوح پایین"} · نماد تأییدنشده"
            card.addView(text(meta, 12, Color.DKGRAY, top = 5))
            val ocr = ocrResults[timeframe]
            val ocrMessage = when {
                ocr == null -> "بررسی نوشته‌های تصویر: در انتظار"
                ocr.detectedTimeframe != null && ocr.detectedTimeframe != timeframe.name ->
                    "خطای تایم‌فریم: داخل تصویر ${ocr.detectedTimeframe} خوانده شد، اما این جایگاه برای ${timeframe.name} است."
                ocr.accepted -> "OCR: نماد ${ocr.detectedSymbol} و تایم‌فریم ${ocr.detectedTimeframe} خوانده شد؛ محورهای قیمت/زمان نیز برچسب دارند. استخراج کندل هنوز تأیید نشده است."
                else -> "OCR: تصویر برای اعتبارسنجی کافی نیست. " + ocr.rejectionReasons.joinToString(" ")
            }
            card.addView(text(ocrMessage, 12, if (ocr?.accepted == true) Color.rgb(40, 100, 65) else Color.rgb(125, 73, 16), top = 5))
            val date = SimpleDateFormat("yyyy/MM/dd  HH:mm:ss", Locale.ROOT).format(Date(record.savedAtEpochMs))
            card.addView(text("ثبت: $date · SHA-256: ${record.sha256.take(16)}…", 11, Color.GRAY, top = 2))
            val image = ImageView(this).apply {
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                tag = record.sha256
                setBackgroundColor(Color.rgb(236, 240, 244))
                contentDescription = "پیش‌نمایش نمودار ${record.timeframe.name}"
                maxHeight = dp(170)
            }
            card.addView(image, LinearLayout.LayoutParams(-1, dp(170)))
            Thread({
                val decoded = runCatching { decodeVerifiedPreview(record, 1000, 360) }
                runOnUiThread {
                    val bitmap = decoded.getOrNull()
                    if (bitmap == null) {
                        if (!isFinishing && !isDestroyed && image.parent != null &&
                            image.tag == record.sha256 &&
                            store.records()[timeframe]?.sha256 == record.sha256
                        ) {
                            image.contentDescription = "خواندن پیش‌نمایش تصویر ناموفق بود."
                        }
                        return@runOnUiThread
                    }
                    if (isFinishing || isDestroyed || image.parent == null ||
                        image.tag != record.sha256 ||
                        store.records()[timeframe]?.sha256 != record.sha256
                    ) {
                        bitmap.recycle()
                    } else {
                        image.setImageBitmap(bitmap)
                    }
                }
            }, "chart-preview-${timeframe.name}").start()
            val savedBounds = store.plotBounds(record)
            val suggestedBounds = ocr?.takeIf { it.accepted && it.sourceImageSha256 == record.sha256 }
                ?.let { ScreenshotPlotBoundsEstimator.estimate(it).getOrNull()?.bounds }
            card.addView(text(
                when {
                    savedBounds != null -> "محدودهٔ نمودار برای همین تصویر ذخیره شده است."
                    suggestedBounds != null -> "محدودهٔ پیشنهادی OCR در استخراج آزمایشی خودکار استفاده می‌شود؛ بازبینی دستی اختیاری است."
                    else -> "محدودهٔ نمودار: انتخاب دستی لازم است."
                },
                12,
                if (savedBounds != null) Color.rgb(40, 100, 65) else Color.rgb(125, 73, 16),
                top = 5
            ))
            val selectPlot = Button(this).apply {
                text = when {
                    savedBounds != null -> "اصلاح محدودهٔ نمودار"
                    suggestedBounds != null -> "بازبینی یا اصلاح محدودهٔ خودکار"
                    else -> "تعیین محدودهٔ نمودار"
                }
                isAllCaps = false
                setOnClickListener { showPlotSelector(record) }
            }
            card.addView(selectPlot, layoutParams(top = 4))
            val savedProfile = store.colorProfile(record)
            card.addView(text(
                if (savedProfile == null) "رنگ کندل‌ها: تشخیص خودکار از تصویر (بدون نمونه‌برداری دستی)" else
                    "پروفایل رنگ کندل صعودی/نزولی برای همین تصویر ثبت شده است.",
                12, if (savedProfile == null) Color.rgb(125, 73, 16) else Color.rgb(40, 100, 65), top = 5
            ))
            val selectColors = Button(this).apply {
                text = if (savedProfile == null) "تعیین رنگ کندل صعودی/نزولی" else "اصلاح پروفایل رنگ کندل‌ها"
                isAllCaps = false
                setOnClickListener { showColorProfileSelector(record) }
            }
            card.addView(selectColors, layoutParams(top = 4))
            val ownTimeSettings = store.timeAxisSettings(record)
            val inheritedTimeSettings = if (ownTimeSettings == null) {
                store.inheritedTimeAxisSettings(record)
            } else null
            val timeSettings = ownTimeSettings ?: inheritedTimeSettings ?: effectiveTimeAxisSettings(record)
            val automaticTimeSettings = ownTimeSettings == null && inheritedTimeSettings == null
            card.addView(text(
                if (automaticTimeSettings) {
                    "زمان محور به‌صورت خودکار از برچسب‌های خود تصویر خوانده می‌شود؛ زمان نمودار بدون تبدیل منطقهٔ زمانی و با مبنای آغاز کندل نگهداری می‌شود."
                } else {
                    "مبنای زمان: ${timeSettings.zoneId} · ${if (timeSettings.timestampConvention == ScreenshotTimestampConvention.BAR_OPEN) "زمان بازشدن" else "زمان بسته‌شدن"}" +
                        if (ownTimeSettings == null) " · هماهنگ‌شده با تصویر دیگر" else " · تنظیم اختصاصی همین تصویر"
                },
                12, Color.rgb(40, 100, 65), top = 5
            ))
            val timeButton = Button(this).apply {
                text = if (automaticTimeSettings) "تنظیم دستی زمان (اختیاری)" else "اصلاح تنظیمات زمان"
                isAllCaps = false
                setOnClickListener { showTimeAxisSettings(record) }
            }
            card.addView(timeButton, layoutParams(top = 4))
            val geometryButton = Button(this).apply {
                text = "آزمایش هندسهٔ پیکسلی نمودار"
                isAllCaps = false
                isEnabled = savedBounds != null
                alpha = if (isEnabled) 1f else 0.45f
                setOnClickListener { runGeometryDiagnostic(record) }
            }
            card.addView(geometryButton, layoutParams(top = 4))
            card.addView(text(
                "این بررسی فقط اجزای رنگیِ کاندیدا را می‌شمارد؛ تأیید کندل یا استخراج OHLC نیست.",
                11, Color.GRAY, top = 2
            ))
            val extractionReady = ocr?.let { assessment ->
                automaticPlotBounds(record, assessment) != null && timeSettings != null
            } == true
            val extractionButton = Button(this).apply {
                text = "آزمایش استخراج اولیهٔ OHLC (غیرتأییدشده)"
                isAllCaps = false
                isEnabled = extractionReady
                alpha = if (isEnabled) 1f else 0.45f
                setOnClickListener {
                    val assessment = ocrResults[timeframe] ?: return@setOnClickListener
                    runExtractionCandidateDiagnostic(record, assessment)
                }
            }
            card.addView(extractionButton, layoutParams(top = 4))
            card.addView(text(
                "این مسیر فقط کاندیدای OHLC می‌سازد؛ آستانهٔ کالیبراسیونِ اثبات‌شده یا تأیید استخراج واقعی ندارد و دروازهٔ تحلیل را باز نمی‌کند.",
                11, Color.GRAY, top = 2
            ))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(card)
            setPadding(0, dp(6), 0, 0)
        }
    }

    /**
     * Uses a saved per-image rectangle when present; otherwise derives a conservative
     * proposal from exact OCR axis-label boxes bound to this exact screenshot hash.
     * The proposal remains candidate-only and never opens AnalysisGate.
     */
    /**
     * The chart timezone and bar-label convention are shared by screenshots from one chart.
     * Reuse another current timeframe only when its saved settings do not conflict.
     */
    /**
     * Chart-axis labels are chart-local wall-clock values. UTC is used only as a neutral,
     * fixed coordinate system so screenshots from the same chart align without asking the
     * user to know the broker/chart timezone. It is not presented as the chart's real zone.
     * Supported chart labels are interpreted as bar-open timestamps unless the user overrides
     * that convention for a specific screenshot.
     */
    private fun effectiveTimeAxisSettings(record: ChartImageRecord): ScreenshotTimeAxisSettings {
        return store.timeAxisSettings(record)
            ?: store.inheritedTimeAxisSettings(record)
            ?: ScreenshotTimeAxisSettings("UTC", ScreenshotTimestampConvention.BAR_OPEN)
    }

    private fun automaticPlotBounds(
        record: ChartImageRecord,
        assessment: ChartTextAssessment
    ): BitmapPlotBounds? {
        store.plotBounds(record)?.let { saved ->
            return saved.takeIf { it.isInside(record.widthPx, record.heightPx) }
        }
        if (!assessment.accepted ||
            assessment.sourceImageSha256?.equals(record.sha256, ignoreCase = true) != true ||
            assessment.imageWidthPx != record.widthPx ||
            assessment.imageHeightPx != record.heightPx
        ) return null
        return ScreenshotPlotBoundsEstimator.estimate(assessment)
            .getOrNull()
            ?.bounds
            ?.takeIf { it.isInside(record.widthPx, record.heightPx) }
    }

    private fun runGeometryDiagnostic(record: ChartImageRecord) {
        if (store.records()[record.timeframe]?.sha256 != record.sha256) {
            Toast.makeText(this, "تصویر جایگزین شده است؛ بررسی لغو شد.", Toast.LENGTH_LONG).show()
            return
        }
        Thread({
            val result = ScreenshotGeometryDiagnostic(store).inspect(record)
            runOnUiThread {
                if (store.records()[record.timeframe]?.sha256 != record.sha256) return@runOnUiThread
                result.onSuccess { geometry ->
                    val detection = geometry.detection
                    val clippedCandidates = detection.candidates.count { it.touchesPlotBoundary }
                    val message = buildString {
                        append("اجزای هندسی کاندیدا: ${detection.candidates.size}")
                        append("\nکاندیداهای بریده‌شده در لبه: ${clippedCandidates}")
                        append("\nگروه‌های رنگی ردشده: ${detection.rejectedColumnGroups}")
                        detection.reason?.let { append("\nنتیجه: ").append(it) }
                        append("\n\nاین خروجی صرفاً تشخیصی است؛ تعداد کاندیداها معادل تعداد کندل‌های واقعی نیست و هیچ OHLC یا سیگنالی تولید نمی‌کند.")
                    }
                    AlertDialog.Builder(this)
                        .setTitle("گزارش هندسهٔ تصویر ${record.timeframe.name}")
                        .setMessage(message)
                        .setPositiveButton("باشه", null)
                        .show()
                }.onFailure { error ->
                    Toast.makeText(
                        this,
                        error.message ?: "بررسی هندسهٔ تصویر ناموفق بود.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }, "screenshot-geometry-diagnostic").start()
    }

    private fun runExtractionCandidateDiagnostic(
        record: ChartImageRecord,
        assessment: ChartTextAssessment
    ) {
        val current = store.records()[record.timeframe]
        if (current?.sha256 != record.sha256) {
            Toast.makeText(this, "تصویر جایگزین شده است؛ استخراج لغو شد.", Toast.LENGTH_LONG).show()
            return
        }
        val plotBounds = automaticPlotBounds(record, assessment)
        val colorProfile = store.colorProfile(record)
        val timeSettings = effectiveTimeAxisSettings(record)
        if (plotBounds == null || timeSettings == null ||
            !assessment.accepted
        ) {
            Toast.makeText(this, "تنظیمات تصویر یا OCR برای استخراج اولیه کامل نیست.", Toast.LENGTH_LONG).show()
            return
        }
        val axisResidualLimits = ScreenshotPlotBoundsEstimator.calibrationResidualLimits(assessment)
            .getOrElse { error ->
                Toast.makeText(this, error.message ?: "کالیبراسیون محور از برچسب‌های تصویر قابل اعتماد نیست.", Toast.LENGTH_LONG).show()
                return
            }
        val barDurationMillis = when (record.timeframe) {
            Timeframe.M5 -> 5L * 60_000L
            Timeframe.M15 -> 15L * 60_000L
            Timeframe.H1 -> 60L * 60_000L
            Timeframe.H4 -> 4L * 60L * 60_000L
            Timeframe.D1 -> 24L * 60L * 60_000L
        }
        Thread({
            val result = runCatching {
                require(store.verifyIntegrity(record)) {
                    "Stored screenshot changed or failed its SHA-256 integrity check; extraction cancelled."
                }
                require(store.records()[record.timeframe]?.sha256 == record.sha256) {
                    "Screenshot was replaced before candidate extraction began."
                }
                val crop = ScreenshotExtractionPipeline.decodePlotCrop(
                    store.imageFile(record), record, plotBounds
                ).getOrThrow()
                try {
                    ScreenshotExtractionPipeline.extract(
                        bitmap = crop,
                        record = record,
                        ocr = assessment,
                        config = ScreenshotExtractionConfig(
                            timeframe = record.timeframe,
                            plotBounds = plotBounds,
                            colorProfile = colorProfile,
                            timeframeDurationMillis = barDurationMillis,
                            zoneId = ZoneId.of(timeSettings.zoneId),
                            timestampConvention = timeSettings.timestampConvention,
                            // The image diagonal is only a permissive diagnostic ceiling.
                            // It is not a production calibration tolerance or a verification criterion.
                            maximumPriceResidualPixels = axisResidualLimits.priceAxisPixels,
                            maximumTimeResidualPixels = axisResidualLimits.timeAxisPixels
                        )
                    ).getOrThrow()
                } finally {
                    crop.recycle()
                }
            }
            runOnUiThread {
                if (store.records()[record.timeframe]?.sha256 != record.sha256) return@runOnUiThread
                result.onSuccess { candidate ->
                    val message = buildString {
                        append("کاندیداهای هندسی/OHLC: ${candidate.detectedCandleCount}")
                        append("\nباقی‌ماندهٔ محور قیمت: ${"%.3f".format(Locale.ROOT, candidate.priceAxisResidualPixels)} پیکسل")
                        append("\nباقی‌ماندهٔ محور زمان: ${"%.3f".format(Locale.ROOT, candidate.timeAxisResidualPixels)} پیکسل")
                        append("\nبخش‌های پیوستهٔ کندل‌های دیده‌شده: ${candidate.segments.size}")
                        append("\nکندل‌های ناقصِ کنارگذاشته‌شده: ${candidate.incompleteCandleCount}")
                        append("\nاجزای رنگی مبهمِ کنارگذاشته‌شده: ${candidate.ignoredAmbiguousComponentCount}")
                        candidate.warnings.forEach { warning -> append("\nهشدار تشخیص: $warning") }
                        append("\nوقفه‌های زمانیِ نامشخص: ${candidate.timeGaps.size}")
                        candidate.timeGaps.forEachIndexed { index, gap ->
                            append("\nوقفه ${index + 1}: ${gap.unobservedBarIntervals} بازهٔ کندلیِ مشاهده‌نشده")
                        }
                        append("\n\nهش منبع: ${candidate.sourceImageSha256.take(16)}…")
                        append("\n\nوقفه‌ها به بازار تعطیل یا دادهٔ مفقود نسبت داده نمی‌شوند و هیچ کندلی بین آن‌ها ساخته نشده است.")
                        append("\n\nهشدار: این فقط خروجی کاندیدا از یک تصویر است. آستانه‌ها با مجموعهٔ واقعی برچسب‌خورده کالیبره نشده‌اند؛ صحت تمام کندل‌های قابل‌مشاهده و بسته‌بودن کندل آخر مستقل تأیید نشده است. هیچ سیگنالی صادر نمی‌شود.")
                    }
                    AlertDialog.Builder(this)
                        .setTitle("استخراج اولیهٔ ${record.timeframe.name}")
                        .setMessage(message)
                        .setPositiveButton("باشه", null)
                        .show()
                }.onFailure { error ->
                    AlertDialog.Builder(this)
                        .setTitle("استخراج اولیه رد شد")
                        .setMessage(error.message ?: "شرایط استخراج کاندیدا فراهم نیست.")
                        .setPositiveButton("باشه", null)
                        .show()
                }
            }
        }, "screenshot-ohlc-candidate").start()
    }

    private fun showRiskSizingDialog() {
        val fields = linkedMapOf<String, android.widget.EditText>()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        val direction = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("خرید (Buy)", "فروش (Sell)")
            )
            setSelection(0)
        }
        panel.addView(text("جهت معامله", 13, Color.DKGRAY, bold = true))
        panel.addView(direction, layoutParams(top = 2))

        fun addNumberField(key: String, label: String, defaultValue: String = "") {
            panel.addView(text(label, 12, Color.DKGRAY, top = 8))
            val input = android.widget.EditText(this).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                    android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                setSingleLine(true)
                textSize = 15f
                if (defaultValue.isNotEmpty()) setText(defaultValue)
                hint = "عدد را وارد کن"
            }
            fields[key] = input
            panel.addView(input, layoutParams(top = 2))
        }

        addNumberField("balance", "موجودی حساب (به ارز حساب)")
        addNumberField("riskPercent", "حداکثر ریسک هر معامله (%)", "1")
        addNumberField("entry", "قیمت ورود XAUUSD")
        addNumberField("stop", "قیمت حد ضرر")
        addNumberField("spread", "اسپرد (فاصلهٔ قیمت؛ اگر نمی‌دانی صفر وارد نکن)", "")
        addNumberField("slippage", "لغزش نامطلوب هر سمت (فاصلهٔ قیمت)", "0")
        addNumberField("tickSize", "اندازهٔ تیک قرارداد (Tick Size)")
        addNumberField("tickValue", "ارزش یک تیک برای ۱ لات، به ارز حساب")
        addNumberField("commission", "کمیسیون رفت‌وبرگشت هر لات، به ارز حساب", "0")
        addNumberField("swap", "بافر سوآپ هر لات، به ارز حساب", "0")
        addNumberField("minLot", "حداقل لات بروکر")
        addNumberField("lotStep", "گام تغییر لات بروکر")
        addNumberField("maxLot", "حداکثر لات مجاز بروکر")

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(panel)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("محاسبهٔ حجم بر اساس ریسک")
            .setMessage(
                "ارزش تیک باید مربوط به همان نماد، نوع حساب و ارز حساب باشد. " +
                    "اسپرد، لغزش و کمیسیون را هم بر اساس شرایط واقعی حسابت وارد کن. " +
                    "حجم نهایی همیشه رو به پایین گرد می‌شود تا از سقف ریسک عبور نکند."
            )
            .setView(scroll)
            .setNegativeButton("بستن", null)
            .setPositiveButton("محاسبه", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                fun number(key: String): Double? = parseUserNumber(fields[key]?.text?.toString().orEmpty())
                val requiredKeys = listOf(
                    "balance", "riskPercent", "entry", "stop", "spread", "slippage",
                    "tickSize", "tickValue", "commission", "swap", "minLot", "lotStep", "maxLot"
                )
                val missing = requiredKeys.filter { number(it) == null }
                if (missing.isNotEmpty()) {
                    Toast.makeText(this, "همهٔ فیلدهای عددی را با مقدار معتبر کامل کن.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val input = RiskSizingInput(
                    direction = if (direction.selectedItemPosition == 0) Direction.BULLISH else Direction.BEARISH,
                    accountBalance = number("balance")!!,
                    riskPercent = number("riskPercent")!!,
                    entryPrice = number("entry")!!,
                    stopPrice = number("stop")!!,
                    spreadPrice = number("spread")!!,
                    slippagePricePerSide = number("slippage")!!,
                    tickSize = number("tickSize")!!,
                    tickValuePerLot = number("tickValue")!!,
                    roundTripCommissionPerLot = number("commission")!!,
                    swapRiskBufferPerLot = number("swap")!!,
                    minimumLot = number("minLot")!!,
                    lotStep = number("lotStep")!!,
                    maximumLot = number("maxLot")!!
                )
                val plan = RiskSizingCalculator.calculate(input)
                val resultText = if (plan.valid) {
                    buildString {
                        append("حجم مجاز پیشنهادی: ${"%.2f".format(Locale.ROOT, plan.suggestedLotSize)} لات\n")
                        append("بودجهٔ ریسک: ${"%.2f".format(Locale.ROOT, plan.riskBudget)}\n")
                        append("زیان برآوردی در حد ضرر با هزینه‌ها: ${"%.2f".format(Locale.ROOT, plan.estimatedLossAtStop)}\n")
                        append("ریسک واقعی: ${"%.3f".format(Locale.ROOT, plan.estimatedRiskPercent)}٪\n")
                        append("فاصلهٔ حد ضرر: ${"%.2f".format(Locale.ROOT, plan.stopDistancePrice)}\n")
                        append("هزینهٔ قیمتی لحاظ‌شده: ${"%.2f".format(Locale.ROOT, plan.executionBufferPrice)}")
                        if (plan.cappedByMaximumLot) {
                            append("\nحجم به‌علت سقف بروکر محدود شده است.")
                        }
                    }
                } else {
                    "محاسبه رد شد؛ معامله با این ورودی‌ها مجاز نیست:\n" + plan.errors.joinToString("\n")
                }
                AlertDialog.Builder(this)
                    .setTitle(if (plan.valid) "برنامهٔ ریسک محاسبه شد" else "حجم قابل‌استفاده نیست")
                    .setMessage(resultText + "\n\nاین مقدار تخمین ریاضی بر اساس ورودی‌های توست؛ صحت ارزش تیک و هزینه‌ها باید از مشخصات همان بروکر تأیید شود.")
                    .setPositiveButton("باشه", null)
                    .show()
            }
        }
        dialog.show()
    }

    private fun parseUserNumber(raw: String): Double? =
        LocalizedRiskNumberParser.parse(raw)

    /**
     * Runs the screenshot candidate pipeline for all required timeframes, then connects
     * its output to structural MTF and scenario-evidence engines. This is not a trade signal.
     */
    private fun runCandidateAnalysisPreview(records: Map<Timeframe, ChartImageRecord>) {
        // M5 is the only mandatory timeframe for a candidate preview. Higher timeframes
        // improve context when available, but one unreadable chart must not block M5.
        val m5Record = records[Timeframe.M5]
        val m5Assessment = ocrResults[Timeframe.M5]
        val m5Ready = m5Record != null && m5Assessment != null &&
            m5Assessment.accepted && automaticPlotBounds(m5Record, m5Assessment) != null &&
            ScreenshotPlotBoundsEstimator.calibrationResidualLimits(m5Assessment).isSuccess &&
            effectiveTimeAxisSettings(m5Record) != null
        if (!m5Ready) {
            Toast.makeText(
                this,
                "برای پیش‌نمایش، تصویر M5 همراه با OCR، محدودهٔ نمودار و تنظیم زمان لازم است.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val requested = listOf(Timeframe.D1, Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
        val selected = requested.mapNotNull { timeframe ->
            val record = records[timeframe] ?: return@mapNotNull null
            val assessment = ocrResults[timeframe] ?: return@mapNotNull null
            if (assessment.accepted && automaticPlotBounds(record, assessment) != null &&
                ScreenshotPlotBoundsEstimator.calibrationResidualLimits(assessment).isSuccess &&
                effectiveTimeAxisSettings(record) != null
            ) record to assessment else null
        }
        val unavailable = requested.mapNotNull { timeframe ->
            val record = records[timeframe]
            val assessment = record?.let { ocrResults[timeframe] }
            val reason = when {
                record == null -> "تصویر ارسال نشده است."
                assessment == null -> "OCR تصویر آماده نیست."
                !assessment.accepted -> "متن/مشخصات نمودار از OCR تأیید نشد."
                automaticPlotBounds(record, assessment) == null -> "محدودهٔ نمودار از محورهای OCR قابل استخراج نیست."
                ScreenshotPlotBoundsEstimator.calibrationResidualLimits(assessment).isFailure ->
                    "مختصات برچسب‌های محور برای کنترل خطای استخراج کافی یا سازگار نیست."
                effectiveTimeAxisSettings(record) == null -> "تنظیم زمان با تصاویر دیگر سازگار یا ثبت نشده است."
                else -> null
            }
            reason?.let { "$timeframe: $it" }
        }
        Thread({
            val skippedTimeframes = unavailable.toMutableList()
            var dailyMessage = if (selected.any { it.first.timeframe == Timeframe.D1 }) {
                "D1 در حال بررسی است."
            } else {
                "D1 اختیاری استفاده نشد؛ تصویر یا تنظیمات کامل برای آن موجود نیست."
            }
            val result = runCatching {
                val candidates = linkedMapOf<String, ScreenshotExtractionCandidate>()
                selected.forEach { (record, assessment) ->
                    val unchanged = store.records()[record.timeframe]?.sha256 == record.sha256
                    if (!unchanged) {
                        val reason = "تصویر هنگام استخراج جایگزین شد."
                        if (record.timeframe == Timeframe.M5) error("تصویر M5 هنگام استخراج جایگزین شد؛ پیش‌نمایش لغو شد.")
                        skippedTimeframes += "${record.timeframe}: $reason"
                        if (record.timeframe == Timeframe.D1) dailyMessage = "D1 اختیاری کنار گذاشته شد: $reason"
                        return@forEach
                    }

                    val extraction = runCatching { extractCandidateForPreview(record, assessment) }
                    when (record.timeframe) {
                        Timeframe.M5 -> candidates["M5"] = extraction.getOrElse { throw it }
                        Timeframe.D1 -> {
                            val dailyCandidate = extraction.getOrNull()
                            if (dailyCandidate == null) {
                                val reason = extraction.exceptionOrNull()?.message ?: "استخراج ناموفق"
                                dailyMessage = "D1 اختیاری استفاده نشد: $reason"
                                skippedTimeframes += "D1: $reason"
                            } else {
                                candidates["D1"] = dailyCandidate
                                dailyMessage = "D1 نیز در پیش‌نمایش لحاظ شد."
                            }
                        }
                        else -> {
                            extraction.onSuccess { candidate -> candidates[record.timeframe.name] = candidate }
                                .onFailure { error ->
                                    skippedTimeframes += "${record.timeframe}: ${error.message ?: "استخراج ناموفق"}"
                                }
                        }
                    }
                }

                require("M5" in candidates) { "استخراج تصویر M5 موفق نشد؛ تحلیل ساختار ورود ممکن نیست." }
                val scenario = ImageOnlyScenarioEngine.analyzeCandidatePreview(candidates)
                val mtfCandles = candidates.mapValues { (_, candidate) ->
                    val last = candidate.segments.last()
                    candidate.candles.subList(last.firstIndex, last.lastIndex)
                }
                val mtf = MultiTimeframeEngine.analyze(
                    mtfCandles, allowPartialHigherTimeframes = true
                )
                val hashes = candidates.mapValues { it.value.sourceImageSha256 }
                val warnings = candidates.mapValues { it.value.warnings }
                val recognitionSummary = automaticRecognitionReport(candidates, mtf.structures)
                Triple(scenario, mtf, Triple(dailyMessage, skippedTimeframes.toList(), Triple(hashes, warnings, recognitionSummary)))
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { (scenario, mtf, previewStatus) ->
                    val (dailyStatus, skippedStatus, candidateInfo) = previewStatus
                    val (candidateHashes, candidateWarnings, recognitionSummary) = candidateInfo
                    val staleCandidate = candidateHashes.any { (timeframe, hash) ->
                        val key = runCatching { Timeframe.valueOf(timeframe) }.getOrNull() ?: return@any true
                        store.records()[key]?.sha256?.equals(hash, ignoreCase = true) != true
                    }
                    if (staleCandidate) {
                        Toast.makeText(this, "یکی از تصاویر استفاده‌شده تغییر کرده است؛ گزارش کنار گذاشته شد.", Toast.LENGTH_LONG).show()
                        return@runOnUiThread
                    }
                    val message = buildString {
                        append("تحلیل ساختاری تایم‌فریم‌ها (فقط کاندیدا):\n")
                        if (!mtf.valid) {
                            append("MTF رد شد: ${mtf.errors.joinToString("؛ ")}\n")
                        } else {
                            mtf.structures.forEach { (timeframe, structure) ->
                                append("$timeframe: ${directionLabel(structure.direction)}")
                                val lastBreak = structure.events.lastOrNull {
                                    it.type == com.moji.xauusd.market.EventType.BOS ||
                                        it.type == com.moji.xauusd.market.EventType.CHOCH
                                }
                                lastBreak?.let { append(" · ${it.type}") }
                                append("\n")
                            }
                            append("زمینهٔ تایم‌فریم‌های بالاتر: ${directionLabel(mtf.higherTimeframeBias)}\n")
                            append("جهت ساختار M5: ${directionLabel(mtf.m5Direction)}\n")
                            if (mtf.conflictingTimeframes.isNotEmpty()) {
                                append("تعارض جهت در: ${mtf.conflictingTimeframes.joinToString()}\n")
                            }
                        }
                        append("\n$dailyStatus\n")
                        if (skippedStatus.isNotEmpty()) {
                            append("\nتایم‌فریم‌های کنارگذاشته‌شده؛ تحلیل با داده‌های خوانا ادامه یافت:\n")
                            skippedStatus.forEach { append("• $it\n") }
                        }
                        val extractionWarnings = candidateWarnings.entries.flatMap { (timeframe, warnings) ->
                            warnings.map { "$timeframe: $it" }
                        }
                        if (extractionWarnings.isNotEmpty()) {
                            append("\nهشدارهای موضعیِ تشخیص تصویر: ${extractionWarnings.joinToString("؛ ")}\n")
                        }
                        if (mtf.warnings.isNotEmpty()) {
                            append("\nهشدارهای MTF: ${mtf.warnings.joinToString("؛ ")}\n")
                        }
                        append("\nتشخیص خودکار از تصاویر و ساختار بازار:\n")
                        append(recognitionSummary)
                        append("\n")
                        when (scenario) {
                            is ImageOnlyScenarioResult.Rejected -> {
                                append("\nسناریو و درصد صادر نشد؛ داده برای محاسبه کافی نیست:\n")
                                scenario.reasons.forEach { append("• $it\n") }
                            }
                            is ImageOnlyScenarioResult.Valid -> {
                                val assessment = scenario.assessment
                                append("\nامتیاز شواهد سناریوها (نه احتمال برد):\n")
                                append("صعودی: ${"%.1f".format(Locale.ROOT, assessment.bullish.strengthPercent)}٪\n")
                                append("نزولی: ${"%.1f".format(Locale.ROOT, assessment.bearish.strengthPercent)}٪\n")
                                append("عدم معامله: ${"%.1f".format(Locale.ROOT, assessment.noTradePercent)}٪\n")
                                append("\n${scenarioCaseText("صعودی", assessment.bullish)}\n")
                                append("\n${scenarioCaseText("نزولی", assessment.bearish)}\n")
                                append("\n${assessment.scoreLabel}\n")
                                if (assessment.limitations.isNotEmpty()) {
                                    append("\nمحدودیت‌ها: ${assessment.limitations.joinToString("؛ ")}\n")
                                }
                            }
                        }
                        append("\nریسک: فقط فاصلهٔ قیمتی و R ناخالص از سطوح تصویری قابل نمایش است؛ اسپرد، لغزش، کمیسیون، سوآپ، مشخصات قرارداد و حجم معامله از تصویر معلوم نیستند.")
                        append("\n\nاین گزارش آزمایشی است. استخراج OHLC و کالیبراسیون محور از نمودار واقعی مستقل اعتبارسنجی نشده‌اند؛ AnalysisGate عمداً بسته می‌ماند و هیچ سیگنال قابل معامله صادر نمی‌شود.")
                    }
                    AlertDialog.Builder(this)
                        .setTitle("پیش‌نمایش یکپارچهٔ XAUUSD")
                        .setMessage(message)
                        .setPositiveButton("باشه", null)
                        .show()
                }.onFailure { error ->
                    AlertDialog.Builder(this)
                        .setTitle("پیش‌نمایش متوقف شد")
                        .setMessage(error.message ?: "استخراج کاندیداها ناموفق بود.")
                        .setPositiveButton("باشه", null)
                        .show()
                }
            }
        }, "candidate-multi-timeframe-analysis").start()
    }
    /** Must be called from a worker thread; all screenshot/OCR provenance remains hash-bound. */
    private fun extractCandidateForPreview(
        record: ChartImageRecord,
        assessment: ChartTextAssessment
    ): ScreenshotExtractionCandidate {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Candidate extraction must run off the Android main thread."
        }
        val plotBounds = automaticPlotBounds(record, assessment)
            ?: error("محدودهٔ نمودار ${record.timeframe.name} از OCR دقیق تصویر قابل استخراج نیست؛ انتخاب دستی لازم است.")
        val timeSettings = effectiveTimeAxisSettings(record)
            ?: error("منطقهٔ زمانی و مبنای زمان ${record.timeframe.name} تنظیم نشده است.")
        require(assessment.accepted && assessment.sourceImageSha256.equals(record.sha256, ignoreCase = true)) {
            "OCR تصویر ${record.timeframe.name} با هش همین تصویر تطبیق ندارد."
        }
        require(store.verifyIntegrity(record) &&
            store.records()[record.timeframe]?.sha256 == record.sha256
        ) { "هش تصویر ${record.timeframe.name} معتبر نیست یا تصویر جایگزین شده است." }

        val axisResidualLimits = ScreenshotPlotBoundsEstimator.calibrationResidualLimits(assessment)
            .getOrThrow()
        val duration = when (record.timeframe) {
            Timeframe.M5 -> 5L * 60_000L
            Timeframe.M15 -> 15L * 60_000L
            Timeframe.H1 -> 60L * 60_000L
            Timeframe.H4 -> 4L * 60L * 60_000L
            Timeframe.D1 -> 24L * 60L * 60_000L
        }
        val crop = ScreenshotExtractionPipeline.decodePlotCrop(
            store.imageFile(record), record, plotBounds
        ).getOrThrow()
        val candidate = try {
            ScreenshotExtractionPipeline.extract(
                bitmap = crop,
                record = record,
                ocr = assessment,
                config = ScreenshotExtractionConfig(
                    timeframe = record.timeframe,
                    plotBounds = plotBounds,
                    colorProfile = store.colorProfile(record),
                    timeframeDurationMillis = duration,
                    zoneId = ZoneId.of(timeSettings.zoneId),
                    timestampConvention = timeSettings.timestampConvention,
                    // Permissive diagnostic ceiling only; not a calibrated accuracy threshold.
                    maximumPriceResidualPixels = axisResidualLimits.priceAxisPixels,
                    maximumTimeResidualPixels = axisResidualLimits.timeAxisPixels
                )
            ).getOrThrow()
        } finally {
            crop.recycle()
        }
        require(store.records()[record.timeframe]?.sha256 == record.sha256) {
            "تصویر ${record.timeframe.name} حین استخراج تغییر کرده است."
        }
        return candidate
    }

    private fun directionLabel(direction: Direction): String = when (direction) {
        Direction.BULLISH -> "صعودی"
        Direction.BEARISH -> "نزولی"
        Direction.NEUTRAL -> "خنثی"
    }

    private fun automaticRecognitionReport(
        candidates: Map<String, ScreenshotExtractionCandidate>,
        structures: Map<String, com.moji.xauusd.market.TimeframeStructure>
    ): String = buildString {
        val eventOrder = listOf(
            com.moji.xauusd.market.EventType.SWING_HIGH,
            com.moji.xauusd.market.EventType.SWING_LOW,
            com.moji.xauusd.market.EventType.BOS,
            com.moji.xauusd.market.EventType.CHOCH,
            com.moji.xauusd.market.EventType.LIQUIDITY_SWEEP,
            com.moji.xauusd.market.EventType.FVG,
            com.moji.xauusd.market.EventType.DISPLACEMENT,
            com.moji.xauusd.market.EventType.ORDER_BLOCK_CANDIDATE
        )
        candidates.toSortedMap().forEach { (timeframe, candidate) ->
            val segment = candidate.segments.lastOrNull()
            val analysedCandles = if (segment == null || segment.firstIndex >= segment.lastIndex) {
                emptyList()
            } else {
                // The exact latest contiguous, closed-bar slice consumed by MTF analysis.
                candidate.candles.subList(segment.firstIndex, segment.lastIndex)
            }
            val analysedGeometry = if (segment == null || segment.firstIndex >= segment.lastIndex) {
                emptyList()
            } else {
                candidate.candlePixelBounds.subList(segment.firstIndex, segment.lastIndex)
            }
            val bullish = analysedCandles.count { it.close > it.open }
            val bearish = analysedCandles.count { it.close < it.open }
            val neutral = analysedCandles.size - bullish - bearish
            append("$timeframe · کندل کامل استخراج‌شده: ${candidate.detectedCandleCount}")
            append(" · ناقصِ لبه: ${candidate.incompleteCandleCount}")
            append(" · بخش پیوستهٔ بررسی‌شده: ${analysedCandles.size} کندل بسته")
            append(" (صعودی ${bullish}، نزولی ${bearish}، خنثی ${neutral})\n")

            val timeFormatter = java.time.format.DateTimeFormatter
                .ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT)
                .withZone(ZoneId.of(candidate.timeAxisZoneId))
            analysedCandles.takeLast(3).forEachIndexed { index, candle ->
                val geometryIndex = analysedCandles.size - minOf(3, analysedCandles.size) + index
                val bounds = analysedGeometry.getOrNull(geometryIndex)
                append("  OHLC ${timeFormatter.format(java.time.Instant.ofEpochMilli(candle.epochMillis))}")
                append(": O ${"%.2f".format(Locale.ROOT, candle.open)}")
                append(" / H ${"%.2f".format(Locale.ROOT, candle.high)}")
                append(" / L ${"%.2f".format(Locale.ROOT, candle.low)}")
                append(" / C ${"%.2f".format(Locale.ROOT, candle.close)}")
                bounds?.let {
                    append(" · پیکسل x:${it.left}-${it.right}, y:${it.highY}-${it.lowY}")
                }
                append("\n")
            }

            val structure = structures[timeframe]
            if (structure == null) {
                append("  ساختار بازار: از دادهٔ این تایم‌فریم محاسبه نشد.\n")
            } else {
                eventOrder.forEach { type ->
                    val events = structure.events.filter { it.type == type }
                    if (events.isNotEmpty()) {
                        val latest = events.maxByOrNull { it.confirmedAtIndex }
                        append("  ${marketEventLabel(type)}: ${events.size} مورد")
                        latest?.let { event ->
                            val detail = if (
                                type == com.moji.xauusd.market.EventType.FVG ||
                                type == com.moji.xauusd.market.EventType.ORDER_BLOCK_CANDIDATE
                            ) {
                                "${"%.2f".format(Locale.ROOT, event.lowerBound)} تا ${"%.2f".format(Locale.ROOT, event.upperBound)}"
                            } else {
                                "%.2f".format(Locale.ROOT, event.price)
                            }
                            append("؛ آخرین محدوده/سطح: $detail")
                            analysedCandles.getOrNull(event.confirmedAtIndex)?.let { confirmed ->
                                append(" · ${timeFormatter.format(java.time.Instant.ofEpochMilli(confirmed.epochMillis))}")
                            }
                        }
                        append("\n")
                    }
                }
                if (structure.events.isEmpty()) append("  ساختار بازار: رویداد تأییدشده‌ای در بخش بستهٔ تصویر دیده نشد.\n")
            }
            if (candidate.timeGaps.isNotEmpty()) {
                append("  وقفهٔ زمانیِ بدون طبقه‌بندی: ${candidate.timeGaps.size}؛ هیچ کندلی بین وقفه‌ها ساخته نشد.\n")
            }
        }
        append("زمان‌ها از برچسب‌های خود تصویر خوانده شده‌اند؛ UTC پیش‌فرض فقط مبنای خنثی نگهداری زمان‌نمایش است. موارد FVG و اوردربلاک با عنوان کاندیدا گزارش می‌شوند.\n")
        append("این‌ها تشخیص‌های استخراج‌شده از تصویرند، نه برچسب‌های مرجع مستقل؛ تا اعتبارسنجی تصویری، همگی کاندیدا هستند.")
    }

    private fun marketEventLabel(type: com.moji.xauusd.market.EventType): String = when (type) {
        com.moji.xauusd.market.EventType.SWING_HIGH -> "سقف نوسانی"
        com.moji.xauusd.market.EventType.SWING_LOW -> "کف نوسانی"
        com.moji.xauusd.market.EventType.BOS -> "شکست ساختار (BOS)"
        com.moji.xauusd.market.EventType.CHOCH -> "تغییر کاراکتر (CHOCH)"
        com.moji.xauusd.market.EventType.LIQUIDITY_SWEEP -> "جمع‌آوری نقدینگی"
        com.moji.xauusd.market.EventType.FVG -> "کاندیدای FVG"
        com.moji.xauusd.market.EventType.DISPLACEMENT -> "حرکت شارپ"
        com.moji.xauusd.market.EventType.ORDER_BLOCK_CANDIDATE -> "کاندیدای اوردربلاک"
    }

    private fun scenarioCaseText(
        title: String,
        scenario: com.moji.xauusd.market.ScenarioCase
    ): String = buildString {
        append("$title · قدرت شواهد: ${"%.1f".format(Locale.ROOT, scenario.strengthPercent)}٪")
        append("\nفعال‌سازی: ${scenario.activationLevel?.let { "%.2f".format(Locale.ROOT, it) } ?: "نامشخص"}")
        append("\nابطال: ${scenario.invalidationLevel?.let { "%.2f".format(Locale.ROOT, it) } ?: "نامشخص"}")
        append("\nشرط فعال‌سازی: ${scenario.activationCondition}")
        append("\nشرط ابطال: ${scenario.invalidationCondition}")
        if (scenario.targetCandidates.isNotEmpty()) {
            append("\nاهداف قابل‌مشاهده: ${scenario.targetCandidates.joinToString { "%.2f".format(Locale.ROOT, it) }}")
        } else {
            append("\nهدف معتبر از سطوح قابل‌مشاهده پیدا نشد.")
        }
        val entry = scenario.activationLevel
        val stop = scenario.invalidationLevel
        if (entry != null && stop != null) {
            val sign = if (scenario.direction == Direction.BULLISH) 1.0 else -1.0
            val riskDistance = sign * (entry - stop)
            if (riskDistance > 0.0) {
                val ratios = scenario.targetCandidates.mapNotNull { target ->
                    val reward = sign * (target - entry)
                    if (reward > 0.0) "%.2fR".format(Locale.ROOT, reward / riskDistance) else null
                }
                append("\nریسک قیمتی: ${"%.2f".format(Locale.ROOT, riskDistance)} · R ناخالص اهداف: ${ratios.ifEmpty { listOf("قابل محاسبه نیست") }.joinToString()}")
            } else {
                append("\nنسبت ریسک به پاداش قابل محاسبه نیست؛ سمت حد ابطال معتبر نیست.")
            }
        } else {
            append("\nR قابل محاسبه نیست؛ سطح فعال‌سازی یا ابطال در تصویر موجود نیست.")
        }
        if (scenario.evidence.isNotEmpty()) {
            append("\nشواهد: ${scenario.evidence.take(4).joinToString("؛ ")}")
        }
    }

    private fun showPlotSelector(record: ChartImageRecord) {
        if (store.records()[record.timeframe]?.sha256 != record.sha256) {
            Toast.makeText(this, "تصویر جایگزین شده است؛ انتخاب محدوده لغو شد.", Toast.LENGTH_LONG).show()
            return
        }
        Thread({
            val decoded = runCatching { decodeVerifiedPreview(record, 1400, 900) }
            runOnUiThread {
                if (isFinishing || isDestroyed ||
                    store.records()[record.timeframe]?.sha256 != record.sha256
                ) {
                    decoded.getOrNull()?.recycle()
                    return@runOnUiThread
                }
                val preview = decoded.getOrElse {
                    Toast.makeText(this, it.message ?: "پیش‌نمایش تصویر قابل‌خواندن نیست.", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                showPlotSelector(record, preview)
            }
        }, "plot-selector-preview").start()
    }

    private fun showPlotSelector(record: ChartImageRecord, preview: android.graphics.Bitmap) {
        val proposal = ocrResults[record.timeframe]
            ?.takeIf { it.accepted && it.sourceImageSha256.equals(record.sha256, ignoreCase = true) }
            ?.let { ScreenshotPlotBoundsEstimator.estimate(it).getOrNull() }
        val selector = PlotAreaSelectionView(
            this, preview, record.widthPx, record.heightPx, proposal?.bounds
        ).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(-1, dp(420))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("محدودهٔ نمودار ${record.timeframe.name}")
            .setMessage(
                if (proposal != null) {
                    "کادر پیشنهادی از جعبه‌های دقیق OCR و فاصلهٔ برچسب‌های محور ساخته شده است. آن را با تصویر تطبیق بده و در صورت نیاز اصلاح کن؛ بدون تأیید تو ذخیره نمی‌شود."
                } else {
                    "فقط ناحیهٔ کندل‌ها را انتخاب کن؛ محور قیمت، زمان، عنوان و پنل‌های کناری را وارد محدوده نکن."
                }
            )
            .setView(selector)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("ذخیره محدوده", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val selected = selector.selectedBounds()
                if (selected == null) {
                    Toast.makeText(this, "محدوده نامعتبر است؛ یک ناحیهٔ بزرگ‌تر انتخاب کن.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                runCatching { store.savePlotBounds(record, selected) }
                    .onSuccess {
                        Toast.makeText(this, "محدودهٔ نمودار برای همین تصویر ذخیره شد.", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        render()
                    }
                    .onFailure {
                        Toast.makeText(this, it.message ?: "ذخیره محدوده ناموفق بود.", Toast.LENGTH_LONG).show()
                    }
            }
        }
        dialog.setOnDismissListener { if (!preview.isRecycled) preview.recycle() }
        dialog.show()
    }

    private fun showColorProfileSelector(record: ChartImageRecord) {
        if (store.records()[record.timeframe]?.sha256 != record.sha256) {
            Toast.makeText(this, "تصویر جایگزین شده است؛ نمونه‌برداری رنگ لغو شد.", Toast.LENGTH_LONG).show()
            return
        }
        Thread({
            val decoded = runCatching { decodeVerifiedPreview(record, 1400, 900) }
            runOnUiThread {
                if (isFinishing || isDestroyed ||
                    store.records()[record.timeframe]?.sha256 != record.sha256
                ) {
                    decoded.getOrNull()?.recycle()
                    return@runOnUiThread
                }
                val preview = decoded.getOrElse {
                    Toast.makeText(this, it.message ?: "پیش‌نمایش تصویر قابل‌خواندن نیست.", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                showColorProfileSelector(record, preview)
            }
        }, "color-selector-preview").start()
    }

    private fun showColorProfileSelector(record: ChartImageRecord, preview: android.graphics.Bitmap) {
        val file = store.imageFile(record)
        val selector = CandleColorSampleView(this, preview, record.widthPx, record.heightPx).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(360))
        }
        var bullishRgb: Int? = null
        var bearishRgb: Int? = null
        val status = text("روی مرکز بدنهٔ یک کندل صعودی یا نزولی بزن، سپس نوع آن را ثبت کن.", 13, Color.DKGRAY, top = 6)
        val bullishButton = Button(this).apply {
            text = "ثبت رنگ کندل صعودی"
            isAllCaps = false
        }
        val bearishButton = Button(this).apply {
            text = "ثبت رنگ کندل نزولی"
            isAllCaps = false
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bullishButton, layoutParams())
            addView(bearishButton, layoutParams(top = 4))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            addView(selector)
            addView(status)
            addView(controls)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("نمونه‌برداری رنگ کندل ${record.timeframe.name}")
            .setMessage("از هر رنگ، وسط بدنهٔ یک کندل واضح را انتخاب کن. رنگ از پیکسل اصلی تصویر خوانده می‌شود.")
            .setView(panel)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("ذخیره پروفایل", null)
            .create()
        dialog.setOnShowListener {
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            save.isEnabled = false
            fun updateStatus() {
                status.text = buildString {
                    append("صعودی: ")
                    append(bullishRgb?.let { "#%06X".format(it) } ?: "ثبت نشده")
                    append("  |  نزولی: ")
                    append(bearishRgb?.let { "#%06X".format(it) } ?: "ثبت نشده")
                }
                save.isEnabled = bullishRgb != null && bearishRgb != null && bullishRgb != bearishRgb
            }
            bullishButton.setOnClickListener {
                val point = selector.selectedSourcePoint()
                if (point == null) {
                    Toast.makeText(this, "ابتدا روی بدنهٔ یک کندل صعودی بزن.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                bullishButton.isEnabled = false
                sampleSourceRgbAsync(file.absolutePath, point.x, point.y) { rgb ->
                    bullishButton.isEnabled = true
                    if (!dialog.isShowing) return@sampleSourceRgbAsync
                    if (rgb == null) {
                        Toast.makeText(this, "خواندن رنگ پیکسل تصویر ناموفق بود.", Toast.LENGTH_SHORT).show()
                        return@sampleSourceRgbAsync
                    }
                    bullishRgb = rgb
                    updateStatus()
                }
            }
            bearishButton.setOnClickListener {
                val point = selector.selectedSourcePoint()
                if (point == null) {
                    Toast.makeText(this, "ابتدا روی بدنهٔ یک کندل نزولی بزن.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                bearishButton.isEnabled = false
                sampleSourceRgbAsync(file.absolutePath, point.x, point.y) { rgb ->
                    bearishButton.isEnabled = true
                    if (!dialog.isShowing) return@sampleSourceRgbAsync
                    if (rgb == null) {
                        Toast.makeText(this, "خواندن رنگ پیکسل تصویر ناموفق بود.", Toast.LENGTH_SHORT).show()
                        return@sampleSourceRgbAsync
                    }
                    bearishRgb = rgb
                    updateStatus()
                }
            }
            save.setOnClickListener {
                val up = bullishRgb
                val down = bearishRgb
                if (up == null || down == null || up == down) {
                    Toast.makeText(this, "دو رنگ متفاوت برای کندل‌های صعودی و نزولی لازم است.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val profile = CandlePixelColorProfile(
                    mapOf(up to CandlePixelDirection.BULLISH, down to CandlePixelDirection.BEARISH)
                )
                runCatching { store.saveColorProfile(record, profile) }
                    .onSuccess {
                        dialog.dismiss()
                        Toast.makeText(this, "پروفایل رنگ برای همین تصویر ذخیره شد.", Toast.LENGTH_SHORT).show()
                        render()
                    }
                    .onFailure {
                        Toast.makeText(this, it.message ?: "ذخیره پروفایل ناموفق بود.", Toast.LENGTH_LONG).show()
                    }
            }
        }
        dialog.setOnDismissListener { if (!preview.isRecycled) preview.recycle() }
        dialog.show()
    }

    private fun showTimeAxisSettings(record: ChartImageRecord) {
        if (store.records()[record.timeframe]?.sha256 != record.sha256) {
            Toast.makeText(this, "تصویر جایگزین شده است؛ تنظیم زمان لغو شد.", Toast.LENGTH_LONG).show()
            return
        }
        Thread({
            val valid = store.verifyIntegrity(record) &&
                store.records()[record.timeframe]?.sha256 == record.sha256
            runOnUiThread {
                if (isFinishing || isDestroyed ||
                    store.records()[record.timeframe]?.sha256 != record.sha256
                ) return@runOnUiThread
                if (!valid) {
                    Toast.makeText(this, "هش تصویر معتبر نیست یا تصویر جایگزین شده است؛ تنظیم زمان ذخیره نشد.", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                showTimeAxisSettingsVerified(record)
            }
        }, "time-axis-integrity").start()
    }

    private fun showTimeAxisSettingsVerified(record: ChartImageRecord) {
        val saved = effectiveTimeAxisSettings(record)
        val zones = listOf("انتخاب منطقهٔ زمانی نمودار…") + ZoneId.getAvailableZoneIds().sorted()
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                zones
            )
            val savedIndex = saved?.let { zones.indexOf(it.zoneId) } ?: -1
            setSelection(savedIndex.takeIf { it > 0 } ?: 0)
        }
        val barOpen = RadioButton(this).apply {
            id = View.generateViewId()
            text = "زمان برچسب محور = زمان بازشدن کندل"
        }
        val barClose = RadioButton(this).apply {
            id = View.generateViewId()
            text = "زمان برچسب محور = زمان بسته‌شدن کندل"
        }
        val conventionGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            addView(barOpen)
            addView(barClose)
            when (saved?.timestampConvention) {
                ScreenshotTimestampConvention.BAR_OPEN -> check(barOpen.id)
                ScreenshotTimestampConvention.BAR_CLOSE -> check(barClose.id)
                null -> clearCheck()
            }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            addView(text("منطقهٔ زمانی‌ای را انتخاب کن که خودِ نمودار با آن نمایش داده شده است؛ منطقهٔ زمانی گوشی لزوماً همان نیست.", 13, Color.DKGRAY))
            addView(spinner, layoutParams(top = 8))
            addView(text("مبنای timestamp برچسب‌های محور افقی:", 13, Color.DKGRAY, top = 12))
            addView(conventionGroup)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("تنظیم محور زمان ${record.timeframe.name}")
            .setView(panel)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("ذخیره", null)
            .create()
        dialog.setOnShowListener {
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            save.isEnabled = false
            fun refreshEnabled() {
                save.isEnabled = spinner.selectedItemPosition > 0 &&
                    conventionGroup.checkedRadioButtonId != View.NO_ID
            }
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) =
                    refreshEnabled()
                override fun onNothingSelected(parent: AdapterView<*>?) = refreshEnabled()
            }
            conventionGroup.setOnCheckedChangeListener { _, _ -> refreshEnabled() }
            refreshEnabled()
            save.setOnClickListener {
                val zone = zones.getOrNull(spinner.selectedItemPosition)
                    ?.takeIf { spinner.selectedItemPosition > 0 } ?: return@setOnClickListener
                val convention = when (conventionGroup.checkedRadioButtonId) {
                    barOpen.id -> ScreenshotTimestampConvention.BAR_OPEN
                    barClose.id -> ScreenshotTimestampConvention.BAR_CLOSE
                    else -> return@setOnClickListener
                }
                val settings = ScreenshotTimeAxisSettings(zone, convention)
                save.isEnabled = false
                Thread({
                    val valid = store.verifyIntegrity(record) &&
                        store.records()[record.timeframe]?.sha256 == record.sha256
                    val savedResult = if (valid) {
                        runCatching { store.saveTimeAxisSettings(record, settings) }
                    } else null
                    runOnUiThread {
                        if (!dialog.isShowing || isFinishing || isDestroyed) return@runOnUiThread
                        if (!valid) {
                            Toast.makeText(this, "تصویر از زمان بازشدن پنجره تغییر کرده است؛ تنظیمات ذخیره نشد.", Toast.LENGTH_LONG).show()
                            dialog.dismiss()
                            return@runOnUiThread
                        }
                        savedResult!!.onSuccess {
                            dialog.dismiss()
                            Toast.makeText(this, "تنظیمات زمان برای همین تصویر ذخیره شد.", Toast.LENGTH_SHORT).show()
                            render()
                        }.onFailure {
                            save.isEnabled = true
                            Toast.makeText(this, it.message ?: "ذخیره تنظیمات زمان ناموفق بود.", Toast.LENGTH_LONG).show()
                        }
                    }
                }, "time-axis-save").start()
            }
        }
        dialog.show()
    }

    /** Decode a bounded image preview only from the exact, integrity-checked screenshot. */
    private fun decodeVerifiedPreview(
        record: ChartImageRecord,
        requestedWidth: Int,
        requestedHeight: Int
    ): android.graphics.Bitmap {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Screenshot preview decoding must run off the Android main thread."
        }
        require(store.verifyIntegrity(record)) {
            "Stored screenshot failed its SHA-256 integrity check."
        }
        val file = store.imageFile(record)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth == record.widthPx && bounds.outHeight == record.heightPx) {
            "Screenshot dimensions differ from its stored intake record."
        }
        val sample = calculateInSampleSize(
            bounds.outWidth, bounds.outHeight, requestedWidth, requestedHeight
        )
        val preview = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: error("Screenshot preview decoding failed.")
        if (!store.verifyIntegrity(record) ||
            store.records()[record.timeframe]?.sha256 != record.sha256
        ) {
            preview.recycle()
            error("Screenshot changed while its preview was being decoded.")
        }
        return preview
    }

    private fun sampleSourceRgbAsync(
        path: String,
        x: Int,
        y: Int,
        callback: (Int?) -> Unit
    ) {
        Thread({
            val rgb = sampleSourceRgb(path, x, y)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) callback(rgb)
            }
        }, "chart-candle-color-sample").start()
    }

    private fun sampleSourceRgb(path: String, x: Int, y: Int): Int? = runCatching {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Candle pixel sampling must run off the Android main thread."
        }
        val decoder = BitmapRegionDecoder.newInstance(path, false)
            ?: error("ساخت decoder تصویر ناموفق بود.")
        try {
            val sample = decoder.decodeRegion(
                Rect(x, y, x + 1, y + 1),
                BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888 }
            ) ?: error("خواندن پیکسل تصویر ناموفق بود.")
            try {
                val color = sample.getPixel(0, 0)
                require(android.graphics.Color.alpha(color) >= 200) { "Pixel is transparent." }
                color and 0x00FFFFFF
            } finally {
                sample.recycle()
            }
        } finally {
            decoder.recycle()
        }
    }.getOrNull()

    private fun calculateInSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int =
        BitmapPreviewSampling.calculate(width, height, reqWidth, reqHeight)

    private fun sectionTitle(value: String, top: Int = 0) = text(value, 18, Color.rgb(24, 39, 58), true, top)

    private fun text(value: String, size: Int, color: Int, bold: Boolean = false, top: Int = 0): TextView =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            gravity = Gravity.RIGHT
            textDirection = View.TEXT_DIRECTION_RTL
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(top), 0, 0)
        }

    private fun layoutParams(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = dp(top)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
