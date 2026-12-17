# WA Vault Finder

A native Android app that finds and opens documents or links from specific WhatsApp chats using voice or text commands. Built with Kotlin, Jetpack Compose, Material 3, and Accessibility Services — **100% on-device, zero backend, no internet permission**.

## What It Does

WA Vault Finder automates WhatsApp navigation to locate and open files or links shared in any chat:

1. **Voice Commands** — Speak naturally in English or Hinglish:
   - *"Rahul ke chat se physics pdf open karo"*
   - *"Open aktu link from CS group"*
   - *"Find quantum unit 2 notes from Physics Group chat"*

2. **Manual Entry** — Type contact name, keyword, and choose Docs/Links

3. **Automated Navigation** — The app launches WhatsApp, searches the contact, opens the chat info, navigates to "Media, links, and docs", selects the appropriate tab, and scrolls to find your document/link

## Privacy & Security Design

- **Zero Internet Permission** — `android.permission.INTERNET` is **NOT** declared in the manifest
- **No Backend/Cloud** — Everything runs locally on your device
- **No API Keys** — No Anthropic, OpenAI, Gemini, or Firebase dependencies
- **Scoped Accessibility** — Service only targets `com.whatsapp` package
- **No Data Collection** — Nothing leaves your device

## Installation

### From GitHub Actions (Recommended)
1. Go to the [Actions](../../actions) tab
2. Select the latest successful workflow run
3. Download the `app-debug-apk` artifact
4. Transfer `app-debug.apk` to your Android device
5. Install (enable "Install unknown apps" for your file manager/browser)

### From GitHub Releases
1. Check [Releases](../../releases) for tagged APKs
2. Download and install directly

## Enabling Accessibility Service (Android 13/14/15+)

**Critical for sideloaded APKs:** Android restricts enabling accessibility services for non-Play-Store apps.

### Step-by-Step Guide

1. **Install the APK** but don't open it yet

2. **Enable "Allow restricted settings"**:
   - Settings → Apps → WA Vault Finder (or "WA Vault Finder" in all apps list)
   - Tap the **three-dot menu (⋮)** → **"Allow restricted settings"**
   - Toggle **ON**

3. **Enable Accessibility Service**:
   - Settings → Accessibility → **WA Vault Bot** (or "Downloaded services" → WA Vault Bot)
   - Toggle **ON**
   - Confirm "Allow" on the permission dialog

4. **Grant Microphone Permission** (when prompted in-app):
   - Settings → Apps → WA Vault Finder → Permissions → Microphone → Allow

5. **Open the app** and verify the banner shows "Accessibility: Enabled"

### Troubleshooting
- If the service doesn't appear: Reboot device after step 2
- If "Allow restricted settings" is missing: Your Android version may not require it (Android 12 and below)
- On some OEM skins (One UI, MIUI, ColorOS): Search "Accessibility" in Settings, then "Installed services"

## Usage

1. **Launch WA Vault Finder**
2. **Verify** the top banner shows "Accessibility: Enabled"
3. **Speak or Type** your command:
   - **Voice**: Tap the mic button, speak naturally
   - **Manual**: Fill Contact Name, Keyword, select Docs/Links toggle
4. **Tap "Find & Open"**
5. **Watch** as WhatsApp opens and navigates automatically
6. **Stop/Cancel** anytime with the stop button

## Supported Command Patterns

### English
- `open physics pdf from Rahul chat`
- `find aktu link in CS group`
- `show quantum mechanics notes from Physics Group`

### Hinglish
- `Rahul ke chat se physics pdf open karo`
- `CS group ki chat se aktu link kholo`
- `Physics Group se quantum unit 2 notes dhundho`

### Keywords Recognized
| Type | Keywords |
|------|----------|
| **Docs** | pdf, doc, document, file, notes, note, ppt, pptx, xls, xlsx, txt, csv, zip, rar, apk |
| **Links** | link, url, website, site, webpage, page |
| **Triggers** | open, find, kholo, search, get, show, khoj, dhundho |
| **Contact** | ke chat se, ki chat se, from, in, chat, group |

## Matching Strategy

The app uses **token-based normalized matching**:
- `"quantum unit 2"` matches `"Quantum_Mechanics_Unit2_Notes.pdf"`
- Case-insensitive across both visible text and contentDescription
- All keywords must be present (order-independent)

## Safety Guards (Built into Service)

- **Click Debounce** — 800ms between actions for UI settling
- **Scroll Loop Detection** — Stops after 3 unchanged scrolls or 40 max scrolls
- **Per-State Timeout** — 12 seconds max per navigation step
- **Clickable Parent Walk** — Finds clickable ancestor for non-clickable nodes
- **Input Fallback** — Tries `ACTION_SET_TEXT` first, falls back to clipboard paste
- **Full Cleanup** — On success, cancel, timeout, or interrupt

## Known Limitations

1. **WhatsApp UI Language** — Must be set to **English** in WhatsApp Settings → App Language
2. **WhatsApp Updates** — UI label changes may break automation; update `WhatsAppLabels.kt` strings
3. **Group Chats** — Works for both individual and group chats
4. **Archived Chats** — Must be unarchived to appear in search
5. **Offline Speech** — For voice input without internet, install "English (India)" offline pack in Gboard/Google App settings

## Updating WhatsApp Labels

If WhatsApp updates change UI text, edit `app/src/main/res/values/strings.xml`:

```xml
<string name="wa_media_links_docs">Media, links, and docs</string>
<string name="wa_docs_tab">Docs</string>
<string name="wa_links_tab">Links</string>
<string name="wa_search_placeholder">Search</string>
```

No code changes needed — the service reads from `WhatsAppLabels.kt` which uses these string resources.

## Building from Source

### Prerequisites
- JDK 17
- Android SDK (API 34)
- Gradle 8.5+

### Commands
```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Build release APK (requires signing config)
./gradlew assembleRelease
```

APK location: `app/build/outputs/apk/debug/app-debug.apk`

## Project Structure

```
app/src/main/
├── AndroidManifest.xml
├── java/com/wavault/finder/
│   ├── MainActivity.kt           # Compose UI, voice input, manual entry
│   ├── CommandParser.kt          # Natural language parser (English + Hinglish)
│   ├── CommandParserTest.kt      # 15+ unit tests
│   ├── WhatsAppLabels.kt         # Centralized UI label store
│   ├── SearchStorage.kt          # SharedPreferences for recent searches
│   ├── BotStateHolder.kt         # StateFlow for UI ↔ Service communication
│   └── WhatsAppBotService.kt     # Accessibility state machine
├── res/
│   ├── xml/accessibility_service_config.xml
│   ├── values/strings.xml        # All user-facing strings + WA labels
│   └── values/themes.xml
```

## Tech Stack

- **Language**: Kotlin 2.0
- **Build**: Gradle Kotlin DSL (.kts)
- **UI**: Jetpack Compose + Material 3
- **Architecture**: MVVM with StateFlow
- **Automation**: AccessibilityService (targeting com.whatsapp only)
- **Speech**: Android SpeechRecognizer (locale: en-IN)
- **Storage**: SharedPreferences + Gson
- **CI/CD**: GitHub Actions (JDK 17, Gradle 8.5)

## License

MIT License — See [LICENSE](LICENSE) for details.

## Contributing

1. Fork the repository
2. Create a feature branch
3. Make changes with tests
4. Submit a PR

## Disclaimer

This app automates WhatsApp UI interactions for personal productivity. It does not access WhatsApp databases, encryption keys, or private data beyond what's visible on screen. Use responsibly and respect WhatsApp's Terms of Service.