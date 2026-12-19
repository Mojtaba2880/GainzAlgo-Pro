# اعتبارسنجی، بک‌تست و گزارش آماری

## دروازه‌های داده
- provider، نماد دقیق، نوع قیمت (bid/ask/mid)، timezone و timestamp اجباری‌اند.
- کندل ناقص، timestamp تکراری، gap غیرمنتظره، دادهٔ stale، جهش غیرعادی و mismatch بین providerها flag می‌شود.
- دادهٔ chart image تنها منبع قطعی قیمت نیست؛ اختلاف broker/provider باید ثبت شود.
- حجم Spot FX/CFD متمرکز نیست. منبع tick volume یا real volume باید دقیقاً معرفی شود.
- دادهٔ cached در حالت آفلاین با برچسب cache و آخرین زمان دریافت نمایش داده می‌شود و هرگز live نامیده نمی‌شود.

## اصول بک‌تست
- تصمیم فقط با اطلاعاتی مجاز است که در لحظهٔ همان تصمیم در دسترس بوده‌اند.
- کندل تأییدنشده و pivot آینده‌نگر نباید به گذشته نشت کند.
- repainting و lookahead bias ممنوع.
- spread، commission، swap، slippage، stop execution و latency در مدل هزینه وارد می‌شوند.
- تفکیک train / validation / out-of-sample و walk-forward زمانی لازم است.
- عملکرد باید جداگانه برحسب session، volatility regime و جهت بازار گزارش شود.
- گزارش شامل trades، win rate، expectancy (R)، profit factor، max drawdown، loss streak و uncertainty interval است.
- احتمال خروجی با calibration set مستقل ارزیابی می‌شود؛ Brier score و reliability curve باید گزارش شوند.
- هیچ threshold یا حداقل نمونه‌ای بدون مطالعهٔ توان آماری و مستندسازی انتخاب نمی‌شود.

## ممنوعیت‌های صریح
- درصد احتمال از شمارش سبک‌ها یا توافق رأی‌دهندگان ساخته نشود.
- تشخیص بصری pattern با احتمال موفقیت معامله یکی گرفته نشود.
- با فقدان دادهٔ معتبر، فقط عدم ورود/عدم برآورد صادر شود.
- این برنامه در این مرحله هیچ اتصال سفارش‌گذاری به حساب واقعی ندارد.
