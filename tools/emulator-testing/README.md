# Testing the Android app on an emulator

These scripts let Claude (or anyone) try the app on a virtual phone on the laptop when the real phone is not
available. Nothing here touches a real phone or the real photo backup: it uses its own empty test server.

## One-time setup

1. Android SDK with the emulator and an Android 15 image (`sdkmanager "emulator" "system-images;android-35;google_apis;x86_64"`).
2. `avdmanager create avd -n alexphotos_test -k "system-images;android-35;google_apis;x86_64" -d pixel_7`

## Each time

```bash
# 1. start the virtual phone (no window; screenshots come from adb)
emulator -avd alexphotos_test -no-snapshot -no-audio -no-boot-anim -gpu swiftshader_indirect -no-window

# 2. a test server on its own port with an empty data folder (NOT the real one)
cd server && PORT=8081 ALEX_PHOTOS_DATA=/some/temp/folder node src/main.ts

# 3. let the phone reach it, install the app, give it permissions
adb -s emulator-5554 reverse tcp:8081 tcp:8081
adb -s emulator-5554 install -r android/app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell pm grant com.alexgu.alexphotos android.permission.READ_MEDIA_IMAGES   # also READ_MEDIA_VIDEO, ACCESS_MEDIA_LOCATION, POST_NOTIFICATIONS

# 4. made-up pictures spread over several years, loaded into the test server
powershell -File tools/emulator-testing/make_images.ps1
python tools/emulator-testing/seed_server.py http://127.0.0.1:8081
```

In the app, type `localhost:8081` as the server address and tap Connect.

## Driving the app

- `drive.py`: `tap("Select")`, `tap_at(x, y)`, `type_text(...)`, `key(4)` (Back), `screenshot("name")` (saved in `out/`).
  Compose draws most text, so `nodes()` finds things by their text or description.
- `pinch.py spread|pinch`: a real two-finger gesture. Needs `adb -s emulator-5554 root` first, which restarts the
  shell and **drops `adb reverse`**, so run `reverse` again afterwards.

## Things that cost time

- Use `127.0.0.1`, not `localhost`, from Windows scripts: `localhost` tries IPv6 first and each request waits about 2 s.
- A double tap needs about 150 ms between taps (`input tap; sleep 0.15; input tap`); two taps within 40 ms count as one.
- Do not look at or upload anything from the real phone's photo library; this emulator has none of Alex's pictures.
