# Screen Locker

Parental screen-time control for a single kid's Android tablet (built and tested on an Amazon Fire HD 10). One parent, one tablet, no companion app, no cloud account, no subscription — everything is managed from a browser on your own Wi-Fi network.

[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](#requirements)
[![Tests](https://img.shields.io/github/actions/workflow/status/ir75/screenlockerapp/tests.yml?branch=master&label=tests)](https://github.com/ir75/screenlockerapp/actions)
[![Latest release](https://img.shields.io/github/v/release/ir75/screenlockerapp)](https://github.com/ir75/screenlockerapp/releases)
[![License: MIT](https://img.shields.io/github/license/ir75/screenlockerapp)](LICENSE)

<img src="docs/images/07-dashboard.png" width="360" alt="Web admin dashboard: status, schedule, bonus time, and quick lock cards">

**[What it does](#what-it-does)** · **[Requirements](#requirements)** · **[Installing](#installing-on-the-tablet)** · **[Uninstalling](#uninstalling)** · **[Recovering access](#recovering-access)** · **[Home Assistant](#home-assistant-integration)** · **[Building from source](#building-from-source)**

## What it does

- **Daily schedule** — set allowed hours per day of the week; the tablet locks itself outside that window.
- **Bonus time** — grant extra time on the spot without touching the schedule, with a live countdown and a one-tap cancel.
- **Quick lock** — lock the tablet right now, with a custom message, either indefinitely (until the next scheduled window or a manual unlock) or for a preset/custom number of minutes.
- **Hand-off mode** — temporarily disable every restriction (e.g. to lend the tablet to someone else).
- **Lock screen customization** — background/text color and font, plus per-situation message templates.
- **App icon** — pick from 5 color variants for the home-screen icon, switchable anytime from the dashboard with no reinstall.
- **Fully localized** — the lock screen *and* the entire web dashboard work in English, Russian, or Portuguese; switch anytime from the dashboard, no restart needed.
- **Always-visible status** — badges for an unreachable tablet or any non-standard lock state (e.g. unlocked while the schedule says it shouldn't be), so nothing is ever silently out of sync.
- **Recovery, three independent ways** — a 4-digit email code, a one-time secret password, and a fully offline fallback (hidden gesture + an age-scaled multiplication challenge) that also opens a local Admin panel on the tablet itself.
- **Email alerts** — notified on suspicious login attempts and password resets (via [Resend](https://resend.com), send-only API key).
- **OTA app updates** *(optional, off by default)* — push a bugfix build over Wi-Fi without taking the tablet away from your kid; gated by a one-time emailed token on top of the admin login.
- **Easier address** *(optional, off by default)* — reach the dashboard as `<name>.local` instead of typing an IP.
- **Usage tracking for Home Assistant** *(optional, off by default)* — a small token-authenticated JSON endpoint reporting how long the screen has physically been on today, for a Home Assistant REST sensor. Pull-only: the tablet never calls out anywhere itself, so there's nothing to retry or fail loudly if it's off your network.

For step-by-step instructions on every scenario above (setting a schedule, granting bonus time, recovering a forgotten password, troubleshooting a badge you don't recognize, and more), see the **[Parent's Guide](docs/GUIDE.md)**. For the full technical spec, every design decision, and the complete development/testing log (what was tried, what broke, what got fixed), see **[SPEC.md](SPEC.md)**.

## Requirements

- An Android tablet, API 26+ (Android 8.0) — developed and tested on a Fire HD 10.
- The tablet and whatever device you administer from (phone/laptop) on the **same Wi-Fi network**.
- No Google Play Services or Play Store needed.

> **Security note:** the web dashboard is plain HTTP, with no TLS/HTTPS — it's meant for a trusted home Wi-Fi network only. Don't port-forward it to the internet or expose it on a network you don't trust; anyone else on the same network segment could intercept the admin password or session.

## Installing on the tablet

1. Download the latest release APK (see [Releases](https://github.com/ir75/screenlockerapp/releases)) to the tablet, e.g. by opening the link in the tablet's browser, then confirm the install prompt.

   <img src="docs/images/03-install-confirm.png" width="500" alt="Install confirmation">

2. Launch the app. A short welcome screen explains what's coming (skippable):

   <img src="docs/images/01-welcome-tour.png" width="260" alt="Welcome tour">

3. Grant the two requested permissions (Device Admin, display-over-other-apps) — each has a "Show me how" link with a screenshot of the exact system screen you'll see. A third, "Notification access," is optional — it lets the lock screen pause video/audio in other apps. Nothing here needs to be redone later; it's also reachable afterward from the local Admin panel's "Review app permissions" button.
4. The tablet then shows a **CONNECT** screen with a web address:

   <img src="docs/images/02-connect-screen.png" width="500" alt="Connect screen">

   Open that address from your phone or laptop (same Wi-Fi) to set the admin password and finish setup — you'll be asked for the one-time setup code shown on that same tablet screen, so it's always the person holding the tablet who sets the password, not whoever else happens to be on the network first. The tablet switches itself over automatically the moment setup is done — no need to touch it again.

From then on, everything — schedule, appearance, recovery email, and the optional features above — lives in that web dashboard, reachable from the home screen icon:

<img src="docs/images/06-home-screen-icon.png" width="260" alt="Home screen icon">

## Uninstalling

Because the app registers as a Device Admin (so a kid can't just force-stop it), a plain uninstall won't work until that's deactivated — Android handles this as one combined step, not two:

1. Settings → Apps → Screen Locker → **Uninstall**.
2. Android recognizes it's an active admin and shows this screen instead of uninstalling right away — tap **"Deactivate & uninstall"**:

   <img src="docs/images/04-uninstall-deactivate.png" width="500" alt="Deactivate and uninstall">

3. Confirm the uninstall:

   <img src="docs/images/05-uninstall-confirm.png" width="500" alt="Confirm uninstall">

This also removes all of the app's own settings (password, schedule, recovery email, etc.) — there's nothing left behind to clean up separately.

## Recovering access

If you forget the admin password:
- Use **"Forgot password"** on the login page (4-digit email code or your one-time secret password), or
- On the tablet itself: tap the gear icon in the lock screen's bottom-right corner, then tap the same spot 7 more times within 15 seconds, confirm with "yes"/"да"/"sim", and solve the multiplication challenge. This resets the password on the spot and also opens a full local Admin panel — no network required.

## Home Assistant integration

The dashboard only shows *current* state (locked or not, bonus active or not) — it doesn't keep history. If you want a graph of screen-on time over the week, an automation ("notify me if the tablet's screen is on past bedtime even though it's not locked"), or just a tile on your existing smart-home dashboard, that needs to live in Home Assistant.

This is deliberately a narrow, honest feature: it answers "has the screen been physically on, and for how long today" — not whether the app currently considers it locked (Home Assistant can already infer that from your own schedule), and not detailed app-usage/interaction data (that would need a separate Android permission granted by hand on the tablet). It's also pull-only: the tablet never calls out anywhere itself, Home Assistant just polls a small JSON endpoint. If the tablet is off your home network, Home Assistant gets a timeout on its own side — nothing on the tablet retries or loops trying to reach it.

1. In the dashboard's **Usage tracking (Home Assistant)** card, click **Enable usage tracking**. A URL with a private token appears — copy it.
2. Add to Home Assistant's `configuration.yaml` (or the equivalent via the UI):

   ```yaml
   binary_sensor:
     - platform: rest
       name: "Kid's tablet screen on"
       resource: "http://<tablet-ip>:8080/api/usage?token=<token-from-dashboard>"
       value_template: "{{ value_json.screen_on }}"
       device_class: occupancy
       scan_interval: 30
       timeout: 5

   sensor:
     - platform: rest
       name: "Kid's tablet screen time today"
       resource: "http://<tablet-ip>:8080/api/usage?token=<token-from-dashboard>"
       value_template: "{{ value_json.seconds_today }}"
       unit_of_measurement: "s"
       scan_interval: 30
       timeout: 5
   ```

3. Restart Home Assistant (or reload the REST integration). `seconds_today` resets at local midnight on the tablet.

If the token ever leaks, hit **Regenerate token** in the dashboard and update the URL in your config — the old token stops working immediately.

## Building from source

```
./gradlew assembleDebug      # unsigned debug build, installable as-is
./gradlew assembleRelease    # release build; unsigned unless keystore.properties is set up
```

Requires **JDK 17** (Gradle 8.9 does not run on newer JDKs — point `JAVA_HOME` at a JDK 17 install).

To produce a signed release build, create `keystore.properties` in the project root (gitignored, never commit this):

```
storeFile=/path/to/your.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Every future release must be signed with the **same** keystore, or Android will refuse to install it as an update over a copy someone already has — keep that keystore somewhere durable.

## License

[MIT](LICENSE) — use it, modify it, share it.
