<div align="center">

# YurtNet

**An Android app that logs into GSBWIFI, the Wi-Fi in Turkish KYK dormitories, for you.**

No more login page. See your quota, know what's for dinner.

<br>

<img src="docs/screenshots/en/home.png" width="23%" alt="Home: connection status, remaining quota and today's meal">
<img src="docs/screenshots/en/meals.png" width="23%" alt="Meal menu and the button for adding a favourite dish">
<img src="docs/screenshots/en/settings.png" width="23%" alt="Settings: meal reminder times">
<img src="docs/screenshots/en/tools.png" width="23%" alt="Tools: speed test, busy hours, recent activity">

<br>

<a href="https://github.com/yYusufAk/yurtnet/releases/latest"><img src="https://img.shields.io/github/v/release/yYusufAk/yurtnet?style=flat-square&color=2FA98C&label=version" alt="version"></a>
<a href="https://github.com/yYusufAk/yurtnet/releases"><img src="https://img.shields.io/github/downloads/yYusufAk/yurtnet/total?style=flat-square&color=2FA98C&label=downloads" alt="downloads"></a>
<img src="https://img.shields.io/badge/Android-8%2B-2FA98C?style=flat-square&logo=android&logoColor=white" alt="Android 8+">
<a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-2FA98C?style=flat-square" alt="MIT"></a>

<p>
  <a href="README.md">Türkçe</a> ·
  <a href="https://github.com/yYusufAk/yurtnet/releases/latest">Download</a> ·
  <a href="#features">Features</a> ·
  <a href="#installation">Installation</a> ·
  <a href="#faq">FAQ</a> ·
  <a href="#building">Building</a>
</p>

</div>

---

> [!NOTE]
> YurtNet is not an official app. It is not affiliated with GSB (the Ministry of Youth and Sports) or KYK.

## ⚡ Why YurtNet?

<img align="right" src="docs/screenshots/en/connect.webp" width="300" alt="Tapping Connect and getting online through GSBWIFI in 0.7 seconds">

Normally, every single time: open the browser, wait for the login page, type your ID number, type your password, log in.

With YurtNet: tap **Connect**.

You're usually online in **under 2 seconds**. Most of the time you don't even need to tap, it connects by itself when your phone joins GSBWIFI.

<sub>The recording is in real time. It can take a bit longer at busy hours.</sub>

<br clear="right">

## 👋 Why I made it

I got tired of typing my ID number and password every time I wanted to get online in the dorm, so I made an app that connects with one tap. I put the meal menu in it too: when dinner is getting close, it sends me the menu as a notification, without me even opening the app.

<a name="features"></a>

## ✨ What does it do?

**📶 Internet**
- Logs in by itself when your phone joins GSBWIFI
- Reconnects if the session drops
- One tap to connect, one tap to disconnect
- You can add more than one account

**📊 Quota**
- Your remaining data and social media quota on the home screen
- Tells you when your quota is running low (you choose at how many GB)
- A home screen widget, if you want to see it without opening the app

**🍽️ Meals**
- Breakfast and dinner menu for the dorms in your province
- A reminder before dinner (you pick the time, and you can turn one on for breakfast too)
- Star what you like with **⭐ Add a favourite dish** under the menu. On the days it is served, the reminder says so and the menu on the home screen gets a yellow frame
- See your starred dishes in the **Favourites** tab in the same place, and remove any of them

**🧰 More**
- Forgot your password? Set a new one in the app with the temporary password from e-Devlet
- Speed test
- Which hours of the day GSBWIFI works better
- Your past sessions
- Light and dark theme, Turkish and English

<a name="installation"></a>

## 📲 How do I install it?

1. From the **[latest release page](https://github.com/yYusufAk/yurtnet/releases/latest)**, download the file ending in `.apk` to your phone.
2. Open the file. If Android asks you to *allow installs from this source*, allow it.
3. Open YurtNet and add a profile with your GSBWIFI username and password.

> [!TIP]
> **Don't worry if you see a "Play Protect" warning.** Android can show it for apps that don't come from the Play Store and that it hasn't seen before.
> - If it says **"Scan app"**, let it scan, then install.
> - If it says **"Blocked"**, tap *More details* → *Install anyway*.
>
> The wording differs a bit between phones. Only do this if you downloaded the file from this page.

That's it. When a new version comes out, the app finds it itself.

### If you use a Xiaomi, Redmi or POCO

These phones like to kill apps in the background. Two settings are enough, both inside the app under **Settings → Background running permission**:

1. **Autostart:** *Open setting* opens the Autostart list. Find YurtNet in it and switch it on.
2. **Battery:** choose *No restrictions* for YurtNet.

<a name="faq"></a>

## 🙋 FAQ

<details>
<summary><b>It says it couldn't connect, or it never connects</b></summary>

<br>

The two most common reasons:

- **Private DNS is on.** Only the dorm's own DNS knows the address of the login page. Search for *Private DNS* in your phone's settings and set it to **Automatic** or **Off**.
- **A VPN is on.** Turn it off until you are connected.

If either of them is on, YurtNet warns you on the home screen.

</details>

<details>
<summary><b>Is my password safe?</b></summary>

<br>

Yes. Your national ID number and password are stored only on your phone, encrypted with the Android Keystore, and are sent only to `wifi.gsb.gov.tr`, to log in. We have no server. There is no analytics, ad or tracking code. All of the code is in this repository for anyone to read.

</details>

<details>
<summary><b>Will my account get locked if I enter the wrong password?</b></summary>

<br>

If the password is rejected, the app stops trying and tells you. It doesn't keep sending a wrong password.

</details>

<details>
<summary><b>There is no meal menu for my province</b></summary>

<br>

**[Send a photo of the list in your dorm here](https://github.com/yYusufAk/yurtnet/issues/new?template=menu.yml)** and we'll add it. Instructions (in Turkish) are in [menus/README.md](menus/README.md).

</details>

<details>
<summary><b>The menu is different from the one in my dorm</b></summary>

<br>

There is no official source for the menus; they are compiled from public sources. They can differ between dorms or change at the last minute.

</details>

<details>
<summary><b>Is there an iPhone version?</b></summary>

<br>

No, Android only for now.

</details>

<a name="privacy"></a>

## 🔒 What does the app connect to?

| Address | What for |
| --- | --- |
| `wifi.gsb.gov.tr` | Login, logout, quota, past sessions. Your ID number and password go **only** here |
| `gsbbizapi.gsb.gov.tr`, `giris.gsb.gov.tr` and the e-Devlet sign-in page | Dorm leave, only if you sign in. You type your e-Devlet password on the official page; the app does not see or store it. The session and your saved places stay encrypted on your phone; address, phone and note go to GSB only when you ask for a leave |
| `connectivitycheck.gstatic.com` | Checking whether there is internet |
| `speed.cloudflare.com` | Speed test, only when you start it |
| `github.com` and GitHub's file hosts | Checking for a new version, downloading the APK and the meal menus |
| The meal menu website | Today's and tomorrow's menu pages of your province, with every choice. At most 4 pages every three hours. Nothing but the province you picked is sent |

It does **not** ask for location, contacts, camera, microphone or storage permissions.

<a name="building"></a>

## 🛠️ For developers

<details>
<summary><b>Building from source</b></summary>

<br>

You need JDK 17 and the Android SDK (platform 36).

```sh
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug
./gradlew :app:assembleDebug
```

For a signed release, copy `app/keystore.properties.example` to `app/keystore.properties` and fill it in. Without that file, `:app:assembleRelease` produces an unsigned APK.

The menu script (`scripts/fetch_menus.py`) reads its source addresses from the `MENU_SOURCE_1` and `MENU_SOURCE_2` environment variables (locally from the git-ignored `scripts/sources.local`, in GitHub Actions from repository secrets). You don't need them to build the app.

In a fork, change the `REPO` constant in `UpdateChecker.kt` to your own repository; otherwise the updater looks here.

</details>

<details>
<summary><b>Publishing a release</b></summary>

<br>

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. `./gradlew :core:test :app:testDebugUnitTest :app:lintRelease`
3. `./gradlew :app:packageGithubRelease` → writes `yurtnet-X.Y.Z.apk` and `SHA256SUMS` into `app/build/dist/`.
4. Create a GitHub Release tagged `vX.Y.Z` and attach **both files**. It must not be a draft or a pre-release, the updater doesn't see those.
5. The signing key must be the same for every release.

</details>

## 💬 Got a request?

If there's something you'd like to see in the app, you have a suggestion or you ran into a problem, you can email me at the address on **[my GitHub profile](https://github.com/yYusufAk)**.

## 📄 License

[MIT](LICENSE)
