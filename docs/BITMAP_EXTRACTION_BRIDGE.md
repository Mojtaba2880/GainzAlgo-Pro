# Android Bitmap candle-geometry bridge

## Implemented in this branch

`BitmapCandleGeometryAdapter` accepts an Android `Bitmap` and explicit screenshot-relative plot bounds. It validates the bounds, copies only the selected plot rectangle, enforces the 4,000,000-pixel processing ceiling, and returns candidate geometry in original screenshot coordinates.

`MainActivity` now provides a drag-to-select plot-area interaction. Selection coordinates are transformed from the downsampled preview back to the original screenshot dimensions and persisted by timeframe plus SHA-256; stale bounds are ignored when the source image changes. Preview decoding uses a power-of-two sample factor that independently enforces both requested width and height limits, including extreme panoramas and portraits. Unit tests cover those bounds and the 1536×689 chart preview dimensions; an Android instrumentation test covers reverse-direction drag mapping. The adapter still requires an explicitly selected plot rectangle and does not infer chart boundaries, map prices, assign timestamps, or create verified OHLC.

`ScreenshotGeometryDiagnostic` is now called from each timeframe card after plot bounds have been selected. An explicit color profile is optional: when none is saved, the diagnostic infers per-component color families only for a clearly separable conventional green/red palette; ambiguous, one-sided, or unsupported palettes fail closed. Explicit per-image overrides remain exact RGB lookups and can store multiple observed JPEG shades per direction. It rechecks the current record and stored-file hash, decodes only the saved native-resolution plot crop, restores screenshot-relative coordinates, and always recycles the crop bitmap. The UI labels its count as geometric candidates only; this diagnostic does not claim a candle count, produce OHLC, create provenance, or open the analysis gate. Instrumentation coverage includes source-coordinate restoration, rejection of a stale record after image replacement, and automatic palette inference.

`MainActivity` also connects the stored image, saved plot bounds, optional explicit or inferred color profile, saved timezone/timestamp convention, and existing OCR assessment to `ScreenshotExtractionPipeline.extract`. The in-app action decodes the hash-verified native-resolution crop, maps candidate pixel geometry through OCR-derived price/time axis fits, and reports only the candidate count and fit residuals. Its residual ceiling is the image diagonal solely to expose candidate diagnostics; it is deliberately not a calibrated acceptance threshold. The output remains explicitly unverified, does not expose a trade signal, does not construct `VerifiedScreenshotExtraction`, and cannot open `AnalysisGate`. D1 is excluded from this candidate action because its daily-axis/date-label handling is not production-ready.

Automatic candle-direction inference is limited to narrow green/red hue families: green 90–165 degrees and red at or below 12 degrees or at or above 348 degrees. Yellow/orange, blue/cyan, purple/pink, low-contrast and ambiguous colors fail closed rather than becoming bullish/bearish annotations.

Time-axis date parsing uses strict calendar resolution. Impossible OCR dates (for example 31 February) and non-leap-year 29 February are rejected rather than normalized to another calendar date; valid leap-day handling is covered by regression tests.

The OCR inspection now computes SHA-256 from the exact image file and attaches it to the assessment. The candidate pipeline rejects OCR anchors unless that hash matches the intake record, preventing same-dimension OCR results from another screenshot being reused. Time-axis calibration now requires at least three exact date-time OCR line-center anchors, allowing a fit residual to expose internal inconsistency; this geometric condition is not independent proof of OCR accuracy. Instrumentation coverage includes explicit rejection of cross-image OCR provenance.

## Corpus-source reconnaissance (2026-12-20)

A potentially relevant *raw-image discovery source* was verified: the [MetaTrader/MQL5 public chart gallery](https://www.mql5.com/en/charts). Its gallery description says that it hosts screenshots created in MetaTrader platforms and accompanying technical-analysis posts, and its listing exposes symbol/timeframe filters. The listing includes XAUUSD examples across multiple timeframes. One directly inspected example is [XAUUSD M5, FeneFX Ltd., MetaTrader 5 Demo, dated 2026-08-08](https://www.mql5.com/en/charts/22074148/xauusd-m5-fenefx-ltd); its [original chart image](https://charts.mql5.com/43/996/xauusd-m5-fenefx-ltd.png) visibly contains chart annotations and a volume pane.

This is **not a labelled validation corpus**:
- The gallery metadata identifies the instrument, timeframe, publication/chart timestamp and broker/platform context, but does not provide pixel-level ground-truth boxes or OHLC labels for every visible candle.
- The inspected example includes non-candle colored regions and a separate volume pane, which are exactly the kinds of confounders the detector must be evaluated against.
- Public visibility does not establish permission to bulk-download, retain, redistribute, or use contributor screenshots for model training. No gallery image is copied into this repository, and no reuse permission is assumed.
- A manually selected example cannot establish precision, recall, edge-candle recall, axis residual thresholds, or performance across chart themes/providers.

Other public chart datasets were also checked as leads, not accepted as validation evidence:
- [Chart Info YOLO](https://huggingface.co/datasets/StephanAkkerman/chart-info-yolo) labels only symbol-title and last-price UI regions, not candle geometry/OHLC.
- [TVTA-Vision](https://huggingface.co/datasets/ismailtasdelen/tvta-vision) describes an 80-sample demonstration set across multiple assets, including gold futures rather than XAUUSD, and is not a real MT5 screenshot corpus with per-candle pixel/OHLC labels.
- [SP500 Chart Dataset](https://huggingface.co/datasets/sogosonnet/SP500-Chart-Dataset) consists of rendered equity charts and forward-return labels, not real XAUUSD screenshots or per-candle pixel annotations.

Accordingly, the real-chart corpus blocker remains **open**. The gallery is only a possible source for a future, permission-cleared annotation effort; it does not authorize creating `VerifiedScreenshotExtraction` or relaxing any fail-closed check.

## Fail-closed provenance boundary

`VerifiedScreenshotExtraction` has a private constructor. There is currently no production factory because the real bitmap-to-OHLC/time pipeline is not complete. Consequently, image intake alone cannot create a token that opens `AnalysisGate`. Tests explicitly assert that even a complete set of screenshots remains blocked.

This is intentional: a same-module caller must not be able to fabricate booleans, candle counts, or image hashes and present them as verified extraction.

## Why this is not production extraction

The detector segments high-contrast chromatic connected components. A geometrically valid component touching any selected-plot edge is now retained once as an incomplete visible candidate and marked `touchesPlotBoundary`; it contributes to the visible candidate diagnostic but cannot be mapped to OHLC. The pipeline and OHLC mapper fail closed when any such incomplete candidate is present. Edge components without a sufficiently dense visible body remain rejected. This boundary handling has synthetic regressions for all four edges and a bodyless wick. It has not been validated against a labelled corpus of real XAUUSD screenshots and can still confuse chart annotations, zones, or other colored objects with candles. A caller-supplied plot rectangle is still required. A saved chart-specific color profile is optional for the conventional green/red palette; unsupported or ambiguous palettes remain rejected. No automatic plot-bound detector has been validated or connected. OCR anchors and axis fits remain candidates until independently benchmarked.

## Required before enabling analysis

1. Validate plot selection, automatic/optional color handling, timezone selection, OCR provenance, and coordinate mapping across real device layouts. Automatic inference supports only clearly separable conventional green/red per-component colors; explicit overrides use exact observed RGB shades. Unsupported hollow/gradient or ambiguous styles must be rejected. The plot rectangle still requires explicit selection; no automatic plot-bound detector has been validated or connected.
2. Measure detector precision/recall and exact visible-candle count against a labelled real XAUUSD screenshot corpus spanning supported layouts, zoom levels, themes, annotations, partial edge candles, and chart providers. Synthetic fixtures are not a substitute.
3. Derive price/time residual limits from the labelled corpus; independently verify timezone, timestamp convention, candle closure, and missing-bar/session-gap handling.
4. Only after independent validation may the production provenance factory be added and validated OHLC/time series connected to `ImageOnlyScenarioEngine`; `AnalysisGate` must remain closed for incomplete or unvalidated results.
5. Complete scenario/UI integration, regression, API 36 emulator, and target-device verification.

No screenshot-derived OHLC, trading scenario, or signal is enabled by this bridge.

## User-supplied real-chart screenshot reconnaissance (2026-12-20)

The user explicitly authorized a technical review/test of five supplied XAUUSD chart screenshots. The files are JPEG images, each 1536 × 689 pixels, with the following visible timeframe labels: H1, H4, D1, M5, and M15. They provide useful real-chart examples for qualitative review of the screenshot intake surface, chart viewport boundaries, axis placement, timeframe labelling, and the presence of non-plot UI regions.

They are **not yet a labelled extraction benchmark**:
- None of the five images includes a ground-truth per-candle OHLC table or pixel-level candle annotations. Visual inspection alone cannot establish exact candle counts, OHLC accuracy, precision, or recall.
- JPEG compression produces multiple nearby RGB values around candle bodies and wicks. The current detector's explicit color profile uses exact RGB equality, so a single sampled RGB value cannot be assumed to cover all pixels belonging to a candle in these compressed images. No tolerance was introduced because a safe tolerance must be measured against labelled examples and confounders, not guessed.
- The images show the chart axes and trade/quote controls outside the plot. Plot bounds must exclude those UI regions. D1 remains outside the current candidate extraction action.
- The visible 'market closed' overlay is not evidence about candle values and remains ignored, consistent with the project requirement.

The five images were inspected in the current conversation only. They were **not copied into the repository**, and no permission to redistribute them is assumed. They can support qualitative intake/layout review, but cannot independently unlock VerifiedScreenshotExtraction, calibrate detector thresholds, or open AnalysisGate. The labelled real-chart corpus and exact visible-candle validation blockers remain open.
## Screenshot-only operating requirement (user decision, 2026-12-20)

The product requirement is now explicitly screenshot-only: the user cannot provide per-candle OHLC tables, pixel annotations, or manually labelled training/validation material, and the app must not depend on asking them to do so. The five screenshots supplied in the conversation are examples of the intended input, not a requirement for the user to prepare additional labels.

Implementation direction:
1. Detect the chart viewport, axes, candle color families, and visible candle geometry from each supplied screenshot itself. Do not require manual candle-color sampling or a manually labelled corpus as an app input.
2. Use image-derived axis anchors and internal consistency checks to estimate candle OHLC and bar times. Preserve the source screenshot hash, original pixel coordinates, and per-candle uncertainty/provenance.
3. Treat outputs as image-derived estimates with explicit uncertainty and quality diagnostics. Reject ambiguous crops, clipped candles, unresolved axes, overlapping components, unsupported styles, or inconsistent time spacing; never fill unseen candles or invent missing values.
4. Use multi-signal self-consistency checks (body/wick geometry, monotonic price-axis mapping, candle OHLC invariants, temporal ordering, and cross-timeframe structural consistency) to detect contradictions. These checks are not a substitute for independent accuracy measurement and must not be described as proof of exact OHLC.
5. The user must not be asked to create labels or supply external market data. If a screenshot does not contain enough visual information to support a field, report that field as uncertain/unavailable rather than fabricate it.

Consequently, a manually labelled external corpus is no longer a user-facing prerequisite or an input dependency for the intended workflow. It remains useful for independent benchmarking, but the implementation must progress using screenshot-only algorithms and honest uncertainty reporting. The existing AnalysisGate must not be opened merely by removing the corpus requirement: its provenance model must be redesigned to represent estimated extraction quality and uncertainty, and any downstream trading decision must remain blocked whenever the screenshot evidence is insufficient. Exactness and calibrated confidence must not be claimed from self-consistency alone.

## Screenshot timestamp-gap segmentation (2026-12-20)

The candidate mapper now has a segmented path in addition to the strict continuous-series API. It preserves every mapped visible candle and records exact timeframe-multiple gaps as unclassified boundaries; it never inserts missing bars or decides whether a gap is a market closure or missing data. Non-integral or irregular spacing remains rejected. ScreenshotExtractionCandidate carries the shared CandleIndexSegment model plus explicit gap metadata, and the in-app candidate diagnostic displays the segment count and number of unseen bar intervals.

ImageOnlyScenarioEngine now validates that those segments partition the complete visible candle list exactly, that timestamps are regular within each segment, and that each gap is aligned to an exact timeframe multiple. For scenario calculations it uses only the latest contiguous segment; the latest segment must itself contain at least ten visible candles. Earlier segments are not allowed to contribute swing, structure, momentum, or candlestick-pattern evidence across an unknown interval. Synthetic regression tests verify parity with analyzing the latest segment alone, and rejection of too-short latest segments or non-integral gap boundaries.

`MarketStructureEngine` now exposes historical latest confirmed pivots separately from close-unbroken active swing levels, including a wick-swept flag. `ImageOnlyScenarioEngine` selects future activation/target candidates only from unbroken unswept levels; invalidation levels must be unbroken and lie on the structurally correct side of the reference close. Regression tests cover a wick-swept older high, a newer close-broken high, and a close-broken swing-low that must not become a bullish invalidation.

These changes improve gap safety but do not validate chart extraction accuracy. They remain candidate/prototype functionality: no real-chart labelled benchmark, production provenance factory, scenario-pipeline/UI integration, release signing, or physical-device verification has been completed.


## Latest verified CI evidence (2026-12-20)

- CI #513: commit `e3a66223143e5d5c08a44c8b9ef751980ac2d168`; full success including hue-family rejection tests; debug artifact only.
- CI #514: commit `5b0f188212467e2a8978d3e91e814c50e74bb541`; full success including strict impossible-date and leap-year tests; debug artifact only.
- Neither CI run validates extraction accuracy on real charts or the target physical device. No production provenance factory or scenario pipeline/UI integration exists yet.


## Partial candle candidates at plot boundaries (2026-12-20)

A valid candle-like component touching the selected plot boundary is no longer silently discarded. It is counted once in geometry diagnostics and carries `touchesPlotBoundary=true`, so the UI can report it separately as a clipped/incomplete candidate. This is not a complete OHLC bar: the extraction pipeline and `ScreenshotOhlcPixelMapper` explicitly reject any list containing such a candidate rather than reconstructing unseen body or wick pixels. An edge component without a sufficiently dense visible body remains rejected as ambiguous. Regression coverage exercises left, right, top and bottom plot edges, the bodyless-wick case, and explicit refusal to map clipped candidates to OHLC.

CI #517 passed on commit `b0cfdcbc93eff971404ca8e390c960b63b1ff1d0`: unit tests, debug APK assembly/upload, and API 36 emulator instrumentation/smoke test. The artifact is debug-only; no real-chart recall or physical-device accuracy is implied.
