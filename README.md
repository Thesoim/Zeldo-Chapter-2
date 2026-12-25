# Zelda Chapter 2 — Android Port

<p align="center">
  <img src="assets/images/repository-banner.svg" alt="Zelda Chapter 2 Android Port" width="100%">
</p>

<p align="center">
  <strong>Port Android Zeldo Chapter 2</strong><br>
  An Android Port Of The Zeldo Chapter 2 Quest, Powered By The Solarus Engine.
</p>

<p align="center">
  <img src="assets/images/game-cover.jpg" alt="Original Zeldo Chapter 2 Cover Art" width="700">
</p>

## About The Project

Zelda Chapter 2 Is An Android Port Of The Zeldo Chapter 2 Quest. It Runs The Solarus Engine And Adds Touch Controls, Adjustable On-Screen Buttons, Save Controls, And Mobile-Friendly Menus.

The Android Application Uses The Package Name `thesoim.zeldo.chapter2`. The Quest Asset Is Stored At `app/src/main/assets/data.solarus` And Tracked With Git LFS.

## Screenshots

<table>
  <tr>
    <th>Overworld</th>
    <th>Village</th>
    <th>Interior</th>
  </tr>
  <tr>
    <td><img src="assets/images/gameplay-overworld.png" alt="Overworld Gameplay With Touch Controls" width="320"></td>
    <td><img src="assets/images/gameplay-village.png" alt="Village Gameplay With Touch Controls" width="320"></td>
    <td><img src="assets/images/gameplay-interior.png" alt="Interior Gameplay Scene" width="320"></td>
  </tr>
</table>

## Features

- Virtual Joystick, Action, Attack, Item, Pause, And Save Controls.
- Adjustable Button Size And Opacity, With Drag-To-Reposition And Reset Options.
- Touch-Friendly Menus And Dialogues. Swipe To Navigate, Tap To Confirm, And Use Two Fingers To Go Back.
- Automatic Language Selection With In-Game Language Options.
- Android Support For `armeabi-v7a` And `arm64-v8a`.

## Languages

- **Game Text:** English, French, And Arabic. The Game Selects A Language From The Device Settings, With Manual Switching Available In The Options.
- **Arabic Localization:** Arabic Menus And 346 Of 355 Dialogue Entries, Plus Localized Button Artwork, The Ending, Place Names, And Boss Names. The Remaining Dialogue Entries Contain Code Or Hieroglyphic Text.
- **Android Resource Text:** English, Arabic, And Russian Settings Strings. The App Name Is `Zelda Chapter 2` In Every Locale.
- **Credits Screens:** 21 Embedded Credit Images Remain In English.

## Programming Languages And Build Tools

The Repository Includes Application Code, Native Engine Code, Quest Scripts, And Vendored Platform Sources.

| Area | Languages And Tools |
| --- | --- |
| Android Application | Java, Android XML Resources |
| Native Engine And Libraries | C, C++, Objective-C, Objective-C++, Swift |
| Quest Logic | Lua, Packaged Inside `data.solarus` |
| Localization And Automation | Python, Bash, Shell, PowerShell, Windows Batch |
| Build System And Configuration | Gradle With Groovy, CMake, Make, M4, XML, YAML |
| Vendored Supporting Sources | JavaScript, Perl, TeX, Ruby, HTML, CSS, Cg Shaders, Metal Shaders, Assembly |

Most Platform-Specific Sources Belong To The Included Third-Party Libraries; Not All Are Built For Android.
GitHub's Language Summary Highlights The Largest Source Files. Small Utilities, Build Formats, And Lua Packaged Inside `data.solarus` May Not Appear In That Summary.

## Build The Android APK

### Requirements

- JDK 17.
- Android SDK Platform 35.
- Android NDK `27.2.12479018`.
- CMake `3.22.1`.
- Git LFS For The Quest Asset.

### Build Steps

```bash
git lfs install
git clone https://github.com/Thesoim/Zeldo-Chapter-2.git
cd Zeldo-Chapter-2
git lfs pull
bash ./gradlew assembleRelease
```

The APK Is Written To `app/build/outputs/apk/release/app-release.apk`. GitHub Actions Also Builds The Release APK On Push And Manual Runs, Then Uploads It As A Workflow Artifact.

The Current Release Build Configuration Uses The Android Debug Signing Key. Configure A Private Release Key Before Publishing A Store Release.

## Repository Layout

```text
app/src/main/assets/   Game Data, Font, And Android Assets
app/src/main/java/     Android Activities And SDL Integration
app/jni/               Solarus Engine And Native Dependencies
assets/images/         Cover Art, README Banner, And Screenshots
docs/diagnostics/      Preserved Runtime Diagnostic Snapshot
tools/                 Arabic Text And Image Build Utilities
.github/workflows/     Android APK Build Workflow
```

## Credits And Licenses

- **Original Quest:** ZeldoRetro.
- **Android Port:** The Soim — [Telegram](https://t.me/thesoim).
- **Game Engine:** Solarus, Licensed Under GPL-3.0. See `app/jni/solarus/license.txt` And `app/jni/solarus/license_gpl.txt`.
- **Arabic Font:** Unixel By Mohamad Darvishi, Licensed Under OFL 1.1. See `tools/Unixel-OFL.txt`.
- **Third-Party Libraries:** Retain Their Respective License Files In `app/jni/`.

## Testing Notes

The Engine Was Tested On Linux With OpenGL ES Through Gameplay And Menus. The Android Port Has Not Been Tested On A Physical Phone.

A Runtime Diagnostic Snapshot Supplied With The Project Is Preserved At `docs/diagnostics/previous-runtime-error.txt`.
