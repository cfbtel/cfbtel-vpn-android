# CFBTEL VPN for Android

CFBTEL's VPN app for Android phones and tablets (Android 8.0 or later). It connects to the offices a company's
administrator gives it access to, over WireGuard® (the official
[WireGuard tunnel library for Android](https://git.zx2c4.com/wireguard-android), which runs
[wireguard-go](https://git.zx2c4.com/wireguard-go) inside Android's VPN service). "WireGuard" is a registered
trademark of Jason A. Donenfeld; this is an independent app by CFBTEL and is not endorsed by the WireGuard project.
The desktop apps are [cfbtel-vpn-windows](https://github.com/cfbtel/cfbtel-vpn-windows) and
[cfbtel-vpn-macos](https://github.com/cfbtel/cfbtel-vpn-macos); all of them use the same sign-in.

## Install

On the phone, open the CFBTEL VPN page and tap **Download for Android**, or download `CFBTEL-VPN-<version>.apk` from
the [latest release](https://github.com/cfbtel/cfbtel-vpn-android/releases/latest). Android asks once to allow
installs from the browser. Open **CFBTEL VPN** and tap **Sign in to CFBTEL**.

The first time you connect, Android asks to allow CFBTEL VPN to set up a VPN: tap **OK**.

## How it works

* **Tunnel**: WireGuard's Go backend (`GoBackend`) on Android's `VpnService`, one office connected at a time.
  Always-on VPN (Settings › Network › VPN › CFBTEL VPN) is supported: Android starts the last office by itself.
  A **Quick Settings tile** connects or disconnects the last office.
* **Storage**: the offices (each with its WireGuard private key) are in one file in the app's private storage,
  encrypted with an AES-256-GCM key kept in the phone's Android Keystore. Nothing is backed up or moved to another
  phone. The private key is made on the phone and never leaves it.
* **Sign in to CFBTEL** (same flow as Windows and Mac):
  1. the app makes a key pair and opens `<VPN page>/vpn/app?state=…&cb=android&pub=<public key>&name=<phone>` in a
     browser tab,
  2. the person signs in (Microsoft 365 or email and password) and picks the office,
  3. the page sends the browser to `cfbtelvpn://signin?code=…&state=…`, which opens the app again,
  4. the app swaps the one-time code at `/vpn/app/token` for the tunnel settings and connects.

  The code works once, for 5 minutes, only with the app's `state`, and the tunnel only works with the private key
  on this phone. Needs PFCentral 0.22.0 or later on the VPN page.
* **The VPN page address** is built in from the `CFBTEL_PORTAL_URL` secret, so it isn't in the public source.
  Administrators can set it with managed app settings (Intune, Google endpoint management or another MDM): key
  `portal_url`.
* **Home** (OpenVPN Connect style, like the desktop apps): status and connected time, the office card with
  Connect / Disconnect, the live traffic graph (download green, upload orange) or **More details**, speeds and the
  last answer from the office, and **Your offices**.
* **Speed test**: Cloudflare's speed test network (`speed.cloudflare.com`), 4 streams per direction, the same as the
  desktop apps.
* **Diagnostics**: internet, DNS, outbound UDP, the CFBTEL VPN page, another VPN app; per office the address, ping,
  the firewall as PFCentral sees it (`/vpn/app/status`), address clashes with the phone's own network, the last
  handshake, the office network and DNS through the VPN. **Send** creates a CFBTEL support ticket
  (`/vpn/app/support`, emailed to help@cfbtel.com); **Email instead** and **Copy report** work without it. The
  report has no private keys.
* **Updates**: once a day (and with **Check for updates**) the app looks at this repository's latest release. The
  APK must match its published `.sha256` and be signed with the same CFBTEL key as the installed app; then Android's
  installer asks the person to confirm. If the VPN was on, it reconnects after the update.

## Building

JDK 21 and the Android SDK (platform `android-37.2`, build-tools 36.1.0):

```sh
CFBTEL_PORTAL_URL=https://vpn.example.com ./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

Without `CFBTEL_KEYSTORE` the release APK is signed with the debug key (fine for testing; the release workflow
refuses to publish it).

## Checks

`.github/workflows/check.yml` runs on every change: unit tests, lint, both APKs, then an end-to-end test on an
Android emulator against a test office (`tools/vpntest`, a WireGuard peer with a web page and DNS inside the
tunnel): add the office, run Diagnostics, connect, load the page and resolve names through the tunnel, disconnect,
remove; then the minified release APK must start without crashing. Screenshots and logs are in the `check`
artifact. The test hooks (`app/src/debug`) exist only in debug builds.

## Releasing

1. Add notes under `## <version>` in `CHANGELOG.md`.
2. Bump `versionName` and `versionCode` (+1) in `version.properties`, push to `main`.
3. `.github/workflows/release.yml` builds the signed APK, runs the emulator test and publishes
   `CFBTEL-VPN-<version>.apk` and `CFBTEL-VPN-<version>.apk.sha256` as release `v<version>`.

### The release signing key

Every release must be signed with the same key, or phones can't update. Keep the key file and its password safe
(not in this repository). It is a PKCS#12 file with the alias `cfbtel-vpn`, made once with OpenSSL (Git for
Windows has it):

```sh
openssl req -x509 -newkey rsa:4096 -sha256 -days 10000 -nodes -keyout cfbtel-vpn-android.key \
  -out cfbtel-vpn-android.crt -subj "/CN=CFBTEL VPN/O=CFBTEL/L=Costa Mesa/ST=California/C=US"
openssl pkcs12 -export -inkey cfbtel-vpn-android.key -in cfbtel-vpn-android.crt -name cfbtel-vpn \
  -out cfbtel-vpn-android.p12
```

Repository secrets: `ANDROID_KEYSTORE_P12` (the `.p12` file, base64), `ANDROID_KEYSTORE_PASSWORD` and
`CFBTEL_PORTAL_URL`.

## License

MIT — see [LICENSE](LICENSE). Open-source parts are listed in the app under About › Open-source licenses.
