# Contributing to Tip Tap

Thanks for wanting to help. Please read this before your first pull request.

## Run it first

1. Install [Android Studio](https://developer.android.com/studio) (it brings the JDK and Android SDK).
2. Open this folder in Android Studio and let Gradle sync.
3. Create `local.properties` in the project root (it is git-ignored) and add your key:
   ```
   ANTHROPIC_API_KEY=your-key-here
   ```
4. Run the app on an Android phone (Android 8 or later) that has at least one of Uber, Ola, Rapido, Swiggy or Zomato installed and signed in.
5. In the app, tap **Turn on the Tip Tap accessibility service** and enable it.
6. Try: "cheapest cab to the railway station".

Unit tests: `./gradlew test` (or the Run button next to the test class in Android Studio).

## Ground rules

- **Never weaken `SafetyGuard`.** The agent must never press a book, confirm, request or pay button.
  Pull requests that remove or loosen that check will be closed. Adding patterns it should block is welcome.
- Never commit API keys, phone numbers, addresses or screenshots with personal data. Blur them first.
- Keep one change per pull request. Small and finished beats large and half done.
- If you use AI tools, you are responsible for every line you submit and must be able to explain it.
- Comment on an issue before starting big work so two people don't build the same thing.

## How the code is laid out

| File | What it does |
|---|---|
| `AgentAccessibilityService.kt` | Reads the screen as a numbered list of elements; taps, types, scrolls |
| `SafetyGuard.kt` | Hard block on money-spending buttons, checked on every tap |
| `AppAgent.kt` | Claude tool-use loop that drives one app towards one goal |
| `DealAgent.kt` | Whole flow: check every app, sort by price, prefill the chosen one |
| `Apps.kt` | The list of supported apps |
| `MainActivity.kt` / `Voice.kt` | Screen, speech input and spoken replies |

## Adding a new app

1. Add a `TargetApp` to `Apps.kt`.
2. Add its package to `<queries>` in `AndroidManifest.xml` and to `android:packageNames` in `res/xml/accessibility_config.xml`.
3. Test the compare and prefill flows and describe what you saw in the pull request.

## Good places to start

- Hindi and other Indian-language voice commands and replies.
- Make agent steps faster: cache known screens per app and skip the model when the next step is obvious.
- Show live progress ("Ola: entering destination…") in a floating bubble over other apps.
- Empty the carts the food comparison leaves behind in the apps that weren't chosen.
- More patterns and tests for `SafetyGuard`.
- Detect login, OTP and captcha screens without asking the model.
- Support more apps (Namma Yatri, BluSmart, Zepto, Blinkit).
