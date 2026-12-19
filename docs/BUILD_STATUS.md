# گزارش مستقل وضعیت ساخت — 2026-12-19

## وضعیت سورس
- مخزن: Mojtaba2880/GainzAlgo-Pro
- شاخهٔ اصلی: `main`
- نسخهٔ توسعه: 0.2.0 (versionCode 2)
- آخرین commit اصلی هنگام ثبت این گزارش: `52ce3a24bf83e8bc2604794f9563a3e7fe154ca6`
- آخرین commit کد Kotlin/Python روی main: `54825c1413a56d1b27d84b68552e1aa00dd42ac6`
- اصلاح fail-closed برای الزام جهت منتخب/هماهنگی جهت و کنترل سرریز timestamp در PR شمارهٔ 2 قرار دارد؛ هنوز در main ادغام نشده: https://github.com/Mojtaba2880/GainzAlgo-Pro/pull/2

## شواهد CI اندروید — main
- اجرای GitHub Actions: [run266](https://github.com/Mojtaba2880/GainzAlgo-Pro/actions/runs/50526181598)
- Unit tests: PASS
- Assemble debug APK: PASS
- Upload debug APK: PASS
- Android Emulator instrumentation smoke test (API 35): PASS
- کل workflow: completed / success.
- علت ناپایداری قبلی شبیه‌ساز، نداشتن مجوز KVM و fallback به CPU software emulation بود. workflow اکنون روی Ubuntu 24.04 دسترسی KVM را پیش از راه‌اندازی emulator تنظیم و بررسی می‌کند؛ در run266 کل آزمون emulator موفق شد.
- این آزمون، نصب/اجرای واقعی روی Galaxy M33 5G / Android 16 نیست.

## خروجی قابل تأیید CI — فقط نسخهٔ توسعه
- Artifact name: `xauusd-chart-analyst-debug`
- Artifact ID: `17325176280`
- اندازهٔ آرشیو ZIP: 23,146,596 bytes
- فایل داخل آرشیو: `app-debug.apk`
- اندازهٔ APK: 47,170,908 bytes
- SHA-256 APK: `5c4720e4b3f983537ece46e768beb8e48f27fda42ded25e6b6c6ea27c1d2839a`
- ZIP با موفقیت تست و استخراج شد؛ این تأیید فقط سلامت آرشیو و وجود فایل APK را ثابت می‌کند، نه نصب روی گوشی فیزیکی.
- این debug APK خروجی توسعه است و نسخهٔ نهایی قابل تحویل نیست.

## پژوهش تاریخی استراتژی — workflow 41
- نتیجهٔ بازتولیدپذیر: [Historical research run41](https://github.com/Mojtaba2880/GainzAlgo-Pro/actions/runs/50515828854)
- Artifact ID: `17320708632`; شامل Bid/Ask CSV، `research_report.json` و `trades.csv`.
- 283,676 کندل Bid و 283,676 کندل Ask؛ اولین کندل 2022-01-02 23:00 UTC و آخرین کندل 2025-12-31 21:55 UTC.
- Spread در close: mean 0.42947، median 0.380، p95 برابر 0.707.
- 88 معاملهٔ بسته، Expectancy کل -0.01136R، Profit Factor 0.98305، max drawdown برابر 11R؛ 9,785 مورد invalid/blocked.
- توسعهٔ 2022–2023: 47 معامله، Expectancy -0.10638R، PF 0.84848.
- اعتبارسنجی 2024: 23 معامله، Expectancy -0.08696R، PF 0.875.
- OOS 2025: 18 معامله، Expectancy +0.33333R، PF 1.60؛ نمونهٔ 18 معامله‌ای برای اثبات مزیت یا احتمال موفقیت کافی نیست.
- نتیجه همچنان `RESEARCH_ONLY_NOT_APPROVED_FOR_LIVE_SIGNALS` است. توسعه و اعتبارسنجی منفی‌اند و نتیجهٔ کل نیز اندکی منفی است.
- دادهٔ تاریخی Dukascopy، دادهٔ بروکر کاربر نیست؛ commission، slippage، swap، خبر تاریخی و قواعد اجرایی بروکر لحاظ نشده‌اند. 1,039 فاصلهٔ زمانی بیش از کندل پنج‌دقیقه‌ای وجود دارد که هنوز به تعطیلی برنامه‌ریزی‌شدهٔ بازار در برابر دادهٔ واقعاً مفقود تفکیک نشده‌اند.

## محدودیت‌های انتشار
- استخراج OHLC از پیکسل‌های کندل نمودار پیاده‌سازی نشده است؛ OCR فقط متن و برچسب‌های محورها را می‌خواند.
- Biquote فید مرجع است، نه فید بروکر کاربر؛ همسانی داده/قیمت و هزینه‌های اجرای بروکر تأیید نشده است.
- تعریف عددی و اعتبارسنجی‌شده برای حذف impulse ضعیف/رنج وجود ندارد.
- درصد برداشت جزئی در TP1 از راهنمای کاربر مشخص نشده و جعل نشده است.
- مطالعهٔ توان آماری، walk-forward کامل، کالیبراسیون مستقل احتمال و ارزیابی خارج از نمونهٔ مستقل تکمیل نشده‌اند.
- تمام ۱۷ روش تحلیلی هنوز به معیار عملیاتی کامل، آزمون جامع و اتصال نهایی به decision gate نرسیده‌اند.
- Decision gate باید تا فراهم‌شدن همهٔ شواهد موردنیاز fail-closed بماند؛ هیچ Buy/Sell/No Trade تولیدی یا احتمال موفقیت معتبر فعال نیست.

بنابراین پروژه هنوز ۱۰۰٪ تکمیل نشده است. APK این گزارش صرفاً artefact توسعه‌ای CI است و به‌عنوان فایل نصب نهایی تحویل داده نمی‌شود.
