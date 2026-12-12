<p align="center">
  <img src=".github/assets/bananiteherobanner.png" alt="Hero Banner" width="100%">
</p>

# 🍌 Bananite — Native Android App
A modern, native Android application for the **Mashhad University of Medical Sciences (MUMS)** food reservation system (`stufood.mums.ac.ir`).

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-brightgreen.svg)
![Kotlin & Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20%2F%20Material%203-purple.svg)
![Status](https://img.shields.io/badge/Status-As--Is%20%2F%20Experimental-orange.svg)

---

## 📱 About Bananite

**Bananite** is designed for students at Mashhad University of Medical Sciences to manage daily and weekly meal reservations easily. Built using native **Kotlin** and **Jetpack Compose**, it offers a fast, smooth, and modern mobile experience that replaces tedious web portal navigation and legacy scripts.

---

## 🚀 Downloading & Installation

You do **not** need to install Android Studio or build the app from code! Pre-compiled, ready-to-use Android packages (**APK files**) will be published on the repository's Releases page.

### Quick Install Guide:
1. **Download APK:** Head over to the [**GitHub Releases Page**](https://github.com/kingofwhitehartlane/Bananite/releases) and download the latest `.apk` file (e.g., `app-release.apk`) to your Android device.
2. **Allow Unknown Sources:** When opening the downloaded `.apk` file for the first time, your phone may prompt you to allow installation from "Unknown Sources" or allow your browser/file manager to install applications.
3. **Install & Launch:** Tap **Install**, wait for completion, and open **Bananite** directly from your home screen or app drawer.

---

## 🔄 Auto-Updates with Obtainium (Recommended)
To get updates without checking GitHub by hand, you can use **[Obtainium](https://github.com/ImranR98/Obtainium)**. Obtainium watches this repository's releases and installs the latest APK for you. (A step-by-step guide is in [Obtainium.md](docs/Obtainium.md).)

> [!WARNING]
> **⚠️ I HIGHLY RECOMMEND ENABLING A 1-DAY MINIMUM AGE FOR UPDATES!**
> Every push to `main` publishes a release automatically. A 1-day delay means a buggy build is usually fixed or replaced before it reaches your phone.

### How to add Bananite to Obtainium:
1. Download and install **Obtainium** from its [official GitHub releases](https://github.com/ImranR98/Obtainium/releases) or F-Droid.
2. Open Obtainium and tap the **"Add App"** button.
3. Enter the following URL in the **App Source URL** field:
   ```text
   https://github.com/kingofwhitehartlane/Bananite
   ```
4. Tap **"Add +"**. Obtainium will automatically detect the GitHub releases and filter for the correct APK asset (`Bananite-v*.apk`).
5. Tap **"Install"** to download the latest version. 
6. *(Optional)* Enable background updates in Obtainium's settings to keep Bananite automatically updated in the background whenever a new release is published!

---

## ✨ Features

- 🍲 **Weekly Meal Reservation:** Select meals (Lunch/Dinner), pick your cafeteria, and reserve food for upcoming weeks.
- 🔄 **Food Exchange (تبادل غذا):** Integrated workflow for offering, exchanging, or transferring reservations with fellow students.
- 🎨 **Material 3 Customization:** Support for System Light/Dark themes, **OLED Pure Black** mode, dynamic Material You colors, and animation controls.
- 🔒 **Direct & Secure Sessions:** Talks only to the university server over HTTPS (and GitHub, to check for updates). Your session lives in memory only, and a remembered login is stored encrypted on your device.

---

## 🔔 Background Running & Live Notifications

Under **Settings → Notifications → Buy food** you can let auto-search keep running with the screen off, get a live status (timer, progress, Stop button) on your lock screen and in the Now Bar, and mute the "food found" sound without opening the app. Everything is off by default, and a normal notification is always sent when a food is found.

- **Live notifications need Android 16+** and a phone maker that allows third-party apps (not Xiaomi/Huawei/Honor/Transsion; the switch is greyed out there).
- **Samsung users:** you may need to switch on **Live notifications for all apps** in Developer options. Step-by-step guide: [LIVE_NOTIFICATIONS.md](docs/LIVE_NOTIFICATIONS.md).

---

## 🏪 Why Isn't Bananite on the Google Play Store?

Short answer: I can't give Google's reviewers and testers a proper way to try the app. Publishing on Google Play expects a developer website/domain and a working way for testers to sign in and navigate the app. I don't own a domain, and Bananite only works with a real MUMS student login on the university's own system, so there is no honest way for a tester to use it. That's why releases are published on GitHub, and why I recommend [Obtainium](docs/Obtainium.md) for automatic updates.

---

🤖 **Vibe Coded: AI-Assisted Development**
Let’s be transparent: Bananite is "vibe coded." A significant portion of the architecture, Jetpack Compose UI, and boilerplate was written and debugged with AI assistance. 

**Why it's perfectly fine:**
* **100% Auditable:** It's fully open-source. Every line of code is visible—no hidden telemetry, backdoors, or AI bloat.
* **Human-Directed:** AI handles the syntax heavy-lifting, freeing up development time to focus on UX and the actual student experience.
* **No AI in the loop at runtime:** AI was used to help write the code, not to run it. The app contains no AI service and no analytics or tracking; the only servers it contacts are the university's and GitHub's (for update checks) — and since it's open source, you can check that yourself.

---

## ⚠️ Disclaimer & Project Status
**Bananite is an independent, unofficial open-source project.** It is **not** developed, maintained, officially supported, or endorsed by **Mashhad University of Medical Sciences (MUMS)** or its IT department. Use the app at your own discretion and risk.

- This software is shipped **"AS IS"**, without warranties or guarantees of any kind.
- **Bugs, performance quirks, and missing features are expected.**
- Because Bananite relies on parsing server-rendered web responses from `stufood.mums.ac.ir`, layout or structure changes made by the university server may temporarily break app functionality.

---

## 🐛 Reporting Bugs & Issues

If you encounter a bug, broken feature, or layout parsing issue while using the app, please report it!

👉 **[Open a GitHub Issue](https://github.com/kingofwhitehartlane/Bananite/issues)**

When creating a new issue, please include:
1. Your Android version and device model.
2. A description of what went wrong and steps to reproduce it.
3. Relevant screenshots or error popups (if applicable).

---

## 🛠 Building from Source

Want to build or contribute? See the **[Build & Development Guide](docs/BUILD_README.md)**.

---

## 📄 License

Bananite is free software under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).

---

## 🎨 Font & Asset Credits

Special thanks to the creators and open-source projects providing assets used in this application:

- 🍌 **App Logo:** [Banana Vector Icon on SVG Viewer](https://www.svgviewer.dev/s/496989/banana)
- 🔤 **Latin Typography:** [Montserrat by Julieta Ulanovsky](https://github.com/JulietaUla/Montserrat)
- 🔤 **Persian Typography:** [Ganjnameh Font](https://github.com/font-store/GanjnamehFont)

---

<p align="center"><i>Made for MUMS Students</i></p>

