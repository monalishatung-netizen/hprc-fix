# Fix: Banglar Shiksha login "Server error" in WebView (works in Chrome)

Changes in MainActivity.kt:
1. Removed the `X-Requested-With: com.bspsms.android` header (WebSettingsCompat.setRequestedWithHeaderOriginAllowList).
2. User-Agent is now Chrome-style (no `wv`, no `Version/4.0`), built from the device's real WebView Chrome version.
3. NO_CACHE_HEADERS (Cache-Control/Pragma/Expires) are no longer sent on page loads.
Applied to all 3 portal WebViews (main, popup, background marksheet).

## v2 (captcha/session mismatch)
Screenshot showed correct captcha (4+9=13) rejected with "Incorrect captcha", then "Server error".
-> likely session cookie mismatch. Added test flags in MainActivity.kt companion:
- PORTAL_USE_PROFILE_API = false  (default WebView cookie store instead of per-user Profile)
- PORTAL_CHROME_STYLE_UA = false  (keep WebView's own UA; fake Chrome UA without sec-ch-ua hints can look suspicious)
X-Requested-With removal and no custom no-cache headers are kept.

## v3 (diagnostic)
Screenshots: captcha correct and rotating, but login shows "Server error" -> the login POST itself fails.
- Added read-only XHR/fetch observer (MainActivity.onPageStarted): when a POST fails, the banner shows
  "Portal Request Failed (diagnostic)" with URL, HTTP status and the first 300 chars of the response.
- Enabled WebView.setWebContentsDebuggingEnabled(true) so chrome://inspect works over USB.

## v4 (Result Ready tool)
Problem: wrong marks, and one extra subject column added per scanned student.
Cause: any non-marks row (remarks/name/etc.) in the Summative table could become a "subject" with a student-specific key;
the exporter then unioned subjects by key, adding a column per student. Body rowspans also shifted mark columns.
Fixes:
- PortalHrpcDomScripts.extractSummativeMarksJs: rowspan-aware body grid; rows with no marks are never subjects; stricter "art" match.
- MarksheetAutomationController: drop subjects without any marks; recompute full marks.
- ResultXlsxExporter.resolveSubjectSchema: only subjects that have marks for at least one student.

## v5 (Result Ready - rewritten from the real marksheet screenshots)  [NOT zipped yet]
Root cause: old parser counted numbers left-to-right and dropped "-" cells, so every mark after an empty
III column moved one column left (Total landed under III). Art/Health use a 2-row layout (SE(10) labels row +
marks row, subject cell rowSpan=2) and were lost.
- PortalHrpcDomScripts.extractSummativeMarksJs rewritten: finds the table titled "Summative Evaluation"
  (never the Formative one), builds a rowspan/colspan grid, maps columns by header (I / II / III / Total / Percentage),
  reads marks by column position (never compacts), uses "SE(10)" / "(50)" label rows only as full marks.
- Reads Class and Section from the page -> StudentSummativeResultRow.className / section.
- ResultXlsxExporter: one sheet per class ("Class I", "Class IV"...), each with its own subject columns;
  positions ranked inside each class.
Tested in Chromium against HTML rebuilt from the screenshots (Class I and Class IV, AB marks, Bengali digits,
2-row header). Kotlin itself could not be compiled in this environment.

## v6 (modern tools + logos + floating windows)  [NOT zipped yet]
- ToolVisuals.kt (new): per-tool gradient palette + GradientLogo/ToolLogo (used in drawer and window title bars).
- FloatingToolWindow.kt (new): draggable title bar, resize grip, minimize-to-bubble, maximize/restore, close, back-to-hub.
  Each tool (and the hub) has its own FloatingWindowState (position/size/mode). Content stays composed when minimized.
- MainActivity.kt: Hub and every Tool now open in a floating window above the portal (Admin panel stays full screen);
  top bar stays "SMS Portal"; Back button acts on the portal while a window is minimized; native tools'
  "Open Portal" minimizes their window; BSP_OPEN_TOOL:<key> lets the hub open any tool in its own window.
- assets/extension: hub.html/css/js redesigned (hero, search, gradient SVG tool logos, locked state, native mode);
  bsp-modern.css shared skin linked from formative/talk/lpcd/excel/bco popups (visual only).
Not compiled here (no Kotlin toolchain): build and send any compiler error.

## v7 (FINAL)
- Automation HUD (Pause/Stop/Dashboard) and portal error banners now also show while a tool window is minimized or
  another window is open; "Open dashboard" restores the tool window. Background WebViews (Layer 0) are untouched,
  so Bulk Marksheet and Result Ready run exactly as before.
- Admin Panel: gradient header with icon stat tiles, rounded search + filter chips, user card with avatar, status pill,
  tinted details box and a collapsible "Manage user" actions section. Logic and buttons are unchanged.
- Everything from v1-v6 is included (login WebView fix, Result Ready parser rewrite + class-wise Excel,
  modern tool hub / logos / floating windows).
Not compiled in the authoring environment (no Kotlin toolchain): if Android Studio reports an error, send it.

## v8 (Result Ready: "Summative Evaluation table not found")
- The first rewrite only accepted a table with a "Subject" header in its first rows; real marksheet markup can differ.
- Extractor now tries, in order: (B) header row anywhere in any table (incl. big single tables / nested layouts),
  (D) rows with known subject names + marks even without a recognisable header (subject column auto-detected),
  (C) text anchor "Summative Evaluation" -> following table, (F) plain rendered TEXT (tab-separated cells) - works
  even when the marksheet is not built from <table>. Works inside iframes and for display:none pages.
- On failure the error now includes diagnostics: tables, summativeText, iframes, sheets, first rows of subject tables.
- Controller: up to 4 re-reads (700 ms apart) when the table is "not found", in case the marksheet is still rendering.

## v9
- Result Ready: a dash ("-", en/em dash), an empty cell or "NA" now reads as 0 (numbers and AB unchanged).
  Blank known-subject rows become 0/0/0/0. Position stays blank (not 0). Applied in JS extractor and Kotlin sanitizer.
- Drawer: tools are now a 2-column grid of logo tiles instead of a vertical list.

## v10 - glass theme (Light / System / Dark + 4 colour themes)
- AppTheme.kt (new): ThemeMode (Light/System/Dark), ThemePalette (Sunset Orange, Emerald Green, Ocean Blue, Royal Purple),
  global tokens `GT.*` (snapshot-state backed, persisted in SharedPreferences), `bspColorScheme()`, `ThemeSettingsCard`
  (shown at the top of the drawer).
- All neutral/brand colour literals in MainActivity, AuthScreens, AdminPanelScreen, BulkMarksheetScreen, ResultReadyScreen,
  HprcScanScreen, HprcIndividualScanPopup were replaced by GT tokens; white card fills became translucent glass (GT.card);
  page roots use the themed gradient (GT.pageBrush). In Light mode neutrals equal the old colours.
- Floating tool windows: glass body + themed border (title bar keeps each tool's own colour).
- Web pages: bsp-theme.js reads ChromeCompatBridge.getThemeJson(); hub.css / bsp-modern.css use CSS variables and dark glass.
Not compiled here (no Kotlin toolchain): send any Android Studio error.

## v11
1. Individual Scan popup (HPRC): regression from the glass theme - the popup used a translucent card directly over the
   portal (unreadable in dark mode). Now uses GT.cardSolid (opaque). Same for the in-app popup-window overlay.
2. Result Ready: Art & Health marks were lost when the printed full-marks label ("SE(10)") and the real mark shared
   one cell (two lines) or a nested table. splitMark() now separates label and value (tested on 3 layouts).
3. NEW "Excel Create" (button inside Excel Filler -> opens its own floating window):
   - reads Class / Roll / Name from the portal's student table (current page; can be repeated for other pages/sections)
   - editable grid, "+ Column" (e.g. Bangla), rename/delete column, auto-saved
   - tap a cell in a custom column -> Scan (camera OCR) / Talk (voice) / Keyboard
   - Talk understands "roll no 18, atharo, bangla te 20" (also Bengali script/digits, number words); only a number
     fills the selected cell and moves to the next student
   - Scan: ML Kit Latin OCR; Bengali digits are converted to English when recognised, value is editable before USE
   - Export to .xlsx (SAF), new files: ExcelCreateCore.kt, ExcelCreateScreen.kt; manifest <queries> for speech service.


## v12 - HPRC workflow hardening (2026-12-03; device testing still required)
- Moved the HPRC camera into a full-screen capture dialog; the preview no longer occupies a 250dp strip inside the results list.
- Added pre-scan category, term/phase, and optional subject/skill filters. Register Scan bypasses these filters so a full register page can be parsed as one page.
- Added a separate `HprcRegisterOcrParser` entry point and routed Register Scan through it; it rejects pages without register/HPRC headings rather than silently using the normal page path. The low-level field recognizers remain shared, so different register form layouts still need validation against the user's actual register images.
- Added DPLS row extraction using the exact 15 canonical skill names and original order supplied earlier; rows map to A/B/C/D grades and are exported under those canonical labels.
- Improved identity matching so a rescan can update an existing student row by student code or roll + name even when the current selected slot is blank.
- Updated the DPLS manual review save path.
- Not yet verified with a full Android Gradle build or on-device camera/portal tests.

- Individual Scan now opens its camera full-screen, scans only after an explicit capture tap, and supports the 15 DPLS skills as a one-grade-per-skill workflow (no phase selector).
- OCR results are presented in an editable review dialog for student metadata and every detected Formative, Summative, LPCD, BCO, and DPLS value before the record is saved.
- Formative parser recognizes F1A–F3C labels; term filtering maps Term I/II/III to F1/F2/F3.
- LPCD parser preserves POI, AOI, PA, EA, FOA, LG, and SLD codes and exports all 21 code/phase columns. DPLS export always uses the canonical 15 skill columns in the user's supplied order.
- BCO register OCR retains actual row labels found in the scan and maps detected A/B/C/D values to phases; exact BCO printed item names were not present in the retrieved project/context, so the parser does not invent a fixed label list.
- Excel sheets now start with Class, Roll No., Student Name (and Section); Summative blank term scores export as 0.
- GitHub workflow now builds from repository root, installs Android SDK 35, and uploads both debug and release APKs.

## Known unfinished / must be verified before production
- Register Scan has a separate full-page route and register-specific preflight (requires multiple register section anchors and at least one parsed section), but the low-level field extraction still shares HprcOcrParser. It is not yet a fully independent coordinate/layout parser validated on the actual register form.
- BCO item labels are read dynamically from OCR because the exact ten printed labels/order were not available in the source archive or retrievable prior context.
- Added a bottom-anchored Portal Fill panel with class/subject/term/category context, total/filled/remaining counts, Close, a pre-run Pause/Resume hold, and explicit Auto Fill. Pause/Resume holds the fill before execution; it does not interrupt a JavaScript fill already running.
- Added an export choice: one combined .xlsx, or a .zip containing separate category workbooks (Formative, Summative, LPCD, BCO, DPLS). The ZIP only includes categories that contain data.
- Full Android APK build and real-device CameraX/WebView tests remain outstanding; see HPRC_TESTING_CHECKLIST_BN.md.


## v13 - Remaining HPRC workflow items (2026-12-03)
- Replaced the modal Portal Fill confirmation with a compact bottom-anchored panel. It shows the detected class/subject/term/category, total portal rows, ready rows and skipped rows; it includes Close, pre-run Pause/Resume, and explicit Auto Fill. The portal's final Submit is never invoked. Pause/Resume is a pre-execution hold only; it cannot interrupt an already-running DOM script.
- Added an export choice between the original combined multi-sheet XLSX and a ZIP bundle of independent category XLSX workbooks. Each category workbook contains Student_List, its category sheet, and Original_Format. Empty categories are omitted.
- Verified HprcWorkbookExporter compiles with Kotlin stubs; generated a combined XLSX and a separate-workbook ZIP from sample data; all generated XLSX/ZIP archives passed unzip integrity checks.
- Full Android Gradle build and on-device portal/camera testing are still not completed in this environment.

## v14 – HPRC tool rebuilt (everything else untouched)
- New menu: HPRC Scan (Scan / Fill), Individual Scan, HPRC Register Scan.
- New files: HprcSpec (class/subject/term/category data), HprcBook (saved Excel + multi-sheet xlsx writer),
  HprcGridReader (OCR -> row/column cells, crop re-read), HprcScanner (full-screen camera + review),
  HprcScanScreen (menu/setup/student list), HprcPortalPopups (Fill + Individual panels), HprcPortalJs (portal JS).
- Removed: old HprcScanScreen/IndividualScanPopup/OcrParser/IndividualParser/WorkbookExporter/ScanModels, the "separate zip" export.
- Not compiled in the authoring environment: build with GitHub Actions and report any compile error.

## v15 – scanner reads more reliably
- Readings are accumulated across frames (a cell is trusted after the same value is read twice); CAPTURE NOW uses everything collected so far.
- Column headings: extra fallbacks ("Marks" / "Phase" / "Class" header words) when F1A.. etc. are not read.
- Printed "(১৫)" filter is now per word (and only for Art / Health rows).
- Empty cells are re-read from a contrast-enhanced, padded crop (normal + black/white).
- Status line shows "Cols x/y · Rows x/y · Read x/y · ink n" for diagnosis.

## v16 – HPRC Scan is fully automatic
- No category / term / subject selection. Each page is read, the printed banners decide Formative / Summative / LPCD / BCO / DPLS
  (Formative + Summative may share one page). Subjects are the ones actually printed on the page.
- Several pages per student (Formative+Summative page, LPCD page, BCO page, DPLS page) before SAVE; everything is shown for review/edit first.
- Empty marks boxes become 0 (amber); LPCD / BCO / DPLS empty boxes stay blank.
- Tap the camera to focus, LIGHT button for torch, hands-free careful read when the same values repeat 3 times.
- Fill: warns when page class/section differs from the Excel, asks (ADJUST opens) when subject/term cannot be found.
- Excel export lists every scanned subject whatever the class.

## v17 – all three scan tools detect automatically
- HPRC Scan, HPRC Register Scan and Individual Scan all use the auto scanner (no term / subject / category choice).
- Register: page sections (Formative, Summative, LPCD, BCO, DPLS) are found from the printed banners; DPLS remarks are read as text.
- Individual: the whole page is read, then only the values the selected portal row needs are typed in.

## v18 – optional online AI reading
- HPRC menu: "AI handwriting reading (online)" card: switch, provider (Claude / Gemini), own API key, model, TEST KEY.
- With AI ON, CAPTURE sends the captured photo to the provider; its values replace the OCR values (uncertain ones are amber). OCR stays as fallback.
- Hands-free auto capture is disabled while AI is ON (so photos are only sent when the teacher taps CAPTURE).
- Used by HPRC Scan, HPRC Register Scan and Individual Scan.

## v21 – faster / sharper AI
- Photo is cropped to the page content before upload, prompt asks the AI to omit empty boxes (shorter answer), 55 s timeout then offline fallback.
- Live seconds counter while the AI reads; quick model chips (Faster / More accurate) for Gemini and Claude.

## v22 – Fill explains why nothing is filled
- Status now says whether students did not match, boxes could not be mapped (shows the portal box labels), or the Excel has no values (shows which subjects the Excel has).
- Looser recognition of portal box labels such as F3A, 3A, F-3-A.
