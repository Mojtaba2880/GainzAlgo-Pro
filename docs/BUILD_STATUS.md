## اصلاحات PR6 — 2026-12-20
- PR شمارهٔ 6، شاخهٔ `feature/bitmap-candle-intake-bridge`، commit تأییدشدهٔ `810f58140a73296ee119240b105c57356f3b691c`.
- [Android CI run #507](https://github.com/Mojtaba2880/GainzAlgo-Pro/actions/runs/50656653360): کل workflow با نتیجهٔ success؛ Unit tests، Assemble debug APK، Upload debug APK و Android emulator smoke test با API 36 همگی PASS.
- Artifact شمارهٔ `17378253849` با نام `xauusd-chart-analyst-debug` و اندازهٔ آرشیو `23298887` بایت. این فقط خروجی debug است و release APK یا فایل نصب نهایی نیست.
- این CI تست فیزیکی Galaxy M33، اعتبارسنجی OHLC روی نمودار واقعی، اتصال تولیدی موتور سناریو یا آمادگی انتشار را ثابت نمی‌کند.

## Android CI run #511 — latest PR6 head
- PR: #6, branch `feature/bitmap-candle-intake-bridge`.
- Commit: `1cedb569477d951e888d8cfd690cbc1d54894242`.
- [Android CI run #511](https://github.com/Mojtaba2880/GainzAlgo-Pro/actions/runs/50657337285): completed with conclusion `success`; unit tests, debug APK assembly/upload, and API 36 emulator instrumentation/smoke test all passed.
- Artifact ID: `17378387317`; name: `xauusd-chart-analyst-debug`; ZIP size: `23298882` bytes; SHA-256 ZIP digest: `e317c53e86cd295741e2e102b80af83c5db6ba962658bf5cfa4c4d9f3b726c13`.
- The artifact is debug-only. This workflow does not validate real-chart OHLC accuracy, the production scenario pipeline, signed release output, or physical Galaxy M33 operation.

## Android CI run #513 — hue-safe color inference
- Commit: `e3a66223143e5d5c08a44c8b9ef751980ac2d168`.
- [Android CI run #513](https://github.com/Mojtaba2880/GainzAlgo-Pro/actions/runs/50657994330) completed successfully: unit tests, debug APK assembly/upload, and API 36 emulator instrumentation/smoke test all passed.
- Artifact ID: `17379281219`; `xauusd-chart-analyst-debug`; ZIP size 23,298,446 bytes; SHA-256 `5bca9b4a1f18c31084857f061ea01a56acde12704b5fbdefce530fad293ac832`.
- Automatic palette inference rejects yellow/orange and low-contrast annotations rather than assigning bearish/bullish direction. The artifact is debug-only.

## Android CI run #514 — strict calendar parsing
- Commit: `5b0f188212467e2a8978d3e91e814c50e74bb541`.
- [Android CI run #514](https://github.com/Mojtaba2880/GainzAlgo-Pro/actions/runs/50658572726) completed successfully: unit tests, debug APK assembly/upload, and API 36 emulator instrumentation/smoke test all passed.
- Artifact ID: `17379171656`; `xauusd-chart-analyst-debug`; ZIP size 23,298,414 bytes; SHA-256 `75d9e28e17e45f710e799b0d2b84e7cced0be350088e144b6b1ea3614a617f67`.
- Date-time anchors now use strict calendar parsing: impossible dates such as 31 February are rejected, and leap-day validity is tested. The artifact is debug-only, not a signed release APK.

## Android CI run #517 — clipped edge candidate handling
- Commit: `b0cfdcbc93eff971404ca8e390c960b63b1ff1d0`.
- [Android CI run #517](https://github.com/Mojtaba2880/GainzAlgo-Pro/actions/runs/50659749553) completed successfully: unit tests, debug APK assembly/upload, and API 36 emulator instrumentation/smoke test all passed.
- Artifact ID: `17379762325`; `xauusd-chart-analyst-debug`; ZIP size 23,297,875 bytes; SHA-256 `dcfc1b751c2b40a931f610eca1a4d145fd8b1acded0c12eb9ac76c32372bd9de`.
- The test set confirms four-edge candidate counting, incomplete-edge OHLC rejection, and rejection of an edge wick without a visible body. The artifact is debug-only, not a signed release APK.


## Android CI run #533 — current verified PR6 code
- Commit: `1276d0c9d796548420879d36557985afc840a67d`.
- [Android CI run #533](https://github.com/Mojtaba2880/GainzAlgo-Pro/actions/runs/50663977249) completed with conclusion `success`: unit tests, debug APK assembly/upload, and API 36 emulator instrumentation/smoke test all passed.
- Artifact ID: `17381616509`; name: `xauusd-chart-analyst-debug`; ZIP size: 23,306,153 bytes; SHA-256: `692287b30df66bf7eaeadcade5b8ba459a4d15f232707192be7135f3ac3b7302`.
- This is a debug-only artifact, not a signed Release APK. CI success does not prove real-chart OHLC precision/recall, production scenario integration, or physical Galaxy M33 behavior.

## Changes included in CI #533
- Temporal analysis is attached descriptively to the image-only M5 scenario prototype, using only the latest contiguous M5 segment and the explicit chart timezone saved against that screenshot. It does not affect directional scores.
- Screenshot file save/delete, hashing, OCR decode, plot crop decode, previews, selector previews, color sampling, and time-axis verification/save are moved off the Android main thread. Instrumentation tests verify main-thread guards for persistence, deletion, hashing, OCR and crop decoding.
- Remaining blockers: manual plot bounds, lack of labelled real-chart dataset and precision/recall, candidate-only extraction/no production provenance, no production UI scenario integration, incomplete analysis-family/OOS calibration work, no physical target-device test, and no signed Release APK.
