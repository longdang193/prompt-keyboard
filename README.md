# Prompt Keyboard

A native companion keyboard for Android 11 (API 30) and newer. It inserts local snippets and runs opt-in AI actions on a draft or selection. It is not a replacement for your regular typing keyboard.

**Prototype 0.2.7.** Open [the standalone HTML demo](docs/demo.html) locally to try the flow without a phone or API key. The demo never contacts a provider; use dummy values only.

## Try it on Android

1. Build and install the debug APK, then open **Prompt Keyboard** and enable it in Android's on-screen keyboard settings.
2. In **AI providers**, choose OpenAI, Google Gemini, DeepSeek, or an OpenAI-compatible provider. Enter the model ID and your own API key. Compatible providers need a reachable HTTPS base URL ending in the provider's API path, often `/v1`. A server running on your computer's localhost is not reachable at Android's localhost.
   Gemini defaults to `gemini-3.5-flash-lite`. Existing `gemini-2.5-flash` settings (including the `models/` prefix) are migrated when read or used, while other model selections and saved keys are preserved. Save provider to persist the updated model. See [Google’s deprecation schedule](https://aistudio.google.com/docs/deprecations#gemini-2.5-flash-models).
   DeepSeek uses its own API key at `https://api.deepseek.com`, defaults to `deepseek-flash`, and also offers `deepseek-v4-pro`. Choose thinking effort (None, Low, High or Max). None is the default for new configurations. The saved effort applies to all actions and connection tests. Other providers are unchanged.
   **Appearance** is available from the home screen and keyboard Settings. System (default) follows Android; Light and Dark override it for Prompt Keyboard only. Both surfaces share the locally saved preference.
   **App updates** checks the latest public GitHub release on demand and offers the matching APK only if it is newer. Download in the browser, then confirm installation in Android. No automatic checks, background downloads, silent installations or new package-install permission. Keep the current app installed to preserve settings.
3. **Test connection** sends synthetic sample text and can use a small amount of quota. Save the settings when ready. Each provider's API key is encrypted with Android Keystore.
4. Type a draft in the app's test field or another app. Switch to Prompt Keyboard with the Android input-method chooser. Select text first to act on a selection.
5. Choose Proofread, Rewrite, Shorten, Translate, German learning, or a saved custom instruction. Review the result before pressing **Copy** or **Replace**. German learning feedback is copy-only. If the editor does not supply a complete snapshot, select text first to use Copy-only mode. Full extracts from WebView/Chromium editors are supported even if their partial-end offset is nonnegative, provided cursor context and selection independently match. If neither a complete snapshot nor a selection is available, no text is sent.
6. **Regenerate** requests another version of the same original selection and action, never a rewrite of the last response. **Previous/Next** browse up to ten successful versions. Copy/Replace uses the displayed version. A failed or cancelled regeneration retains earlier results while you stay in the same editor. Exact duplicate results are not added; the provider may still return identical text.
7. Snippets are entirely local. Use the manager to create, edit, categorize, favorite, or delete snippets or mark them as AI instructions. **Back to keyboard** switches to your previous keyboard where Android permits, otherwise opens the chooser.

## Request behavior and privacy

- Only explicit AI actions send draft text to the provider you configure. Snippets are local and the app never presses Send. No account, analytics, accessibility service, or clipboard history is used.
- Network/timeouts, HTTP 429 and server errors can retry up to twice with backoff. The provider's `Retry-After` delay is honored within the 45-second action budget; the retry is not sent early if the delay exceeds that budget. An unusable response can receive one correction attempt. Other 4xx responses, TLS errors, and explicit blocks are not retried. Retries and regeneration can consume provider quota, and a timed-out request may have been processed before the retry.
- HTTPS only, no automatic redirects, and no raw provider errors shown. The keyboard cancels outstanding requests and forgets draft/results on editor changes. Original drafts and results are held in memory during the session, not persisted.
- Password, non-text and no-personalized-learning fields are not read or modified. Replace requires the current input connection and editor session to still match, then checks the complete text and selection before and after selecting the original replacement range. Editors may acknowledge a selection before displaying it; Prompt Keyboard briefly waits for verified selection state without issuing repeated edits. A replacement is only reported as successful after the complete expected draft is read back. If a change or an unverified write is detected, the review switches to Copy-only rather than trying another write. Changed or unverifiable drafts are not overwritten.
- Test data and examples are synthetic. Do not commit provider keys, custom snippets, local build config, signing keys, or APKs.

## Reproducible build and verification

Install **JDK 17+**, **Gradle 8.9**, Android SDK platform **35**, and build-tools **35.0.0**. Set `ANDROID_HOME` to the SDK location, then run:

```sh
gradle :app:assembleDebug
```

The Gradle build uses Android Gradle Plugin **8.7.3**. The project can also be opened in Android Studio. No third-party runtime libraries are bundled.

For a Gradle-free Linux build with the same SDK and build-tools, download the **ECJ 3.40.0** JAR from Maven Central and run `ECJ_JAR=/path/to/ecj-3.40.0.jar bash build-apk.sh`. This additionally needs Python 3, `zip`, and `keytool`. The script makes a disposable local debug signing key in `build/` and verifies the APK signature. It never uses or bundles a provider API key. Installable APKs built with different signing certificates cannot update one another. Only uninstall an existing build if you accept losing its settings.

The JVM tests also run without Android or real providers. Download **org.json:json:20240303** from Maven Central and run:

```sh
JSON_JAR=/path/to/json-20240303.jar bash tests/run-host-tests.sh
```

On a JRE-only machine, pass `ECJ_JAR` to the test command too. Host tests use mocked HTTPS and verify editor-snapshot decisions, request formatting, response validation, cancellation, retry policy, shared request deadlines, version selection, asynchronous selection and commit settlement (including refusals, editor changes, cancellations, and no-op acknowledgements), and immutable snippet caching. They do not prove compatibility with a specific editor, Android runtime, or a live provider.

### Device smoke checklist

- Enable the keyboard, type in the test field, and insert a snippet.
- Save a disposable provider configuration. Proofread a selection, Regenerate twice, navigate to an earlier result and verify Copy or Replace uses it.
- Cancel during generation and confirm the last selected successful result is still available.
- Try editing or switching the target before Replace; original results must not overwrite the new text or editor.
- Try a password and an incognito/no-learning field. No data-reading or writing actions should be available.
- Check keyboard selection, view scrolling, and Replace in a real messaging app and WebView-based editor before daily use. Try an unselected draft at the end and middle of the text, a selected phrase, and a draft changed before Replace.

Live provider and physical-device tests require your own API key and Android device.
