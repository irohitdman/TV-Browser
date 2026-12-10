# Feather — a light browser for Android TV

Built for a Sony Bravia (X7L, Android TV) and the remote. It runs on the TV's built-in WebView, with one small library (`androidx.webkit`) and no other dependencies, so the APK stays well under 1 MB.

- **Home is a ring of sites.** It starts with YouTube, Stremio and Google, plus **+** for a new tab. LEFT/RIGHT turn the ring, OK opens the selected site, and holding OK removes it.
- **New tab.** Type an address or a search with the TV keyboard, or press the mic. Suggestions show above the keyboard.
- **Full screen browsing.** Sites fill the whole screen. **Hold BACK** for the menu: Home, Back, Reload, address, Full screen (on/off per site), Add to ring, Pointer. On pointer sites, pushing the pointer against the top edge shows a **Menu** tab.
- **Pointer.** Normal websites get an on-screen pointer that you move with the D-pad. OK clicks, and pushing past an edge scrolls. YouTube (TV version) and Stremio use the remote's own navigation instead. You can switch per site in the menu.
- **YouTube without ads.** Two layers:
  1. Ad and tracking servers are blocked at the network level (`AdBlocker.java`).
  2. A script that runs before YouTube's own code removes the ad slots from YouTube's data and, as a fallback, mutes, skips and dismisses any ad that still starts (`assets/yt_adblock.js`).

  YouTube changes often. If ads come back, those two files are what to update.

## Get the APK

Every push to `main` is built by GitHub Actions, and the APK is published as the **latest** release:

`https://github.com/irohitdman/TV-Browser/releases/download/latest/Feather.apk`

## Install on the Bravia

**Option A: Downloader app (no computer needed)**
1. On the TV, install **Downloader** (by AFTVnews) from the Play Store.
2. Allow it to install apps: Settings → Apps → Security & restrictions → Unknown sources → turn on **Downloader**.
3. In Downloader, enter the APK link above. When it has downloaded, choose **Install**.

**Option B: ADB over Wi-Fi from a computer**
1. On the TV, go to Settings → Device Preferences → About and click **Build** 7 times to unlock developer options.
2. Turn on Settings → Device Preferences → Developer options → **USB debugging**. On some models this is called "Network debugging".
3. From the computer, on the same network:
   ```
   adb connect <TV-IP>:5555      # accept the prompt on the TV
   adb install -r Feather.apk
   ```

Feather appears in the TV's apps row with its own banner.

## Build locally

You need the Android SDK (compileSdk 35) and JDK 17.

```
./gradlew assembleRelease
```

The release build is minified and signed with the debug key unless `FEATHER_KEYSTORE` and `FEATHER_KEYSTORE_PASSWORD` are set. CI uses the repo secrets `FEATHER_KEYSTORE_BASE64` and `FEATHER_KEYSTORE_PASSWORD` when they exist.

## Limits

- Ad blocking inside a WebView can't use browser extensions. It works by filtering, and it may need updates as YouTube changes.
- Stremio's website plays streams that work in a browser (for example, debrid links). Torrent streams need the Stremio streaming server, which the website alone doesn't include.
- Video codecs and DRM depend on the TV's WebView version. Keep **Android System WebView** updated from the Play Store.
