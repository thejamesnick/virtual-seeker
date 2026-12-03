# Decision log

Newest at the bottom. Each entry says what was decided, and why.

### D1 (2026-10-18): Build a *virtual Seeker*, not a generic dev CLI
- **Decided:** the product is a Seeker-like emulator: Android 16, Seeker screen and identity, Seed Vault Simulator, wallet, mock Seeker features, and a Seeker-style theme.
- **Why:** research found the official `solana-mobile` CLI already covers a generic emulator + test wallet. Nobody offers a virtual *Seeker*.
- **Changes vs About.txt:** the focus moves from "orchestrate existing tools" to "faithful Seeker device".

### D2 (2026-10-18): Promise = "works on virtual Seeker → works on real Seeker", proven by comparison
- **Decided:** we don't claim 100%. We list the limits and prove accuracy by comparing against real Seekers.
- **Why:** no emulator can copy secure hardware, attestation or private system apps.

### D3 (2026-10-18): Desktop app is the main product, CLI for automation
- **Decided:** a Tauri desktop app with the phone in a Seeker-style frame and a Solana side panel. The `sms` CLI shares the same Rust core.
- **Why:** much better experience for most developers, and the CLI still serves CI.

### D4 (2026-10-18): No Android Studio required
- **Decided:** `sms setup` downloads the emulator, system image and platform-tools directly from Google.
- **Why:** Android Studio is a big download that only some users need. Our tool just needs the emulator engine and an `.apk`.

### D5 (2026-10-18): Real Seeker over USB / Wi-Fi in the same app
- **Decided:** support real devices via `adb`, with screen mirroring via scrcpy (Apache-2.0) and a compare mode.
- **Why:** lets developers check on real hardware and gives us the data to prove D2.

### D6 (2026-10-18): Seeker-*style* look, not a copy
- **Decided:** our own theme inspired by Seeker. No copied Solana Mobile logos or artwork unless they agree.
- **Why:** trademark/copyright, and the project must not look official.

### D7 (2026-10-18): Dev Mac without Homebrew or Docker
- **Decided:** built libusb from source for the Solana CLI, and used native Surfpool instead of Docker.
- **Why:** fewer big installs. See [05-dev-setup.md](05-dev-setup.md).

### D8 (2026-10-18): Seeker identity via writable-system overlay, not a custom system image
- **Decided:** use Google's stock `google_apis` arm64 image, boot with `-writable-system`, and edit `ro.product.*` in each partition's `build.prop`.
- **Why:** tested and it works (Settings shows Model: Seeker). Building a custom AOSP image would be far more work. Trade-off: the emulator must always launch with `-writable-system`, and low-level emulator props (`ro.hardware=ranchu`, `ro.kernel.qemu`) stay.

### D9 (2026-10-18): Lower RAM/CPU than the real Seeker by default
- **Decided:** 4 GB RAM and 4 cores (real: 8 GB, 8 cores), configurable.
- **Why:** keeps a 16 GB Mac usable. Apps rarely depend on exact RAM.

### D10 (2026-10-19): Build our own "bridge" test wallet (MWA outside, Seed Vault inside)
- **Decided:** the virtual Seeker needs a test wallet that talks MWA to apps **and** keeps keys in Seed Vault, like the real Seeker's Seed Vault Wallet.
- **Why:** none of the official test wallets do both (MWA fakewallet = own keys; Seed Vault fakewallet = no MWA; mock-mwa-wallet = fake Seed Vault UI). Without it, the real Seeker path (app → MWA → wallet → Seed Vault) can't be tested. It can also add the scriptable approve/reject mode CI needs.

### D11 (2026-10-19): Use the host GPU by default
- **Decided:** `hw.gpu.mode=host` / `-gpu host`.
- **Why:** software rendering (SwiftShader) made the whole system so slow that the Seed Vault Simulator froze (ANR). With the host GPU: 6 s boot, no freezes. `sms doctor` should warn if the GPU falls back to software.

### D12 (2026-10-19): Seed Vault Simulator installed as a privileged system app
- **Decided:** push it to `/system/priv-app` instead of a normal `adb install`.
- **Why:** that's how Seed Vault is on a real Seeker (privileged, priority-100 intents). Possible thanks to the writable system from D8.

### D13 (2026-10-19): Rust workspace `sms-core` + `sms-cli`, shelling out to Google's tools
- **Decided:** a Cargo workspace with an engine crate (`sms-core`, reused by the desktop app) and a thin CLI crate (`sms-cli`, binary `sms`). Run `adb`, `emulator`, `sdkmanager`, `avdmanager`, `curl` and `unzip` as processes instead of reimplementing them. Minimal dependencies (`anyhow`, `serde_json`, `clap`).
- **Why:** the official tools are the most reliable and stay up to date. A small dependency tree builds fast. The `adb_client` crate can replace shelling out later if needed.
- **Trade-off:** `sms setup` still needs Java for `sdkmanager`/`avdmanager` (D4's "no Java" goal is open).

### D14 (2026-10-19): `sms setup` asks the user to accept Google's SDK license
- **Decided:** if no license is recorded, `sms setup` shows the link and asks y/N. `--accept-licenses` is for scripts and CI. We never accept silently.
- **Why:** it's the user's agreement with Google, not ours.

### D15 (2026-10-19): Load the test seed by writing the simulator's datastore file
- **Decided:** `sms setup` writes a protobuf `seed_collection.pb` holding the public BIP-39 test phrase, instead of typing it through the UI.
- **Why:** UI typing was unreliable (keyboard autocomplete corrupted words). The file format is simple and documented by the SDK's `.proto`. Only the public test phrase is supported, so a real phrase never lands in a plaintext file. Existing seeds are never overwritten.

### D16 (2026-10-19): Build the Seed Vault Simulator from a pinned commit when no APK is available
- **Decided:** fetch `solana-mobile/seed-vault-sdk` at commit `efb0e6f3` into `~/.sms/src` and build it with Gradle, then cache the APK in `~/.sms/apks`.
- **Why:** there is no official prebuilt APK. Pinning keeps builds reproducible and matches what we tested. Later: publish our own prebuilt (Apache-2.0 allows it) to skip the ~5 min build.

### D17 (2026-10-19): SMS Test Wallet is the default wallet on the virtual Seeker
- **Decided:** our own Kotlin app (`android/sms-wallet`, package `dev.sms.wallet`) built on the official `walletlib` + `seedvault-wallet-sdk` from Maven. `sms setup` installs it and disables the generic fakewallet.
- **Why:** it's the only way to test the real Seeker path (app → MWA → wallet → Seed Vault). One wallet avoids the "choose a wallet" popup a real Seeker never shows.
- **Design:** the wallet sends each transaction's *message bytes* to Seed Vault and inserts the signature itself. A policy (ask/approve/reject, settable over adb) automates the wallet prompt for CI, while Seed Vault's PIN stays manual to match a real Seeker.

### D18 (2026-10-19): Skin drawn to scale from public measurements, perfectly symmetric
- **Decided:** draw the frame in code (Swift/CoreGraphics) from the official 73.5 × 154.8 mm spec and measurements taken from Solana Mobile's official renders (button positions, corner radius) and review photos (camera). No photos or logos are copied. Every side gets exactly the same border (body height rounded 0.1 mm to make that true) and symmetric shading. `check-skin.swift` verifies it.
- **Why:** the user wants it "pixel perfect" and recognisably a Seeker, while we can't ship Solana Mobile's artwork (D6).

### D19 (2026-10-19): Theme via Android settings + a wallpaper activity in the SMS Test Wallet
- **Decided:** dark mode and Material You palette (`#9945FF`) through `cmd uimode` / `theme_customization_overlay_packages`. The wallpaper is set by `ThemeActivity` in the SMS Test Wallet, because Android has no shell command for it.
- **Why:** no custom system image needed. Everything is reversible, and `sms setup` applies it.

### D20 (2026-10-19): Corner radius 9.7 mm so the emulator's layers can't misalign
- **Decided:** body corner 9.7 mm (render ~10.8), metal band 0.9 mm. The mask repaints the body in its corners, the glass is pure black and runs under the display edge, and the colors are sampled from the official renders.
- **Why:** the emulator draws the display rectangle over the frame and scales those two layers differently. Any metal inside the display rectangle showed as square notches or steps. At 9.7 mm the metal never enters it, which is the only geometry that looks right at every window size.

### D21 (2026-10-19): Display overlay for camera cutout, corners and status bar
- **Decided:** our own static framework overlay (cutout path, status bar height 134 px, corner radii) in `/product/overlay`, prebuilt APK embedded in `sms`.
- **Why:** that's how real devices tell Android about their hardware, so apps see the same `DisplayCutout` and rounded-corner insets as on a Seeker, and the status bar lines up with the camera. Bonus: apps that handle cutouts can now be tested properly.

### D22 (2026-10-19): Theme follows the real Seeker: light mode, lavender, navy/teal wallpaper
- **Decided:** replace the first guess (dark + Solana purple/green) with values measured from real-device photos: light mode, Material You seed `#7B6EC6`, and a navy → black → blue-teal wallpaper (our own art in those colors).
- **Why:** the goal is that the virtual Seeker looks like a real one. The first theme was a "Solana brand" guess, not the device's actual look.

### D23 (2026-10-19): System colors derived from the wallpaper; wallpaper colors calibrated
- **Decided:** stop forcing a palette. Use Material You `color_source: home_wallpaper` like stock Android, and redraw the wallpaper from the review photo after correcting the camera's color cast (the photo's white was `#C0B4E3`).
- **Why:** the user said the colors still weren't right. The lavender came from the Seed Vault Wallet app's own UI, not the system. The uncorrected photo values were too purple/teal.

### D24 (2026-10-19): Home screen written into the launcher database
- **Decided:** `sms setup` writes the Seeker arrangement into the Pixel launcher's `favorites` table. "dApps" (in the dApp Store spot) and "Wallet" entries with our own icons ship in the SMS Test Wallet APK.
- **Why:** the user wants the home screen to look like a real Seeker. We can't ship the real dApp Store or Seed Vault Wallet, so our entries take their places and stay useful (dApps lists your installed apps).

### D25 (2026-12-01): Private AVD folder + self-healing start
- **Decided:** keep the virtual Seeker in `~/.sms/avd` (via `ANDROID_AVD_HOME`) and make `sms start` rebuild it when missing.
- **Why:** the Seeker was wiped from the shared `~/.android/avd`. The user asked that nothing can delete it. A private folder avoids other tools' cleanups, and self-healing covers anything else (we can't make files undeletable while the emulator needs to write them).

### D26 (2026-12-01): Seeker Playground replaces Fake dApp; one "Seeker dark" look for our apps
- **Decided:** ship our own test dApp, **Seeker Playground** (`android/sms-playground`): a checklist of real flows (Sign in with Solana, sign message, send 0.001 SOL, airdrop) with inline, copyable proof and a "Run all" button. It takes the Fake dApp's home-screen spot. The Wallet, dApps and approval screens move to Jetpack Compose with a bottom-sheet approval. All our apps use one fixed **Seeker dark** palette: the wallpaper's navy → near-black → teal gradient behind see-through cards, one mint accent, compact headers. Wallpaper-derived Material colors are not used inside the apps.
- **Why:** the user wanted a "top notch" dApp and wallet that "look like a real Solana Mobile native thing, not an app made by Google". The stock Material look (pale lavender, tall app bars) read as generic Android. The wallet also gained Sign in with Solana (SIWS), and the Playground checks every signature in-app with BouncyCastle Ed25519, because Android's own Ed25519 KeyFactory belongs to the Keystore and can't import a public key.

### D27 (2026-12-03): Fast start only from a snapshot that matches the disk
- **Decided:** use our own named snapshot and compare every disk file before loading it. When in doubt, boot normally.
- **Why:** on 2026-12-02 an old snapshot replaced newer phone data after a crash. A "clean stop" flag alone isn't enough: it was written even if the emulator crashed while stopping, and it missed runs outside `sms`.

### D28 (2026-12-03): APK hashes are built into `sms`
- **Decided:** hashes live inside the program, and each version downloads only its own release.
- **Why:** Seed Vault runs with special access. A checksum file stored next to the APK could be swapped together with it.

### D29 (2026-12-03): The fake Genesis Token copies a real one
- **Decided:** same size, authority and extensions as a real one on mainnet. Playground uses the same check as the official package.
- **Why:** with a looser copy, an app could pass here and fail on a real Seeker, or the other way round.
