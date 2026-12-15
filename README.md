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
2. Tap **Step 2**, then go to Accessibility, then FocusGuard blocker, and turn it On
   - On Android 13 and later, sideloaded apps get a greyed-out toggle. To fix it: Settings, then Apps, then FocusGuard, then the ⋮ menu, then **Allow restricted settings**. Then turn the toggle on again.
3. Optional but recommended: Settings, then Apps, then FocusGuard, then Battery, then **Unrestricted**, so the phone doesn't kill the blocker

## Honest limits
The blocker can't stop you from turning off its accessibility service or uninstalling the app. That is an Android restriction, and only a device-owner (MDM) app could prevent it. The block only resets at midnight.

## How the reels counter works
A reels or shorts player is a scrolling list where one video page fills the whole list. While a reels app is open, FocusGuard looks for that layout every 0.7 seconds and right after each scroll. It counts one swipe each time a different page fills the screen. Feeds never have one item filling the whole list, so they are ignored. It only checks the size of on-screen elements, never text, images or what you type, and the app has no internet permission. The dashboard shows a "Detector" line to help with troubleshooting.

## Code map
| File | Purpose |
|---|---|
| `UsageRepo.kt` | Calculates time per app from raw UsageStats events |
| `LimitStore.kt` | Stores limits and handles the "loosening starts tomorrow" rule |
| `GuardService.kt` | Background blocker: watches the open app through Usage Access and shows the block screen (no Accessibility) |
| `ReelsCounterService.kt` | Optional Accessibility add-on: reels counter and notch pill |
| `BootReceiver.kt` | Restarts the blocker after a reboot or update |
| `BlockActivity.kt` | The full-screen "Time's up" wall |
| `MainActivity.kt` | Dashboard, permissions and limit picker |
| `WeekChartView.kt` | 7-day bar chart |
| `SecureStore.kt` | Encrypted storage (Android Keystore + AES-GCM) |
| `ReelStore.kt` | Daily reels and shorts counts |
| `NotchOverlay.kt` | The pill around the camera notch |

## Google Pay and UPI apps
Google Pay and most UPI and banking apps refuse payments while any downloaded app has Accessibility on. That is why app blocking does not use Accessibility; it runs on Usage Access plus "Display over other apps". Only the optional reels counter uses Accessibility, so turn it off in Settings > Accessibility before paying. Google Pay may also ask you to restart the phone.
