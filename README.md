# FocusGuard: screen-time tracker and hard app blocker (Android)

## What it does
- Shows today's screen time and a bar chart of the last 7 days
- Shows usage per app, sorted with your limited apps first
- Lets you set a daily limit per app (15m to 3h) or block an app completely
- **Hard block:** when you reach a limit, the app closes right away and a full-screen wall stays until midnight. There is no snooze.
- **Hard mode:** you can tighten a limit at any time, but loosening or removing one only takes effect tomorrow
- Shows a warning 5 minutes before you reach a limit
- **Reels & Shorts counter:** counts swipes in Instagram, YouTube Shorts, Facebook, Snapchat, Moj, Josh, ShareChat and TikTok
- **Notch pill:** a small black pill around the front camera showing ▶ reels count and time (Off / In reels apps / Always)
- **Encrypted storage:** all data is stored in one AES-256-GCM encrypted file, with the key kept in the Android Keystore. The app has no internet permission.

## Get the APK (no Android Studio needed)
1. Create a new GitHub repository and push this folder to it
2. Open the **Actions** tab. The "Build APK" workflow runs automatically and takes about 3-5 minutes.
3. Open the finished run and download **FocusGuard-apk** (a zip containing `app-debug.apk`)
4. Copy the APK to your phone, install it, and allow "Install unknown apps" when asked

Or open the folder in **Android Studio** and press Run with your phone plugged in.

## First-time setup on the phone
1. Open FocusGuard, tap **Step 1** and switch on Usage Access for FocusGuard
2. Tap **Step 2** and allow **Display over other apps** for FocusGuard
3. Optional but recommended: Settings, then Apps, then FocusGuard, then Battery, then **Unrestricted**, so the phone doesn't kill the blocker

## Honest limits
The blocker can't stop you from turning off its accessibility service or uninstalling the app. That is an Android restriction, and only a device-owner (MDM) app could prevent it. The block only resets at midnight.

## How the reels counter works
FocusGuard uses no Accessibility at all. Every new reel or short starts a new sound player, and Android tells any app when a player starts (never what is playing). While a reels app is open, each new player counts as one video. Videos watched muted are not counted, and pausing then playing again may count once more.

## Code map
| File | Purpose |
|---|---|
| `UsageRepo.kt` | Calculates time per app from raw UsageStats events |
| `LimitStore.kt` | Stores limits and handles the "loosening starts tomorrow" rule |
| `GuardService.kt` | Background service: app blocking, reels counting from audio players, notch pill (no Accessibility) |
| `BootReceiver.kt` | Restarts the blocker after a reboot or update |
| `BlockActivity.kt` | The full-screen "Time's up" wall |
| `MainActivity.kt` | Dashboard, permissions and limit picker |
| `WeekChartView.kt` | 7-day bar chart |
| `SecureStore.kt` | Encrypted storage (Android Keystore + AES-GCM) |
| `ReelStore.kt` | Daily reels and shorts counts |
| `NotchOverlay.kt` | The pill around the camera notch |

## Google Pay and UPI apps
Google Pay and most UPI apps refuse payments while any downloaded app has Accessibility on. FocusGuard does not use Accessibility at all, and the notch pill hides itself inside payment apps.
