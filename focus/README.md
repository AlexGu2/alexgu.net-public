# Alex Dashboard (Android, formerly Alex Focus)

An Android app that covers other apps with a Focus screen while a timer runs, saves how long you focused each day,
sends it to the home server, and shows the dashboard (focus time, job applications, Zetamac scores, chess.com
rating) and the Trading tab (paper books and the research autopilot switch) in the app. Its package name is still
`com.alexgu.alexfocus`, so it updates the installed app in place. The server side is in [../server](../server); the dashboard also runs as a website there.

## Build and test

Needs a JDK (17 or newer) and the Android SDK (platform 37.0, build tools 35, platform-tools). Put the SDK folder in
`focus/local.properties` as `sdk.dir=C\:\Users\you\AppData\Local\Android\Sdk` (git ignores this file).

```
cd focus
./gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

The tests include ones that start a real copy of the server (they need Node 24 and run `../server`); they skip
themselves when Node is missing. The APK is `app/build/outputs/apk/debug/app-debug.apk`.

## First run on a phone

1. Install the APK (`adb install -r app/build/outputs/apk/debug/app-debug.apk`).
2. In the app's Focus tab turn on **Usage access** and **Display over other apps** (Android opens the right screen
   for each) and allow notifications. Focus mode will not start until all three are on.
3. In Settings, log in to the server (default `https://dashboard.alexgu.net`) with its password.
4. Optional, under **While you focus**: choose the apps that stay usable (the phone always does), and switch on
   **strict mode**, which also needs "Alex Focus strict mode" turned on in Android's Accessibility settings. Strict mode
   closes the notification shade, leaves Settings and uninstall screens, and limits ending a timer early to 5 emergency
   unlocks. If it ever misbehaves, `adb uninstall com.alexgu.alexfocus` removes the app.
