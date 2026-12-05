# Parent's Guide

Everything below happens in the web dashboard — open it from any phone, tablet, or computer on the same Wi-Fi network as the kid's tablet (see the main [README](../README.md) for first-time setup). Screenshots here are illustrative (generated from the real app, not necessarily today's exact text), but every control shown is the real thing.

## Contents

- [Setting up a daily schedule](#setting-up-a-daily-schedule)
- [Granting bonus time](#granting-bonus-time)
- [Quick lock — lock the tablet right now](#quick-lock--lock-the-tablet-right-now)
- [Unlocking early](#unlocking-early)
- [Lending the tablet to someone else](#lending-the-tablet-to-someone-else)
- [Customizing the lock screen](#customizing-the-lock-screen)
- [Changing the app icon](#changing-the-app-icon)
- [Recovering access if you forget the password](#recovering-access-if-you-forget-the-password)
- [Setting up email alerts](#setting-up-email-alerts)
- [Changing the interface language](#changing-the-interface-language)
- [Easier address (mDNS)](#easier-address-mdns)
- [Updating the app over Wi-Fi (OTA)](#updating-the-app-over-wi-fi-ota)
- [Home Assistant integration](#home-assistant-integration)
- [Troubleshooting](#troubleshooting)

## Setting up a daily schedule

This is the core feature: allowed hours per day, outside of which the tablet locks itself automatically — no action needed once it's set.

1. Open the **Schedule** card and click **Edit schedule**.
2. Tick the days you want restricted, and set a start/end time for each. A day left unticked has no restriction at all — the tablet is always usable that day.
3. Save. The schedule takes effect immediately; if the current time already falls outside an allowed window, the tablet locks right away.

<img src="images/guide/schedule.png" width="420" alt="Schedule card showing allowed hours per day">

You can also set a custom message shown on the lock screen specifically when the schedule — not a quick lock — is what's locking the tablet, either by typing one or picking a saved template.

## Granting bonus time

For the one-off "ten more minutes" situation, without touching the schedule itself.

1. On the **Bonus time** card, enter how many extra minutes to grant and click **Grant bonus time**.
2. The tablet stays unlocked for that long even if the schedule says it should be locked right now. A live countdown shows both on this card and as a badge at the top of the dashboard.
3. Changed your mind? **Cancel bonus time** removes it immediately — the tablet then falls back to whatever the schedule says *right now* (locked or not).

<img src="images/guide/bonus.png" width="420" alt="Bonus time card with an active countdown and cancel button">

Granting bonus time also cancels an active quick lock, and vice versa — the two are mutually exclusive, so you never end up with a stale countdown badge that doesn't match reality.

## Quick lock — lock the tablet right now

For "enough for today" moments that have nothing to do with the schedule.

1. On the **Quick lock** card, optionally type a custom message (or pick a saved template).
2. Pick a duration: a preset (10/15/30/60 minutes), a custom number of minutes, or the default — **until the schedule unlocks or you unlock it manually**, which is the right choice for "that's it for today."
3. Click **Lock now**. The tablet locks within moments, showing your message.

<img src="images/guide/quicklock.png" width="420" alt="Quick lock card with message, duration dropdown, and Lock now button">

## Unlocking early

Two separate "Unlock" buttons exist, and they both mean the same thing: lift whatever is currently locking the tablet, *including* the schedule itself if that's the actual cause.

- **From the dashboard**: the **Unlock** button on the Quick lock card.
- **On the tablet itself**: the local Admin panel, reached through the recovery gesture (see below) — useful if the dashboard isn't reachable.

If the schedule itself would otherwise re-lock the tablet immediately, unlocking grants an automatic bonus-equivalent window until the schedule's own next boundary, and the dashboard shows a clear "Unlocked outside schedule" badge so you always know the tablet isn't just following its normal schedule right now (see [Troubleshooting](#troubleshooting)).

## Lending the tablet to someone else

For "grandma wants to show the kid something" — turn off every restriction temporarily, not forever.

1. On the **Hand off to someone else** card, click **Disable everything**.
2. All restrictions — schedule, quick locks, everything — stop applying immediately.
3. When you're ready, the same button becomes **Re-enable restrictions** — click it to go back to normal.

<img src="images/guide/handoff.png" width="420" alt="Hand-off card in the disabled state, showing Re-enable restrictions">

## Customizing the lock screen

Background color, text color, and font for the screen shown while locked.

1. Open **Lock screen appearance**, pick colors and a font.
2. Click **Save appearance** — any currently-visible lock screen updates immediately, not just the next time it locks.

<img src="images/guide/appearance.png" width="420" alt="Lock screen appearance card with custom colors and font">

<img src="images/guide/lock-screen.png" width="420" alt="A real lock screen, showing the forced message, a neutral fallback line, and a live countdown">

The lock screen itself (above) shows your message, a countdown when one applies (the last hour of a schedule lock, or the whole duration of a quick lock with a set time), and a neutral fallback line instead of a misleading "back at HH:MM" whenever the schedule won't actually resume locking right after.

## Changing the app icon

A handful of alternate colors for the home-screen icon, if you'd rather it not stand out.

1. Open **App icon**, pick a color, click **Save icon**.
2. No reinstall needed — it switches live.

<img src="images/guide/app-icon.png" width="420" alt="App icon picker with five color options">

> Some tablet launchers (notably Amazon's Fire OS launcher) cache home-screen icons aggressively and may not visually refresh right away even though the switch itself takes effect immediately — the app always launches correctly through whichever icon is selected regardless.

## Recovering access if you forget the password

Three independent ways in, so you're never locked out of your own tablet:

1. **From the login page**: click **Forgot password**, and choose either a 4-digit code emailed to your recovery address, or the one-time secret password you were emailed when recovery email was first set up.
2. **On the tablet itself, fully offline**: tap the gear icon in the lock screen's bottom-right corner, then the same spot 7 more times within 15 seconds, confirm, and solve the age-scaled multiplication challenge shown. This resets the password on the spot and opens a local Admin panel — no network needed at all.

The offline path exists specifically for "the Wi-Fi is down" or "I never set up email" situations.

## Setting up email alerts

Enables both password recovery by email and a notification if someone repeatedly fails to log in.

<img src="images/guide/email.png" width="420" alt="Recovery email card with email and Resend API key fields">

1. Open the **How do I set this up?** details inside the **Recovery email** card for step-by-step instructions on getting a free [Resend](https://resend.com) API key scoped to "Sending access" only (genuinely send-only — it can't read anything).
2. Enter your email and the key, then **Save**. Use **Send test email** to confirm it actually works before relying on it — it tests whatever combination of saved and freshly-typed values you currently have in the fields.

## Changing the interface language

Changes both the lock screen *and* the entire web dashboard — English, Russian, or Portuguese.

<img src="images/guide/language.png" width="420" alt="Lock screen language dropdown">

Switching keeps any custom message/template you've written untouched, and only translates the *standard* built-in templates to the new language's equivalent.

## Easier address (mDNS)

Reach the dashboard as `<name>.local:8080` instead of typing an IP address.

<img src="images/guide/mdns.png" width="420" alt="mDNS card, enabled, with the resulting local address">

Off by default. Handy once your router's assigned IP for the tablet changes and you don't want to go find it again.

## Updating the app over Wi-Fi (OTA)

Push a bugfix build without taking the tablet away from your kid.

<img src="images/guide/ota.png" width="420" alt="OTA update card, off by default">

Off by default, and even once enabled, pushing a build requires *both* an active logged-in dashboard session *and* a fresh one-time token emailed to your recovery address — a stolen password alone can't push arbitrary code to the tablet.

## Home Assistant integration

**What it's for:** the dashboard only shows *current* state — locked or not, bonus active or not. If you want history (a graph of screen-on time over the week), automations ("notify me if the tablet is on past 10pm even though it's not locked"), or just a tile on your existing smart-home dashboard, that needs to live in Home Assistant, not here. This feature answers one simple, honest question for Home Assistant to poll: **has the screen been physically on, and for how long today** — not whether it's "locked" (which Home Assistant can already infer from your schedule) and not detailed interaction/app-usage data (that would need a separate Android permission granted by hand).

<img src="images/guide/home-assistant.png" width="420" alt="Usage tracking card with the generated endpoint URL and token">

1. Open **Usage tracking (Home Assistant)** and click **Enable usage tracking**.
2. Copy the generated URL (it includes a private token) into a Home Assistant REST sensor/binary_sensor pointed at it — see the [README](../README.md#home-assistant-integration) for a ready-to-paste example.
3. **Regenerate token** any time if you think it's leaked; the old one stops working immediately.

This is pull-only by design: the tablet never calls out anywhere by itself, Home Assistant simply polls the endpoint. If the tablet is off your home network, Home Assistant just gets a timeout on its own side — nothing on the tablet retries or loops trying to "phone home."

## Troubleshooting

**The tablet shows "Disconnected — tablet unreachable."**
The dashboard polls the tablet every 30 seconds; this badge means the last poll failed — usually because the tablet is off Wi-Fi, asleep in a way that drops the connection, or the web panel was turned off from the tablet's local Admin menu. It clears itself automatically once the tablet is reachable again; no action needed on the tablet's end to "fix" a dropped session.

<img src="images/guide/badge-disconnected.png" width="420" alt="Disconnected badge shown on the dashboard">

**The tablet shows "Locked outside schedule" or "Unlocked outside schedule."**
This means the *real* lock state disagrees with what the schedule alone would say right now — almost always because a quick lock, bonus grant, or manual unlock is currently overriding it. It's informational, not an error: check the Bonus time / Quick lock cards to see what's actually in effect.

<img src="images/guide/badge-mismatch.png" width="420" alt="Status-mismatch badge shown on the dashboard">

**The tablet didn't lock/unlock exactly when expected.**
Check the **Bonus time** and **Quick lock** cards first — an active bonus grant overrides the schedule entirely (by design, see above), which is the single most common reason a schedule boundary appears to have been "missed."

**I can't reach the dashboard at all.**
Confirm the device you're browsing from is on the *same* Wi-Fi network as the tablet (this is a local-only panel, by design — see the security note in the main README), and that the web panel hasn't been turned off from the tablet's own local Admin menu (the only way to turn it back on is physically, from the tablet).
