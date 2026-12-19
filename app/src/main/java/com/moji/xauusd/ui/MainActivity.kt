package com.moji.xauusd.ui

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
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
import com.moji.xauusd.image.ChartTextAssessment
import com.moji.xauusd.market.BiquoteMarketDataClient
import com.moji.xauusd.market.MarketFeedSnapshot
import com.moji.xauusd.market.TechnicalFeatureEngine
import com.moji.xauusd.market.TemporalAnalysisConfig
import com.moji.xauusd.market.TemporalAnalysisEngine
import com.moji.xauusd.market.TemporalAnalysisResult
import com.moji.xauusd.market.MultiTimeframeEngine
import com.moji.xauusd.storage.ChartSessionStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var store: ChartSessionStore
    private lateinit var content: LinearLayout
    private var pendingTimeframe: Timeframe? = null
    private val ocrResults = mutableMapOf<Timeframe, ChartTextAssessment>()
    private val marketClient by lazy { BiquoteMarketDataClient() }
    private var marketSnapshot: MarketFeedSnapshot? = null
    private var marketRefreshing = false
    private var referenceAnalysisText: String? = null

    private val imagePicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val timeframe = pendingTimeframe
        pendingTimeframe = null
        if (uri == null || timeframe == null) return@registerForActivityResult
        runCatching { store.saveImage(uri, timeframe) }
            .onSuccess { record ->
                ocrResults.keys.filter { key ->
                    key == record.timeframe ||
                        (record.timeframe != Timeframe.D1 && key != Timeframe.D1 && key.order > record.timeframe.order)
                }.toList().forEach(ocrResults::remove)
                Toast.makeText(this, "تصویر ${record.timeframe.name} ذخیره شد؛ بررسی نوشته‌های تصویر آغاز شد.", Toast.LENGTH_SHORT).show()
                render()
                inspectRecord(record)
            }
            .onFailure { error ->
                Toast.makeText(this, error.message ?: "ذخیره تصویر ناموفق بود.", Toast.LENGTH_LONG).show()
            }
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

    private fun analyzeReferenceData() {
        val snapshot = marketSnapshot
        if (snapshot == null || !snapshot.verified) return
        val multi = MultiTimeframeEngine.analyze(snapshot.candlesByTimeframe)
        if (!multi.valid) {
            referenceAnalysisText = multi.errors.joinToString("؛ ")
            render()
            return
        }
        val m5 = snapshot.candlesByTimeframe["M5"] ?: return
        val context = TechnicalFeatureEngine.analyze(m5)
        val temporalText = when (val temporal = TemporalAnalysisEngine.analyze(
            m5, TemporalAnalysisConfig.xauusdM5Reference()
        )) {
            is TemporalAnalysisResult.Valid -> {
                val time = temporal.snapshot
                val sessionText = time.sessions.joinToString("\n") { session ->
                    val meanRange = session.meanRangePercent?.let {
                        String.format(Locale.ROOT, "%.3f%%", it)
                    } ?: "ناموجود"
                    val medianRange = session.medianRangePercent?.let {
                        String.format(Locale.ROOT, "%.3f%%", it)
                    } ?: "ناموجود"
                    val opening = session.openingRanges.lastOrNull()?.let {
                        if (it.complete) "بازه آغازین کامل: کف ${it.low} · سقف ${it.high} · دامنه ${it.range}"
                        else "بازه آغازین ناقص: ${it.observedBars} از ${it.expectedBars} کندل"
                    } ?: "بازه آغازین در داده موجود نیست"
                    "${session.displayName}: ${session.barCount} کندل در ${session.tradingDays} روز؛ " +
                        "میانگین دامنه ${meanRange}؛ میانه دامنه ${medianRange}؛ ${opening}"
                }.ifBlank { "در نمونه فعلی داده‌ای از پنجره‌های مرجع نشست‌ها وجود ندارد." }

                val qualifiedHours = time.hourOfDay
                    .filter { it.sufficientlySampled }
                    .sortedByDescending { it.medianRangePercent }
                    .take(3)
                val qualifiedWeekdays = time.dayOfWeek
                    .filter { it.sufficientlySampled }
                    .sortedByDescending { it.medianRangePercent }
                    .take(3)
                val hourText = if (qualifiedHours.isEmpty()) {
                    "پروفایل ساعت روز: سابقه و روزهای مستقل کافی نیست."
                } else {
                    "ساعت‌های دارای نمونه کافی بر اساس میانه دامنه: " +
                        qualifiedHours.joinToString("، ") {
                            "${it.bucket} (${String.format(Locale.ROOT, "%.3f%%", it.medianRangePercent)})"
                        }
                }
                val weekdayText = if (qualifiedWeekdays.isEmpty()) {
                    "پروفایل روز هفته: سابقه و روزهای مستقل کافی نیست."
                } else {
                    "روزهای دارای نمونه کافی بر اساس میانه دامنه: " +
                        qualifiedWeekdays.joinToString("، ") {
                            "${it.bucket} (${String.format(Locale.ROOT, "%.3f%%", it.medianRangePercent)})"
                        }
                }
                "تحلیل زمانی · منطقه زمانی ${time.bucketZone} · ${time.barCount} کندل M5\n" +
                    "گپ‌ها: ${time.cadence.gaps} · تعداد کندل‌های مفقودِ تخمینی: ${time.cadence.estimatedMissingBars} · " +
                    "فاصله‌های نامنظم: ${time.cadence.irregularIntervals}\n" +
                    "$hourText\n$weekdayText\n$sessionText\n" +
                    "این آمار توصیفی و مربوط به فید مرجع است؛ پیش‌بینی یا سیگنال ورود نیست."
            }
            is TemporalAnalysisResult.Rejected ->
                "تحلیل زمانی در دسترس نیست: ${temporal.reasons.joinToString("؛ ")}"
        }
        val counts = context.structure.events.groupingBy { it.type }.eachCount()
        referenceAnalysisText = listOf(
            "جهت ساختار M5: ${context.structure.direction}",
            "زمینهٔ تایم‌فریم‌های بالاتر: ${multi.higherTimeframeBias} · جهت M5: ${multi.m5Direction}",
            "ATR(14): ${context.atr ?: "ناموجود"} · نسبت نوسان: ${context.volatilityRatio ?: "ناموجود"}",
            "بازده مومنتوم ۱۰ کندلی: ${context.momentumReturn ?: "ناموجود"} · Efficiency: ${context.efficiencyRatio ?: "ناموجود"}",
            "سشن: ${context.session} · الگوهای Price Action: ${context.priceAction.joinToString()}",
            temporalText,
            "رویدادهای ساختار: " + counts.entries.joinToString("، ") { "${it.key}: ${it.value}" },
            "حجم: ${context.volume.note}",
            "خبر USD: ${snapshot.newsFilter?.status ?: "UNKNOWN"}",
            "این فقط زمینهٔ فید مرجع Biquote است؛ OHLC از تصاویر استخراج و با نمودار تطبیق نشده و هیچ سیگنال خرید/فروش یا احتمال موفقیتی نیست."
        ).joinToString("\n")
        render()
    }

    private fun refreshMarketFeed() {
        if (marketRefreshing) return
        referenceAnalysisText = null
        marketRefreshing = true
        render()
        marketClient.fetchSnapshot { snapshot ->
            runOnUiThread {
                marketSnapshot = snapshot
                marketRefreshing = false
                render()
            }
        }
    }

    private fun inspectRecord(record: ChartImageRecord) {
        Thread({
            val integrityValid = store.verifyIntegrity(record)
            runOnUiThread {
                if (store.records()[record.timeframe]?.sha256 != record.sha256) return@runOnUiThread
                if (!integrityValid) {
                    ocrResults[record.timeframe] = ChartTextAssessment(
                        "", null, null, emptyList(), emptyList(), false,
                        listOf("یکپارچگی فایل تصویر با SHA-256 ثبت‌شده مطابقت ندارد؛ تصویر دوباره بارگذاری شود.")
                    )
                    render()
                    return@runOnUiThread
                }
                ChartOcrInspector.inspect(this, store.imageFile(record)) { result ->
                    // Ignore asynchronous OCR results for images that were replaced or removed.
                    if (store.records()[record.timeframe]?.sha256 != record.sha256) return@inspect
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
        }, "chart-image-integrity").start()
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
        content.addView(text("تصاویر را به ترتیب D1 (اختیاری)، H4، H1، M15 و در آخر M5 اضافه کن. نوشتهٔ «بازار بسته است» روی تصویر نادیده گرفته می‌شود.", 14, Color.DKGRAY, top = 14))

        val caution = text(
            "نسخه توسعه ۰٫۲٫۰: دریافت تصویر، کنترل ترتیب و OCR اولیهٔ نوشته‌های نمودار فعال است؛ استخراج OHLC از پیکسل کندل‌ها و تطبیق عددی با فید مستقل هنوز پیاده‌سازی و اعتبارسنجی نشده است. بنابراین این نسخه سیگنال خرید/فروش یا درصد موفقیت صادر نمی‌کند.",
            14, Color.rgb(125, 73, 16), top = 14
        ).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(Color.rgb(255, 242, 220))
        }
        content.addView(caution)

        Timeframe.entries.forEach { timeframe ->
            content.addView(timeframeCard(timeframe, records[timeframe], records))
        }

        content.addView(sectionTitle("فید مستقل XAUUSD", top = 20))
        val snapshot = marketSnapshot
        val quote = snapshot?.quote
        val feedText = when {
            marketRefreshing -> "در حال دریافت قیمت و کندل‌های مرجع…"
            snapshot == null -> "هنوز فید بازار دریافت نشده است."
            quote != null -> "فید مرجع Biquote است؛ لزوماً با بروکر نمودار شما یکی نیست و کندل‌ها ممکن است از چند منبع بالادستی تجمیع شده باشند.\nمنبع quote: ${quote.source} · Bid: ${quote.bid} · Ask: ${quote.ask} · Spread: ${quote.spread} · سن قیمت: ${quote.quoteAgeSeconds} ثانیه · وضعیت: ${quote.marketState}\nتاریخچهٔ کندل‌های فید مرجع (مستقل از تعداد کندل‌های قابل‌مشاهدهٔ عکس): " + snapshot.candlesByTimeframe.map { "${it.key}: ${it.value.size}" }.joinToString(" | ") + "\nتقویم USD: " + (snapshot.newsFilter?.status?.name ?: "UNKNOWN") + (snapshot.newsFilter?.reasons?.joinToString("؛ ") ?: "تقویم دریافت نشده") + if (snapshot.verified) "\nساختار پاسخ فید معتبر است؛ تطبیق با تصویر هنوز انجام نشده." else "\n" + snapshot.errors.joinToString("؛ ")
            else -> snapshot.errors.joinToString("؛ ").ifBlank { "فید بازار فعلاً در دسترس نیست." }
        }
        content.addView(text(feedText, 12, if (snapshot?.verified == true) Color.rgb(40, 100, 65) else Color.rgb(125, 73, 16), top = 6))
        content.addView(Button(this).apply {
            text = if (marketRefreshing) "در حال دریافت…" else "دریافت / تازه‌سازی داده بازار"
            isAllCaps = false
            isEnabled = !marketRefreshing
            setOnClickListener { refreshMarketFeed() }
        }, layoutParams(top = 8))
        content.addView(Button(this).apply {
            text = "تحلیل زمینه‌ای داده مرجع (بدون سیگنال)"
            isAllCaps = false
            isEnabled = snapshot?.verified == true && !marketRefreshing
            setOnClickListener { analyzeReferenceData() }
        }, layoutParams(top = 6))
        referenceAnalysisText?.let {
            content.addView(sectionTitle("نتیجهٔ زمینه‌ای فید مرجع", top = 10))
            content.addView(text(it, 12, Color.DKGRAY, top = 5))
        }

        val gate = AnalysisGate.evaluate(records)
        content.addView(sectionTitle("وضعیت تحلیل", top = 20))
        content.addView(text(
            if (gate.mayAnalyze) "آماده بررسی" else "فعلاً تحلیل معتبر صادر نمی‌شود",
            16, Color.rgb(147, 63, 26), true, top = 8
        ))
        val reason = when {
            gate.reasons.any { it.contains("تصویر") } -> "ابتدا تصاویر ضروری را کامل کن."
            else -> "تصاویر به‌تنهایی برای تحلیل قابل اتکا کافی نیستند؛ استخراج کندل و تطبیق با داده مستقل بازار هنوز فعال نیست."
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

        val resetButton = Button(this).apply {
            text = "پاک‌کردن تصاویر این پرونده"
            isAllCaps = false
            setOnClickListener {
                store.clearAll()
                ocrResults.clear()
                referenceAnalysisText = null
                Toast.makeText(this@MainActivity, "تصاویر پرونده پاک شد.", Toast.LENGTH_SHORT).show()
                render()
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
                val file = store.imageFile(record)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, 1000, 360)
                val bitmap = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                setImageBitmap(bitmap)
                maxHeight = dp(170)
            }
            card.addView(image, LinearLayout.LayoutParams(-1, dp(170)))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(card)
            setPadding(0, dp(6), 0, 0)
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
        var sample = 1
        if (height > reqHeight || width > reqWidth) {
            var halfHeight = height / 2
            var halfWidth = width / 2
            while (halfHeight / sample >= reqHeight && halfWidth / sample >= reqWidth) sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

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
