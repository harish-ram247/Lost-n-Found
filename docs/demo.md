# Running the live demo

The app runs on my laptop. ngrok gives it a public HTTPS address, so the release APK works from any phone on any network, as long as the laptop is on. Why: [decision 0036](decisions/0036-live-demo-ngrok-laptop.md).

- **Public address:** `https://pucker-dolphin-aerospace.ngrok-free.dev` (a free static ngrok domain; it never changes).
- **The APK points at it:** `lostnfound.releaseApiUrl` in [android/gradle.properties](../android/gradle.properties).

## Before a demo

1. **Start the stack** from the project folder:
   ```powershell
   docker compose up -d
   ```
2. **Make sure the API docs are off** while the API is public: `.env` must contain `API_DOCS_ENABLED=false`. Then `http://localhost:8080/swagger-ui.html` returns 401.
3. **Start the tunnel** in its own terminal and leave it open:
   ```powershell
   ngrok http 8080 --url https://pucker-dolphin-aerospace.ngrok-free.dev
   ```
   ngrok needs agent version 3.30 or later; run `ngrok update` if it refuses to start.
4. **Check it from outside:**
   ```powershell
   curl.exe https://pucker-dolphin-aerospace.ngrok-free.dev/actuator/health
   ```
   It should print `"status":"UP"`.
5. **Optional: load demo data**, so the lists and matches aren't empty: `.\scripts\demo-data.ps1`.
6. **Keep the laptop awake and plugged in.** If it sleeps, the app stops working for everyone.

After the demo, stop the tunnel with Ctrl+C. The stack can keep running locally.

## Building and installing the release APK

The release build is signed with my own key, so it installs like a normal app and updates keep working.

- **The key:** `C:\Users\haris\.android-keys\lostnfound-release.jks`, outside the repository. Losing it means a new key, and every installed copy has to be uninstalled before the new build installs.
- **`android/keystore.properties`** (git-ignored) tells Gradle where the key is:
  ```properties
  storeFile=C:/Users/haris/.android-keys/lostnfound-release.jks
  storePassword=...
  keyAlias=lostnfound
  ```
  keytool makes PKCS12 key stores, which have one password, so the build uses `storePassword` for the key too. The value is read literally: no quotes, no trailing spaces, and a `\` must be written `\\`.
- **Without that file** the release build still works but is unsigned, which is what CI does.

Build it from PowerShell:

```powershell
cd android
.\gradlew.bat assembleRelease
```

The APK is `android\app\build\outputs\apk\release\app-release.apk`. To install it on a phone over USB:

```powershell
adb install app\build\outputs\apk\release\app-release.apk
```

A phone that has the debug build needs `adb uninstall com.lostnfound.app` first: Android won't replace an app with one signed by a different key. To share the APK, send the file; people must allow installing from unknown sources.

## Limits

- **The app works only while my laptop, Docker and ngrok are running.** The README screenshots and the demo video cover the rest of the time.
- **ngrok's free plan** allows about 1 GB of traffic a month. Photos are most of it, which is plenty for demos but not for a real pilot.
- **Opening the address in a browser** shows an ngrok warning page first. The app isn't affected, since only browsers get that page.
