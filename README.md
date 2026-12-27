# LittleLock
<!-- Updated for v1.0.0 release -->

**Kids parental control launcher with Discord webhook notifications.**

LittleLock is an Android launcher that replaces the default home screen on a child's device. It locks the device into a curated set of allowed apps and sends real-time notifications to a Discord channel whenever the child tries to open a blocked app or attempts to exit the launcher.

---

## Screenshots

| | |
|---|---|
| ![The child's home screen](docs/screenshots/01-home.png) <br> **Home** - only the apps the parent allowed, on the child's own wallpaper | ![Choosing who is playing](docs/screenshots/02-picker.png) <br> **Several children** - each with their own apps, look and limits |
| ![The bedtime countdown](docs/screenshots/03-bedtime-countdown.png) <br> **A gentle bedtime** - a clock counts down the last 10 minutes, with a reminder at 5 and 1 | ![The last minute](docs/screenshots/04-last-minute.png) <br> **The last minute** - the clock waits in a corner while the screen dims and the sound fades |
| ![Good night](docs/screenshots/05-good-night.png) <br> **Bedtime** - everything is off until morning; a parent can still open it | ![The parent PIN](docs/screenshots/06-pin.png) <br> **Parent PIN** - growing lockouts stop guessing |
| ![Screen time settings](docs/screenshots/07-screen-time.png) <br> **Screen time** - daily limit, school-night and weekend bedtimes | ![Visitor Wi-Fi](docs/screenshots/08-visitor-wifi.png) <br> **Visitor Wi-Fi** - hold the lock button for 3 seconds on a sleepover |

<sub>Drawn by `StoreScreenshots` (see Build Instructions) on a 1920 x 1200 tablet; the children and apps are made up.</sub>

---

## Features

- **App Locking** — Replaces the system launcher so only whitelisted apps can be opened
- **Discord Webhook Notifications** — Instant alerts to a Discord channel when blocked apps are launched or the launcher is exited
- **PIN Protection** — A 4-digit PIN locks the settings screen, preventing kids from changing the configuration
- **Accessibility Monitoring** — Detects when accessibility services are disabled (e.g. by a child trying to bypass the lock)
- **Boot Receiver** — Automatically re-applies the lock after device reboot
- **Daily Summary Reports** — Sends a daily digest to Discord listing every app used, for how long and how often (kept on the tablet, so a day offline is still complete)
- **Bedtime Lockdown** — Locks every night between a start time and a morning wake-up time you choose (e.g. 8 PM to 7 AM), with optional separate weekend times for Friday and Saturday nights; a parent can extend playtime from the lock screen with the PIN
- **Wrong-PIN Alerts** — Discord note when a wrong PIN is typed, saying if it happened during bedtime
- **In-app Updates** — Parent Settings → App updates checks this repo's latest GitHub release and installs it
- **No External Servers** — All data stays on-device; the only outbound calls are your Discord webhook and GitHub (for update checks)
- **No Ads** — Zero advertising, zero tracking
- **No Paywall** — Completely free and open-source

---

## Installation

### Building from Source

1. **Prerequisites**
   - Android Studio (latest stable)
   - JDK 17 or later
   - Android SDK with API level 34 (Android 14)

2. **Clone and Open**
   ```bash
   git clone https://github.com/geoguy89/littlelock.git
   cd littlelock
   ```
   Open the project in Android Studio.

3. **Build the Release APK**
   ```bash
   ./gradlew assembleRelease
   ```
   The signed release APK will be at:
   ```
   app/build/outputs/apk/release/LittleLock-release.apk
   ```

### Installing the APK

1. **Enable Unknown Sources** on the child's device:
   - Settings → Security → Allow installation of apps from unknown sources

2. **Transfer the APK** to the device (USB, email, cloud storage, etc.)

3. **Install** by tapping the APK file

4. **Grant Required Permissions**:
      - **Accessibility** — Monitors for bypass attempts
   - **Draw over other apps** — Shows the lock overlay
   - **Boot completed** — Re-applies lock after reboot

5. **Set as Default Launcher**:
   - Settings → Apps → Default apps → Home app → Select LittleLock

---

## Usage

### Setting Up Discord Webhook

1. In your Discord server, create (or select) a channel for LittleLock notifications
2. Right-click the channel → **Edit Channel** → **Integrations** → **Webhooks**
3. Click **New Webhook**, give it a name (e.g., "LittleLock"), and copy the **Webhook URL**
4. Open LittleLock → **Settings** → paste the webhook URL
5. Toggle notifications on for the events you want to track

### First run: PIN, allowed apps, home screen

1. Install LittleLock and open it. It asks a parent to **set a 4-digit PIN** (typed twice).
2. Parent settings open. Under **Children on this tablet** tap **Edit**, then **Choose allowed apps**, and tick the apps
   your child may use. Only those show on the home screen - nothing else, not Settings or the Play Store (they're marked
   if you do tick them). The same screen sets their name, picture, colours and wallpaper.
3. Tap **Make LittleLock the home screen** and pick LittleLock, so the Home button always comes back here.
4. Tap **Turn on blocking (Accessibility)** and switch LittleLock on: then any app that isn't allowed (opened from a
   notification, for example) goes straight back to the home screen.
5. Tap **Done - lock again**.

### Getting back into parent settings

Tap the **lock** at the top of the home screen and enter the PIN. Five wrong PINs in a row lock the pad for 30
seconds. Parent settings lock again when you leave them (or after 10 minutes away from them).

### Leaving kid mode

In parent settings tap **Turn kid mode off**: nothing is blocked any more, every app is shown, and Android asks which
home app to use. **Turn kid mode on** brings it back.

---

## Privacy

- **No external servers** — LittleLock does not connect to any of its own servers
- **No ads** — Zero advertising of any kind
- **No paywall** — Completely free, forever
- **No tracking** — No analytics, no telemetry, no data collection
- **Discord only** — The only outbound network call is to your own Discord webhook URL
- **Open source** — Full source code available for audit

---

## Build Instructions

The screenshots above are drawn by a test, on a tablet-sized screen, without a device:

```bash
LL_SCREENSHOTS=$PWD/docs/screenshots ./gradlew testDebugUnitTest --tests '*StoreScreenshots*'
```

### Quick Build

```bash
./gradlew assembleRelease
```

### Release signing

Every release must be signed with the **same** key, or a new APK won't install over the old one. The key never goes
in the repo: the build reads it from environment variables or Gradle properties (for example in
`~/.gradle/gradle.properties`):

| Name | What |
|------|------|
| `LITTLELOCK_KEYSTORE_PATH` | path to the keystore file |
| `LITTLELOCK_STORE_PASSWORD` | the keystore password |
| `LITTLELOCK_KEY_ALIAS` | the key's alias (default `littlelock`) |
| `LITTLELOCK_KEY_PASSWORD` | the key's password (default: the keystore password) |

Without them a release build is debug-signed (the build says so) - fine for testing only.

On GitHub Actions the keystore comes from repository secrets: `LITTLELOCK_KEYSTORE_BASE64` (the keystore file,
base64-encoded) plus `LITTLELOCK_STORE_PASSWORD`, `LITTLELOCK_KEY_ALIAS` and `LITTLELOCK_KEY_PASSWORD`.

### Run Tests

```bash
./gradlew testDebugUnitTest      # or, on Windows, the full health check: tools\check.ps1
```

### Static Analysis

```bash
./gradlew detekt
./gradlew ktlintCheck
```

---

## License

This project is provided as-is for personal, non-commercial use.

---

## Acknowledgments

Built with:
- **Kotlin** — Primary language
- **Android SDK** — Platform APIs
- **Discord Webhooks** — Notification delivery

## Lockdown (kiosk) mode - the strong lock, for tablets

LittleLock can send a child back from other apps and close the notification pane by itself (the Accessibility service), but
on a tablet - a Kindle Fire in particular - the only complete lockdown is Android's own *lock task* mode. It removes the
notification pane and quick settings, the Home and Recents buttons, and lets only the apps you allowed start. It needs LittleLock
to be the **device owner**, which is set once from a computer:

1. On the tablet turn on USB debugging (Settings > Device options > tap the serial number seven times > Developer options). On some
   tablets remove added accounts first.
2. Connect it to a computer and run: `adb shell dpm set-device-owner com.littlelock.app/.DeviceAdminReceiver`
3. Open LittleLock > parent settings > *Lock the tablet down*. LittleLock is now the permanent home app (no "choose a launcher" step).

The parent PIN lifts the lockdown while you are in parent settings and puts it back when you leave. *Give up device owner* in the same
card returns the tablet to normal. Without this step LittleLock still works, with the weaker accessibility-based lock.

## Wallpapers

Pick a colour, a photo, or one of the cartoon animals in parent settings. The animals are drawn by `tools/gen_wallpapers.py`
(run it to regenerate `res/drawable/wp_*.xml`; `--preview DIR` writes PNGs to look at).

## Screen time, "Time's up", and the Discord remote

In parent settings, **Screen time** sets a daily limit (5 minutes to 4 hours), lets you **Lock now**, and **Extend time…** until a clock time you
choose. When time is up the apps the child was using are closed and a full-screen colourful *Time's up* page covers everything - Home leads
there, not to the apps. On that page the **Parent** button asks for the PIN and then *what time the tablet should lock again*; until then it is
open and at that time the page comes back.

**Remote control (Discord)** is optional and uses *your own* Discord bot, so nothing goes through anyone else's server: create a bot at
discord.com/developers, turn on its *Message Content Intent*, add it to a private channel where it can read and post, then paste the bot token,
the channel id and your own Discord user id into parent settings. Post commands in that channel from your phone: `status`, `lock`, `unlock`,
`extend 30`, `extend 1h`, `extend until 8:30pm`, `limit 90`, `limit off`, `reset`, `volume 40`, `volume lock`, `mute`, `volume off`. Only the user ids you list are obeyed; the tablet checks the
channel about every 30 seconds and answers in the channel.

## Layout and photos

*Layout* centres the apps on the screen however many you chose: at the size you picked, or *Fill the screen* for the biggest tiles that still fit.
Wallpapers: ten cartoon animals (drawn in code, `tools/gen_wallpapers.py`), eighteen built-in CC0 / public-domain photos (credits in
`app/src/main/assets/PHOTO_CREDITS.txt`), colours, or a picture of your own. While another app (or the tablet's own home screen) comes up in kid
mode, an opaque rainbow cover hides it at once, so pressing Home repeatedly never lets a tap through.

## 1.6.0

- **Bedtime lockdown** (on by default): every night everything is off from 8:00 PM for 6 hours. Start time and length are adjustable in Settings > Screen time, or from Discord (`bedtime 9pm 8h`, `bedtime off`). A parent can still extend with the PIN or `extend 30`.
- **Accent colour**: pick the colour of the top bar, buttons and headings (Settings > Make it theirs).
- **Layout**: adjustable spacing between apps, and the block of apps can sit at the top, middle or bottom.
- **Monkey wallpapers**: nine CC0 monkey/orangutan photos and a cartoon monkey (credits in `assets/PHOTO_CREDITS.txt`).
- The rainbow "Hold on" cover is gone; the cover is now a plain dark screen with no words.

## 1.6.1

- Coming back to the LittleLock home screen locks the parent session again automatically (no manual relock).

## 1.6.2

- Much wider app spacing steps (up to Huge); default stays 10 dp.
- Wallpaper photos are shown less blown-up: a soft copy fills what the picture does not reach; they keep their native resolution.
- The accent colour now also fills the strip behind the navigation buttons at the bottom, on the home screen, the time-up/bedtime page and the PIN pad.
- Screen timeout inside LittleLock: the screen goes to sleep after 1/2/5/10 minutes without a touch (default 2; or never). The time-up page no longer keeps the screen on.

## 1.6.3

- Discord: the test message now says exactly what is wrong (wrong token / bot not in the channel / wrong channel id), and checks that the bot can read the channel.
- Discord remote: you can list yourself by user name as well as numeric id.
- Usage update posted to the Discord channel every 1/2/4/8 hours (default 2), only when the tablet was used.

## 1.6.4

- The accent colour now also colours the system navigation bar itself (status bar and navigation buttons), not only the strip drawn by the app.

## 1.6.5

- Bedtime ends on the clock, always: an extension only opens the tablet for its own time and never moves the morning end of the lockdown (now covered by a test).
- If the bedtime / time-up page is still showing when the lock ends (the tablet slept through it), LittleLock now brings the apps back on its own within seconds, and again the moment the screen wakes.

## 1.6.6

- Step-by-step Discord bot instructions in Settings (Developer Portal > OAuth2 > URL Generator, tick "bot", View Channels / Send Messages / Read Message History).
- The Discord webhook, the notification choices and the remote-control bot now sit together in Settings.
- New Discord command `usage` (also `stats`): today's used time, time left, apps opened and the lock state, whenever you ask.

## 1.21.1 - turning the tablet no longer closes the game

- Turning the tablet makes Android redraw its taskbar, which belongs to the tablet's own launcher - LittleLock took that for the child opening the launcher and sent them home, closing the app they were in. Only an app's own screen counts as "an app opened" now: system windows of other apps (the taskbar, the navigation bar, floating overlays) and bare layout redraws are never sent home. Recents and other launchers' home screens still are.

## 1.21.0 - LittleLock keeps itself switched on

- **Self-repair**: if LittleLock's accessibility service gets switched off (the volume-key accessibility shortcut, a force stop, a crash), LittleLock switches it back on by itself and tells the parent in Discord ("🛠 LittleLock repaired itself"). It checks when its screens come up, after a restart or an update, and every 15 minutes - even while the service is off.
- **No accessibility shortcut**: LittleLock takes itself out of Android's accessibility shortcuts (holding both volume keys, the floating accessibility button), so they can't switch it off.
- Both need Android's WRITE_SECURE_SETTINGS, granted once from a computer: `adb shell pm grant com.littlelock.app android.permission.WRITE_SECURE_SETTINGS` (the same step as the web filter). Settings > Accessibility and `settings` in Discord say whether self-repair is on.

## 1.20.2 - the Discord remote and bedtime keep working

- **Discord commands no longer stop being answered**: every Discord call now ends within 30 seconds, and a check that hangs anyway (a network changing in the car, say) is started over after 90 seconds - before, one hung check stopped the remote until LittleLock restarted, while sending from the tablet still worked.
- **Bedtime closes what's really on the screen**: while the tablet is locked, LittleLock looks every 5 seconds at the app actually in front (not only the last window it heard about) - a video still showing is paused and the good-night page put back over it.
- **One failing part can't stop the rest**: each part of the 5-second check runs on its own; a part that fails is listed by `log` in Discord and reported as a "LittleLock problem" note (at most once an hour).
- **"LittleLock isn't watching"**: when the home screen or bedtime page is up in kid mode but LittleLock's accessibility service isn't running (so nothing is blocked and Discord gets no answers), the parent gets a Discord note saying how to turn it back on.

## 1.20.1 - typing no longer sends the child home

- **The keyboard is always recognised**: LittleLock knows every installed keyboard (and the default one), not only what Android listed at that moment - an empty or failed answer used to make every keyboard pop-up count as a blocked app for a whole minute. Any window Android marks as a keyboard (emoji, clipboard, suggestions) is let through, whichever app draws it.
- **LittleLock's own overlays no longer make it forget the app in use**: when the Back / Home bar, the bedtime clock or a toast appeared, LittleLock briefly thought it was back on its home screen - so the next pop-up of the app in use (autofill or password suggestions while typing, a sign-in, a Play Store sheet) was sent home.
- Android's smart-text helper (suggestions and copy / paste while typing) is let through while an allowed app is in use.

## 1.20.0 - wrong PINs while the tablet is open cost today

- **Today, not tomorrow, while it's open** (on by default): a wrong parent PIN typed while the tablet is still open takes its time off **today** - tonight's bedtime moves earlier (and the tablet locks at once if that time has passed), or, with the penalty taken off the daily limit, it's used up now. Wrong PINs typed while it's locked still cost tomorrow. The line under the keypad, the final message and the Discord report say which day. Settings > PIN pad & wrong PINs, or `penalty today on` / `penalty today off`. `penalty clear` gives today's time back too.
- The standard first warning no longer says "tomorrow" (it can be either day now).

## 1.19.0 - the penalty comes off bedtime

- **Wrong-PIN penalty comes off tomorrow's bedtime** (the new default): each wrong try moves tomorrow's lockdown earlier by its time - with an 8:00 PM bedtime and 30 min / 1 h: 7:30 PM after the 2nd try, 6:30 PM after the 3rd, 5:30 PM after the 4th (on Fridays and Saturdays it comes off the weekend bedtime). The bedtime countdown runs before the earlier time and `status` shows it. The final message says "Tomorrow the tablet locks down at 5:30 PM instead of 8:00 PM", and `{lock}` puts that time in your own wording.
- **Or off the daily limit**: Settings > PIN pad & wrong PINs > "Take the penalty off", or `penalty from limit` / `penalty from bedtime` in Discord. If the chosen one isn't set up, the other is used, so a penalty always does something.
- Discord's wrong-PIN reports say what the penalty does tomorrow ("tomorrow's bedtime starts 1 h 30 min early: it locks down at 6:30 PM instead of 8:00 PM").

## 1.18.1

- **PIN pad & wrong PINs in Settings**: a new card under Parental controls has everything Discord can set - show or hide the lock button, the wrong-PIN penalty on or off, the minutes for the 2nd try and each try after, how many tries before the final message, your own warning and final message (empty: the standard ones), and "Forgive: nothing comes off tomorrow" (which also turns the PIN pad back on).

## 1.18.0 - a message on the screen

- **Send a message to the tablet**: `say Dinner's ready - come downstairs!` in Discord puts a big card over whatever the child is doing (in your own words, capitals and emoji kept), pauses what was playing, and takes every touch until OK is tapped - OK works after 3 seconds, so it gets read. You hear back in Discord when it was seen. Sent while the screen is off, it's waiting when the tablet is next used (even after a restart).

## 1.17.1 - attempt limit

- **Four tries, then a final message**: during a lock the PIN pad now allows 4 wrong tries (was 3). With the wrong-PIN penalty on, the 4th wrong parent PIN of the day brings up a final message - "Attempt limit reached. You've been penalized 2 h 30 min: tomorrow you'll only have 1 h 30 min of play time instead of 4 h; if you start playing at 7:00 AM, the tablet shuts off at 8:30 AM. The only person to blame is you - and your parent has been told." - and the PIN pad is off until the new day (`pin reset` turns it back on). The parent gets the total in Discord.
- Discord: `penalty limit 4` (2 to 10 tries), `penalty final Your words` with {penalty} {left} {start} {end} filled in, `penalty final default`. `penalty` shows the final message as it would read.

## 1.17.0 - next lock, hidden parent button, wrong-PIN penalty

- **When does it lock next?** `status` now says, while the tablet is open, when it locks next and why - bedtime, the daily limit running out, or the end of an extension: "Next lock: 8:00 PM - bedtime (in 1 h 20 min)".
- **Hide the parent button** (Discord, off by default): `parent button off` takes the lock button away, so the child sees no way into the PIN pad. The parent still gets in on the tablet by holding the empty corner for 10 seconds (it works offline too); holding it 3 seconds still opens visitor Wi-Fi. `parent button on` brings it back.
- **Wrong-PIN penalty** (Discord, off by default): `penalty on`. The first wrong parent PIN of the day brings up a warning the child has to close; each further wrong try that day takes time off **tomorrow's** daily limit - 30 minutes, then 1 hour for every try after (`penalty 30 60` to change). `penalty message Your own words` sets the warning (`penalty message default` for the standard one), `penalty clear` forgives, `penalty` shows it all.
- **Every wrong PIN in Discord, with the digits typed**, which pad it was, what the tablet was doing, and any lockout or penalty it brought. `pin tries` lists the digits too.

## 1.16.4

- **Ads blocked** (with the web filter on - on by default): the tablet now looks names up through AdGuard's free family filter instead of CleanBrowsing's. It blocks the same adult sites and keeps safe search and YouTube's restricted mode, and also blocks the advertising networks games load from, so most in-game ads don't load. Settings > Tablet > "Block ads too", or `ads on` / `ads off` / `ads` in Discord. Tablets with the filter on switch over by themselves within a minute of updating.

## 1.16.3

- **Subway Surfers (and other games) start again**: the Play Store sheet a game opens as it starts (an "update" or "get this app" pop-up) is let through while that game is in use. The Play Store itself, and its screens for paying, are still sent home - a game can't be used as a way into the store. The game stays the app in use while the pop-up shows, so the Google pop-up that follows is let through too.

## 1.16.2

- **"Why did it close?"**: LittleLock remembers the last windows it sent back home - which app, which of its screens, and what the child was using at the time. Send `log` in Discord to see them (handy when an allowed game closes as it starts: it shows what the game tried to open).

## 1.16.1

- **New games no longer bounce back to LittleLock**: the windows an allowed app opens on purpose - Android's permission questions ("Allow notifications?" on a game's first start), Google sign-in and Google Play Games - are let through while that app is in use. From the home screen they are still sent back, and the Play Store never is.

## 1.16.0 - a gentle bedtime

- **Warning before the lock** (Settings > Screen time, on by default): 10 minutes before bedtime (or before the daily limit or an extension runs out) a clock fades in, big, in the upper middle of the screen - a moon in a ring that empties as the time runs down, and the minutes left - then shrinks up into the top left corner, small and a little see-through. At 5 minutes and at 1 minute it comes back to the middle with a friendly note under it, then returns to its corner. In the last minute it counts the seconds, the screen slowly dims and the sound fades down; in the last seconds the screen goes nearly dark and the good-night page fades in out of it. Everything fades in and out - nothing pops - and none of it can be touched, so games and videos carry on underneath.
- When the tablet locks, whatever was playing is paused, and the volume goes back to where it was before the fade - nothing starts muted the next day.

## 1.15.3

- **The lock button is back on the bedtime page**: LittleLock's own screens now leave room for its Back / Home bar, which had been covering the bedtime page's lock button (and the bottom of the home screen). On its own screens the bar is its slim height, since Android's bar is hidden there.

## 1.15.2

- **Clear apps on tablets that hide Recents**: the shade guard no longer closes Recents while "Clear apps" is working in it (on some tablets Recents looks like the notification shade to it - that made it flicker shut). Where Recents still can't be read, the app cards are swiped up and away as a finger would. The Discord report when it fails now says what came to the front and which windows could be read.

## 1.15.1 - taskbar, clear apps, brightness

- **Clear apps really clears**: Recents is no longer hidden behind a cover while LittleLock works in it (the cover hid it from LittleLock as well, so "Clear all" was never found). It now presses "Clear all" (bringing it into view first), or closes each app card where there is no such button. If neither works on a tablet, the parent gets a Discord note describing what Recents showed, to fix it with.
- **Brightness slider** (Settings > Tablet, under "Hide the taskbar"): a sun and a slider at the right end of the Back / Home bar change the screen's brightness. Android needs "Modify system settings" allowed for LittleLock once (turning the option on opens that page); with the device-owner role it isn't needed. The bar now always shows on LittleLock's own screens, so the slider is there on the home screen too.
- **No taskbar on the home screen**: with "Hide the taskbar" on, LittleLock's home and bedtime screens ask Android to hide its own bar and taskbar altogether - so they stay hidden even if Android briefly closed LittleLock to free memory for a big game (which took LittleLock's bar away with it). Coming back home also puts LittleLock's bar back at once.
- **The taskbar stays covered**: the Back / Home bar now also covers Android 14's floating taskbar (which hovers above the bottom edge and spans only the middle), and it no longer shrinks once a taskbar has shown, so the recent-app icons can't peek out above it.
- **The Back / Home bar steps aside in full-screen games**: when a game (Fortnite, say) hides Android's own bar, LittleLock's bar hides too, so it no longer covers the game's buttons. A swipe up from the bottom edge brings Android's bar back - and LittleLock's over it, with Back and Home.

## 1.15.0 - visitor Wi-Fi, clear apps

- **Visitor Wi-Fi** (Settings > Tablet, on by default): on a sleepover, the other adult **holds the lock button for 3 seconds** (on the home screen or the bedtime page) and gets one screen only - a Wi-Fi name and password. No PIN needed, and no LittleLock or tablet settings are reachable from it. A normal tap still opens the parent PIN pad.
- LittleLock hands the network to Android: silently when LittleLock is the device owner, otherwise Android shows its own small "Save this network?" window, which is let through kid mode for two minutes (nothing else of the Settings app is).
- Discord says when a visitor added a network and the tablet is online (the network name only, never the password).
- **Clear apps button** (Settings > Tablet, off by default): a "Clear apps" button on the home screen closes everything running in the background except LittleLock. With the device-owner role each app is stopped completely and invisibly; otherwise LittleLock opens Recents, presses its "Clear all", and comes back home (on Android 13 and older it also closes the apps' background processes directly).

## 1.14.0 - no taskbar, nothing left running

- **Hide the taskbar** (Settings > Tablet, off by default): on tablets that show a taskbar with recent and favourite apps (like the onn ones), LittleLock covers the whole bottom strip in kid mode with its own **Back** and **Home** buttons - no Recents, no taskbar apps. It follows the taskbar if it grows or comes back, and goes away while the parent is signed in. Best with 3-button navigation.
- **Close apps when Home is pressed** (Settings > Tablet, on by default): back on the LittleLock home screen, the child's apps are stopped and closed to free memory, and apps opened from LittleLock are never kept in Recents.

## 1.13.0 - stops PIN guessing

- **Growing lockouts**: every 5 wrong PINs lock the PIN pad for longer - 1 minute, then 5, 15, and 60 minutes each time. Waiting out a lockout does not start the count over; only the parent's PIN, `pin reset` from Discord, or a whole day with no wrong PIN does. A child's own PIN no longer clears it.
- **Pad off during a lock**: during bedtime (or while locked, or after time is up), 3 wrong PINs turn the PIN pad off until the lock ends - the morning, for bedtime. The tablet says "ask a parent". You can still open it from Discord (`extend 30`, `unlock`) or turn the pad back on with `pin reset`.
- **Fewer, better Discord alerts**: one for the first wrong PIN, one each time the pad locks or turns off, and a summary when the lock ends. `pin tries` lists the last day's wrong PINs.
- **Clock-proof**: lockouts run on the tablet's own running time, so changing the time of day does not end one early.
- **Shuffled PIN pad** (optional, Settings > Tablet): the numbers move every time the pad opens and after each wrong PIN, so nobody learns the PIN by watching.

## 1.12.0

- **Weekend bedtime**: Friday and Saturday nights can have their own bedtime and wake-up time (Settings > Screen time > "Different bedtime on weekends"), e.g. 9 PM to 8 AM, while school nights (Sunday to Thursday) keep the usual times. Off by default, so nothing changes until it is turned on. Works per child too.
- From Discord: `weekend bedtime 9pm to 8am`, `weekend bedtime off` (back to the same times every night); `school nights bedtime 7:30pm to 7am` sets the usual times. `settings` shows both.

## 1.11.0

- **Several tablets in one Discord channel**: give each tablet a name (Settings > Remote control) and put it first: `max lock now`,
  `sam extend 30`, or `all lock now`. Questions (`status`, `usage`, `settings`) are answered by every tablet; a change that names no
  tablet is not done. Every reply and notification says which tablet it is from. A tablet without a name works as before.
- **Apps from Discord**: `allow youtube`, `block youtube`, `allowed` (the list). Only approved apps open; a blocked app closes at once.
- **Web filter** (`filter on`, `filter off`, or Settings > Tablet): the whole tablet uses CleanBrowsing's family DNS, which blocks adult
  sites and puts Google, Bing and YouTube in their safe versions. Needs one command from a computer, once:
  `adb shell pm grant com.littlelock.app android.permission.WRITE_SECURE_SETTINGS` (not needed if LittleLock is the device owner).

## 1.10.0

- **Volume lock** from Discord: `volume 40` keeps the media volume (videos, games, music) at 40% or lower, `volume lock` holds it
  no louder than it is right now, `mute` keeps it silent, `volume off` frees it, and `volume` says where it is. The child can still
  turn it down; turning it up past the lock is undone at once. It applies in kid mode (a parent signed in on the tablet can turn it
  up), is one setting for the whole tablet even with limits per child, and shows in `settings`.

## 1.9.2

- **Screen off stops the media**: when the screen goes off in kid mode, anything playing (YouTube Kids, a video app...) is told to
  stop. A checkbox in Settings > Tablet turns it off. Waking a tablet whose idle time has run out shows the picker / default profile at once.
- The **Device admin** option is gone (the app never needed it). Lockdown (device owner, set up from a computer) is unchanged.

## 1.9.1

- The lock screen (daily limit, bedtime, locked) now offers **Open parent settings** or **Give more time** after the parent PIN,
  so settings never need an extension first.
- An update that fails to install now says why in Settings > Updates (instead of a toast that disappears).

## 1.9.0 - several children on one tablet (profiles)

- **Profiles**: Settings > Children on this tablet > **Add a child**. Each child has their own name, picture, apps, colours,
  wallpaper, app size/layout and (optionally) their own 4-digit PIN. With one child nothing changes; with more, the home screen
  asks **Who's using the tablet?** (a picture and name for each child).
- **A child's PIN is never the parent's** (and never another child's). A profile with no PIN opens with a tap. A child inside
  their own profile has an **Exit** button and **no way into parent settings** - the parent button only shows on the default
  profile and on the picker.
- **Default profile**: the one the tablet goes back to. **Exit** (and the idle return) lead either to the default profile or to the
  picker - the parent chooses. The default profile can be left without a PIN.
- **Idle return**: when nothing has been in use for 30 minutes (home screen, or the screen asleep - choices 10 min to 2 hours, or
  never) the tablet goes back by itself. Watching a show or playing a game is "in use" and is never cut off.
- **Profile pictures**: sixteen cartoon faces (drawn by `tools/gen_avatars.py`) or the parent's own picture, shown beside the name.
- **Order and rows**: Edit > Order and rows moves the apps with arrows and starts a new row where you tick "New row".
- The app blocker follows the child in front: only their apps open; the lockdown (kiosk) lets through everyone's.
- The old single-child settings are carried over as the first profile.
- **Parent override of a PIN**: the parent can set, change or clear any child's PIN in Edit, and the parent's own PIN also opens any
  child's profile (so a forgotten child PIN never locks them out).
- **Screen-time limits**: with several children, Settings > Screen time asks whether limits apply to **the whole tablet** or to
  **each child separately**. Per child, each has their own daily limit, bedtime, lock and extension, and time is counted for the child
  signed in (the picker is never locked; a child's lock shows when they open their profile). The daily-summary time and when the
  day starts stay one setting. Discord commands change the child using the tablet (or the default profile) and say whose.
