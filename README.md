# Empty Log

Offline Android app for logging **Empty Location Times** during order picking.
Runs on Android 7.0 (API 24) and newer. It has no internet permission, so all data stays on the phone.

## How it works
1. Press **START** as soon as you find an empty location and request the PR. The timer starts counting at that moment.
2. While the timer runs, type the location: aisle, position, then tap **P / PA / PB / PC / PD**
   (P = standalone location, PA–PD = shelf levels). Examples: `5-226-P`, `7-334-PB`.
3. Press **STOP** when the PR has arrived and you're ready to pick again.
4. The main screen shows today's total lost time. **All days** shows the daily stack, and you can tap a day to see its logs.
5. Tap any log to fix its location or delete it.

Only one timer can run at a time. It's saved the moment you press START, so it survives
the screen locking, the app being closed or the phone restarting.

## Build & install
1. Open this folder in **Android Studio** (File → Open). Let Gradle sync. If Studio offers to upgrade
   the Android Gradle Plugin, that's fine to accept.
2. On the phone: Settings → About phone → tap *Build number* 7 times → Developer options → enable **USB debugging**.
3. Plug in the phone, select it in the device dropdown and press **Run ▶**.

To get an APK you can copy to the phone instead: Build → Build App Bundle(s) / APK(s) → Build APK(s).

## Project layout
- `app/src/main/java/com/worktools/emptylog/MainActivity.kt`: all screens (Jetpack Compose)
- `LogDb.kt`: local SQLite storage
- `Format.kt`: location format rules and time formatting
