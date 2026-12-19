# گزارش مستقل وضعیت ساخت — 2026-12-19

## وضعیت سورس
- مخزن: Mojtaba2880/GainzAlgo-Pro
- شاخهٔ اصلی: `main`
- نسخهٔ توسعه: 0.2.0 (versionCode 2)
- commit کد Kotlin/Python که در CI اندروید run254 بررسی شد: `47650f7497fbcc2efb749817a83fdcecb7acb52f`
- commit فعلی main هنگام ثبت گزارش: `0ae3c42e5112131bbc4aebc51ee487d6af3372ff`؛ تغییرات بعدی main صرفاً مستندات پژوهش run41 را به‌روزرسانی کرده‌اند و کد APK را تغییر نداده‌اند.
- اصلاح جداگانهٔ right-censoring و آزمون‌های رگرسیون در PR شمارهٔ 1 قرار دارد و هنوز بخشی از main نیست: https://github.com/Mojtaba2880/GainzAlgo-Pro/pull/1

## شواهد CI اندروید — main
- اجرای GitHub Actions: [run254](https://github.com/Mojtaba2880/GainzAlgo-Pro/actions/runs/50514818469)
- Unit tests: PASS
- Assemble debug APK: PASS
- Upload debug APK: PASS
- Android Emulator instrumentation smoke test (API 35): PASS
- کل workflow: completed / success.
- آزمون emulator یک بررسی راه‌اندازی و تعامل اولیه است؛ تست فیزیکی Galaxy M33 5G / Android 16 نیست.

## خروجی قابل تأیید CI — فقط نسخهٔ توسعه
- Artifact name: `xauusd-chart-analyst-debug`
- Artifact ID: `17320891127`
- اندازهٔ آرشیو ZIP: 23,148,753 bytes
- فایل داخل آرشیو: `app-debug.apk`
- اندازهٔ APK: 47,170,908 bytes
- SHA-256 APK: `53fad550ca0ef9ddb943ae594abb7a3d8e8e5b9f8ccddb6781038d4b677a1bbc`
- ZIP با موفقیت استخراج شد و APK از نظر وجود فایل و hash بررسی شد. این شواهد، نصب و اجرای موفق روی گوشی فیزیکی را اثبات نمی‌کند.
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
