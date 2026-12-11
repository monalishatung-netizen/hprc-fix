# BSP-SMS Android (Kotlin + Jetpack Compose)

Native Android wrapper for the **Banglarshiksha SMS Portal** (`https://www.school.banglarshiksha.gov.in/sms/`) and the **BSP-SMS** Chrome Extension tools.

## Included in this repository

- Jetpack Compose UI (`MainActivity.kt`) with a bilingual (**English / বাংলা**) `ModalNavigationDrawer` to switch between the Portal WebView, Tool Hub, and the five tools:
  1. Formative Filler (`formative/popup.html`)
  2. Talk to Filler (`talk/popup.html`)
  3. LPCD Filler (`lpcd/popup.html` + `lpcd/content.js`)
  4. BCO Filler (`bco/ab_form_filler_v2/popup.html` + `bco/ab_form_filler_v2/content.js`)
  5. Excel Filler (`excel/popup.html`)
- Chrome Extension compatibility bridge (`ChromeCompatBridge.kt` + `assets/extension/chrome-compat.js`):
  - `chrome.storage.local` (`get`, `set`, `remove`, `clear`) backed by Android `SharedPreferences`
  - `chrome.scripting.executeScript` executing JS files/functions against the active Portal WebView
  - `chrome.runtime.getURL` resolving local extension assets
  - `WebChromeClient.onShowFileChooser` wired to Android document picker for Excel (`.xlsx`, `.xls`) and CSV (`.csv`)
  - Runtime `RECORD_AUDIO` permission + `PermissionRequest.RESOURCE_AUDIO_CAPTURE` support for voice input
  - Persistent portal login cookies via Android `CookieManager` (no credentials are intercepted or transmitted to any third-party server)

## Adding your 5 tool subfolders

Place your existing Chrome Extension tool folders inside:

```
BSP-SMS-Android/app/src/main/assets/extension/
├── formative/
├── talk/
├── lpcd/
├── bco/ab_form_filler_v2/
└── excel/
```

The root extension files (`manifest.json`, `hub.html`, `hub.css`, `hub.js`, `background.js`, `launcher.js`) are already in `app/src/main/assets/extension/`.

## Authentication, 30-Day Activation & Admin Monitor (Serverless Google Sheets)

- **3-Tab Auth Screen (`AuthScreens.kt`)**:
  - **Register** (NO OTP): Auto-generates a `PBxxxxxx` User ID, accepts Phone Number + Password, and saves `inactive` accounts to Google Sheets.
  - **General Login**: Signs in with User ID or Phone Number + Password, checks `status == "active"`, enforces 30-day `expiry_date`, and enforces single-device lock (`active_device_id`).
  - **Admin Login**: checked by the server (credentials are set once with `setupAdminOnce()` in Code.gs and kept in Script Properties, never in the app), no expiry limit, plus **Admin User Monitor** in the navigation drawer (`Activate 30d`, `Reset Device`, `Deactivate Account`).
- **Setup Guide**: See `GOOGLE_SHEETS_SETUP.md` and `google-apps-script/Code.gs`.
- **Custom Launcher Icon**: Saffron/gerua gradient (`#FF9933` → `#F57C00`) with bold centered white `PB SMS` lettering across all mipmap densities and Android adaptive icons.

## Building an installable APK without Android Studio

1. Push this project to GitHub.
2. Open the **Actions** tab and run **Build BSP-SMS Android APK** (or push changes inside `BSP-SMS-Android/`).
3. Download the `bsp-sms-debug-apk` artifact (`app-debug.apk`) and install it on an Android 8.0+ (API 26+) phone.

## GitHub Actions build

This project is structured to be committed at the repository root (the folder containing `settings.gradle.kts`).
The workflow at `.github/workflows/build-apk.yml` installs Gradle 8.9 on the GitHub runner and builds both debug and
release APKs. A Gradle wrapper JAR is not included in this archive; local `./gradlew` builds therefore require adding
a standard Gradle wrapper, while the included GitHub workflow does not depend on it.

## HPRC scan notes

The HPRC camera now opens full-screen. Standard HPRC Scan has category, term/phase, and optional subject filters;
Register Scan has a separate parser entry point and processes the whole page without those filters. DPLS rows are matched to the 15 canonical skill names and A/B/C/D grades. Please validate the DPLS skill matching
and Register Scan layout against the printed forms before using exported marks as official records.


## HPRC Test Candidate v13 additions
- Portal Fill opens as a bottom-anchored panel with portal context, total/filled/remaining counts, Close, pre-run Pause/Resume, and explicit Auto Fill. It never submits the final portal form. The pause control is a pre-run hold, not an interrupt for a fill script already executing.
- HPRC export now offers a combined multi-sheet `.xlsx` or a `.zip` containing separate category workbooks for the categories with data.
- The HPRC Register parser has a separate entry point and full-page route, but the actual register layout still needs validation against the user's exact printed register form. BCO labels are preserved from OCR rather than guessed.
