---
name: ship-feature
description: Full implement-test-build-verify-document-commit cycle for a new Screen Locker feature or fix, including real-device screenshots for the documentation. Use whenever the user asks to add/change behavior in this repo, not just for big features.
---

This skill encodes the established workflow for this repo so it doesn't need to be re-explained every session. Follow every step, in order, even for small changes — skipping steps is what has caused regressions before.

## 0. Inputs
The user's request (passed as `args`) describes the feature/fix. If anything about scope is genuinely ambiguous (not just "what's the cleanest implementation" — an actual product decision), ask before writing code.

## 1. Implement
Follow existing patterns, don't invent new ones:
- Settings live in `SettingsStore.java` as `KEY_*` constants + getter/setter pairs.
- Web routes: deny-by-default table in `AdminWebServer.serve()` (new routes are auth-protected unless explicitly added to `PUBLIC_ROUTES`), handlers in `AdminHandlers.java`, HTML cards in `AdminTemplates.java`.
- Any new user-facing string needs an entry in **all three** `app/src/main/res/values{,-ru,-pt}/strings.xml` files — this project is fully localized (ru/en/pt), not just the lock screen.
- Toggleable features (OTA, mDNS, usage tracking, etc.) default to **off** and get their own dashboard toggle card.

## 2. Tests
Write or extend JUnit/Robolectric tests for new logic before moving on — the user has explicitly asked for this to happen proactively, not on request. Prefer pure-logic tests (pass explicit `nowMillis`/params rather than relying on wall-clock time) so they don't flake.

Run them with Robolectric able to resolve dependencies offline:
1. Temporarily add to `app/build.gradle`'s `testOptions.unitTests`:
   ```groovy
   all {
       systemProperty 'robolectric.offline', 'true'
       systemProperty 'robolectric.dependency.dir', "$rootDir/.robolectric-deps"
   }
   ```
2. `JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew testDebugUnitTest --rerun-tasks`
3. **Revert the gradle edit immediately after** — confirm with `git diff --stat app/build.gradle` showing nothing, before ever committing. Never leave this toggle in a commit.

## 3. Build + install
```
JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew assembleDebug
adb devices -l   # confirm the tablet is attached and authorized first
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```
Tablet serial and test admin password are in this project's memory (`reference_device_and_credentials`) — check there rather than asking, but re-confirm if login fails (the password may have changed since).

## 4. Verify on the real device — AND capture screenshots for docs
This is the step most likely to get rushed. Don't just curl the API and call it done — actually exercise the feature as a parent would, on-screen:
- Use `adb shell input tap/text/swipe` to drive the UI, `adb shell screencap -p /sdcard/x.png` + `adb pull` to capture it, `Read` tool to actually look at the image.
- **If the change is visible in the web dashboard or on the lock screen, take a screenshot specifically for documentation, not just for your own verification.** This is a standing requirement — new user-facing functionality gets real pictures, not just a text description, in both SPEC.md's test-evidence paragraph and (for anything in the public feature list) `docs/images/` + a `README.md` reference.
- Crop/resize oversized screenshots before committing them (`sips --resampleWidth 960 file.png`) — raw tablet screencaps are ~2MB each.
- For purely backend/API changes with no visual surface (e.g. a JSON endpoint), curl-based verification is fine instead, but say so explicitly rather than silently skipping screenshots.

## 5. Document
- Add a new `### 5.NN` entry to `SPEC.md`, **in Russian**, following the existing numbering and structure: what was asked, why it was built this way (the interesting design decisions/tradeoffs), what was tested, and the real-device evidence paragraph (cite actual observed output/screenshots, not "should work").
- If the feature is something an end user would care about, add/update a bullet in `README.md`'s "What it does" list (English) and embed any new screenshot there too.

## 6. Commit
Only if the user has asked for a commit (don't assume). English message, explain the *why* and any non-obvious tradeoffs, ending with:
```
Co-Authored-By: Claude Sonnet 5 <noreply@anthropic.com>
```
Don't push unless separately asked to.

## 7. After pushing (if asked)
If a push happens, proactively offer to check CI (`gh run view`, not just the Monitor tool's own status line — it has been unreliable for long-running gradle test runs in this project).
