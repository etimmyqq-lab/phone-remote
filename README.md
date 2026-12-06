# Phone Remote

[中文說明 (Traditional Chinese guide)](https://etimmyqq-lab.github.io/phone-remote/)

Turn an old Android phone into a remote video station, and control it from your laptop or another phone on the same Wi-Fi. No root needed.

![Highlights: fully automatic boot, laptop control, phone screen control, buttons without a laptop, always landscape, home Wi-Fi only](docs/highlights.jpg)

- **Laptop control**: the phone's screen in a window on your PC, driven with the mouse ([scrcpy](https://github.com/Genymobile/scrcpy)).
- **Fully automatic after a reboot**: the AutoADB app turns wireless debugging back on, swipes the lock screen away and presses "Allow" on your home Wi-Fi, so the PC reconnects without anyone touching the phone.
- **Control from another phone**:
  - **Way A**: the live screen in a browser, tap and swipe. The PC must be on.
  - **Way B**: big buttons in a browser (volume, play/pause, next, back, home, screen on/off), served by the phone itself. No PC needed.
- **Always landscape** for every app, and **Bluetooth** on/off and connect from the desktop app.

Tested on a Sony Xperia (Android 12) with a Windows 11 laptop.

## How it fits together

![Architecture](docs/architecture.svg)

The laptop talks to the phone over adb wireless debugging, which needs a one-time pairing. Way A goes through a key-checking gateway on the laptop into the same adb channel. Way B talks straight to a small button page inside the AutoADB app.

## What's in the box

| File | Runs on | What it does |
| --- | --- | --- |
| `pair-phone.bat` | PC | One-time pairing; installs and grants the AutoADB app |
| `connect-phone.bat` | PC | Daily use: finds the phone via mDNS (no IP to type), opens scrcpy |
| `web-remote.bat` + `web-gateway.js` | PC | Way A: starts ws-scrcpy behind a key check on port 8010 |
| `setup-ws-scrcpy.bat` + `ws-scrcpy.patch` | PC | One-time: downloads [ws-scrcpy](https://github.com/NetrisTV/ws-scrcpy), applies the safety patch, builds it |
| `app/index.html` | PC | Optional "Phone Remote" app for the Claude desktop app: buttons, pairing, Bluetooth |
| `apk/` | Phone | Source of the AutoADB app (boot automation, auto-allow, always landscape, way B buttons on port 8765) |

## Quick start (Windows)

Download the release zip (it contains scrcpy, the built APK and ws-scrcpy), unzip it, then:

1. **Phone**: Settings › About phone › tap "Build number" 7 times. Then Settings › System › Developer options › turn on **Wireless debugging**.
2. **PC**: set your Wi-Fi network profile to **Private** (Settings › Network & internet › Wi-Fi › your network). On a Public network Windows blocks the mDNS discovery.
3. Double-click **`pair-phone.bat`** and follow it: on the phone tap "Pair device with pairing code", type the IP:port and the 6-digit code, then the IP:port from the main Wireless debugging screen.
4. **Phone**: open **AutoADB**, type your home Wi-Fi name exactly as shown in Wi-Fi settings, tap "Save Wi-Fi name".
5. From now on double-click **`connect-phone.bat`**.

Keyboard shortcuts in the scrcpy window: `Alt`+`↑`/`↓` volume, right click = back, middle click = home, `Alt`+`P` screen on/off.

### Control from another phone

- **Way B (no PC)**: the AutoADB app shows a link like `http://PHONE-IP:8765/?k=...`. Open it on the other phone and bookmark it. The phone's IP can change after a reboot; reserve a fixed IP for it in your router if you want a permanent bookmark.
- **Way A (live screen)**: install [Node.js](https://nodejs.org) and run `setup-ws-scrcpy.bat` once (the release zip already has it built). Then double-click `web-remote.bat`, open the link it prints (`http://PC-IP:8010/?k=...`) on the other phone, and tap "WebCodecs" next to the phone's name.

### Always landscape

In the AutoADB app, turn on "Always landscape (all apps)". It survives reboots; turn it off to go back.

## Security

- Everything works only on the same Wi-Fi. Nothing is exposed to the internet.
- adb wireless debugging uses Android's paired TLS: an unpaired computer cannot connect. The scripts only accept the `_adb-tls-connect` service, never an open adb port.
- Auto-allow presses "Allow" only when the dialog shows the exact Wi-Fi name you saved in the app. Empty name = off.
- ws-scrcpy has no login of its own, so the patch makes it listen on `127.0.0.1` only, turns off its shell and file browser, and keeps the phone-side video server off the network. `web-gateway.js` is the only thing facing the LAN and needs a random key from `web-key.txt` (made on first run, never shared in the zip).
- Way B needs the random key stored in the app; wrong or missing key gets `403`. Actions are `POST` only.
- The lock-screen dismiss only clears a swipe lock. A PIN or pattern is never bypassed; you unlock once after a reboot.
- The links contain the keys: treat them like passwords.

## Build the APK yourself

Needs JDK 17+ and the Android SDK (build-tools 34.0.0, platform android-34). No Gradle.

```bash
cd apk
JAVA_HOME=/path/to/jdk ANDROID_SDK_ROOT=/path/to/sdk bash build.sh   # Git Bash on Windows
```

The first build creates `apk/autoadb.keystore`. Keep it (updates must be signed with the same key) and never commit it.

## Troubleshooting

| Problem | Fix |
| --- | --- |
| PC can't find the phone | Wi-Fi profile must be Private; or tap "Turn on wireless debugging now" in AutoADB |
| No auto-connect after a reboot | Check the phone isn't waiting on a PIN screen; check Settings › Accessibility › "Auto-allow wireless debugging" is on and the Wi-Fi name in AutoADB is exact |
| Way A shows a black screen | The phone's screen is off: press the power button on the right, or "Screen on" in way B |
| Changed Wi-Fi network | Run `pair-phone.bat` again and save the new name in AutoADB |

## Credits and license

Built on [scrcpy](https://github.com/Genymobile/scrcpy) (Apache 2.0) and [ws-scrcpy](https://github.com/NetrisTV/ws-scrcpy) (MIT); their licenses are included in the release zip. This project's own code is MIT licensed, see [LICENSE](LICENSE).
