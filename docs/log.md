# Work log

## 2026-10-18
- Read About.txt (original concept).
- Researched Solana Mobile: Seeker OS, MWA, Seed Vault, dApp Store, existing tooling, emulator/CI, Rust crates. Report in [reports/](../reports/).
- Key finding: the official `solana-mobile` CLI exists and does a generic emulator, but no "virtual Seeker" exists → new direction (decisions D1–D6).
- Set up the dev Mac: SDK command-line tools, Android 16 image, Solana CLI 4.3.1 (+ libusb fix), Surfpool 1.6.1, wallet APKs, Solana Mobile source repos, Maestro. Details in [05-dev-setup.md](05-dev-setup.md).
- Wrote project docs.
- All tools verified working (see dev-setup "Verified" table).
- Built the first virtual Seeker: `Seeker` AVD (Android 16, 1200x2670, density 480), booted in ~18 s.
- Device identity changed to Seeker / solanamobile / Solana Mobile Inc. via writable system + build.prop edits. Settings shows Model: Seeker. Details in [06-virtual-seeker.md](06-virtual-seeker.md).
- **Next:** build + install the Seed Vault Simulator with a test seed, then a wallet + one MWA sign flow on Surfpool.

## 2026-10-19
- MWA on the virtual Seeker: fakedapp ↔ fakewallet authorize, sign txn (signature verified), decline (`-3`). ✅
- Surfpool 1.6.1 running offline on :8899, forwarded with `adb reverse`.
- Built Seed Vault Simulator + Seed Vault fakewallet from source (Gradle 9.7.1).
- Installed the simulator as a **privileged system app** (`install-seed-vault.sh`). Imported public test seed `SMS-test-seed`.
- Wallet ↔ Seed Vault: authorize, derive keys (match `solana-keygen`), sign, decline. ✅
- Found and fixed: SwiftShader freezes → `-gpu host` (6 s boot); stale-dump bug in `tap.sh`.
- Key finding: no official wallet does MWA + Seed Vault together → we build a bridge wallet (D10).
- Details in [07-wallet-and-seed-vault.md](07-wallet-and-seed-vault.md).
- Step 0 (prove it by hand) done, except the bridge wallet and the localnet send.
- Built the **`sms` Rust CLI v0.1** (`crates/sms-core` + `crates/sms-cli`): doctor, setup, start, stop, install, logs, devices. Installed with `cargo install --path crates/sms-cli`.
- Tested all commands on the virtual Seeker. A fresh device built from zero by `sms setup` in 112 s (identity + privileged Seed Vault + wallet). Start in 6 s. Details in [08-sms-cli.md](08-sms-cli.md).
- **Next:** test on a fresh machine, prebuilt Seed Vault APK, then the bridge wallet (D10) or the desktop app (v0.2).
- **Test seed loaded automatically:** decoded the simulator's `seed_collection.pb`, `sms setup` now writes the public test seed itself (D15).
- **Seed Vault APK built automatically** from a pinned seed-vault-sdk commit when missing (D16).
- Fresh-user run (empty sms home, no vendor/, new device): **fully hands-off, 172 s**. The wallet authorized the auto-loaded seed, got the expected keys, and signed. Details in [09-auto-seed-vault.md](09-auto-seed-vault.md).
- **Next:** test on a truly fresh Mac/Linux, then the bridge wallet (D10) or the desktop app (v0.2).
- **SMS Test Wallet (bridge wallet) built:** `android/sms-wallet`. MWA outside, Seed Vault inside. Full real-Seeker path tested: fakedapp authorize, sign txn (signature verified by the app), sign msg, decline, scripted approve policy. Added to `sms setup`/`doctor`/`logs` (D17). Details in [10-sms-test-wallet.md](10-sms-test-wallet.md).
- **Git:** repo initialised, first commit `1f727bd` (author thejamesnick).
- **Skin:** drew a Seeker frame to scale (official 73.5×154.8 mm + measurements from official renders and a review photo). Made it pixel-perfect symmetric after feedback (23 px metal + 42 px black on every side, verified by `check-skin.swift`). Found that the emulator's live window scales frame and screen by slightly different factors (±1–2 px).
- **Theme:** dark mode, Solana-purple system palette, Seeker-style wallpaper (via `ThemeActivity`). All applied by `sms setup`.
- **Localnet sign-and-send ✅:** airdrop + sign-and-send through SMS Test Wallet → Seed Vault → Surfpool, confirmed `Status: Ok`. **v0.1 goal reached.**
- Details: [10-sms-test-wallet.md](10-sms-test-wallet.md), [11-seeker-look.md](11-seeker-look.md).
- **Fixed "square corners / status bar looks off"** (user report): the display rectangle was painted over the rounded metal corners. Mask now repaints the body, glass is pure black with underlap, corner radius 9.7 mm so frame and display layers only meet black-on-black (D20). Colors re-sampled from official renders (cool slate metal). Verified live in white and dark apps.
- **Status bar fixed** (user report: too close to the edge / too high): Seeker display overlay with the camera-hole cutout, rounded corners, and status bar height centered on the camera. Clock/icon margins tuned by measurement to ~82 px each side (D21). Added to `sms setup` + `doctor`.
- **Theme matched to a real Seeker** from review photos: light mode, lavender system colors (`#7B6EC6` seed), navy/black/teal wallpaper (D22).
- **Colors refined** (user: "not there yet"): wallpaper redrawn with photo values corrected for the camera's color cast (slate-navy middle, gray-teal bottom). System colors now derived from the wallpaper (Material You) instead of a forced lavender (D23).
- **Home screen like a real Seeker:** grid + dock arranged to match the real layout. New "dApps" (dApp Store spot) and "Wallet" icons/screens. Edge-to-edge and status-bar-icon fixes in the wallet screens (D24).
- **Fixed stray black dot (top-left):** an emulator test overlay (left punch hole) re-enabled itself after a reboot. `sms setup` now deletes all `DisplayCutoutEmulation*` overlays; doctor checks they're gone.

## 2026-12-01
- Found the Seeker AVD deleted (shared `~/.android/avd` had been cleaned; Android Studio updated to JBR 25.0.4). Rebuilt with `sms setup` in 140 s.
- **Protection:** devices now live in `~/.sms/avd` (auto-migrated) and `sms start` self-heals by rebuilding a missing device (tested: 150 s). (D25)
- Home screen trimmed to **Solana only** (dApps, Fake dApp, Wallet + dock), per the user. Fixed the launcher keeping the old layout in memory (restart after the DB write).
- **Seeker Playground** (new test dApp) built and added to `sms setup` + the home screen (Fake dApp spot). All four flows pass on Localnet: SIWS verified, message verified, send confirmed, airdrop received. "Run all" now signs in first. (D26)
- **Wallet redone in Compose:** Wallet status screen, dApps list, and a bottom-sheet approval that floats over the asking app. Added Sign in with Solana. APKs shrunk with R8 (45 MB → 3–4 MB).
- **Fixed:** "Signature invalid" in the Playground (Android's Ed25519 KeyFactory is Keystore-only → BouncyCastle); approval sheet's black status bar (own translucent theme).
- **Look:** per the user, dropped the stock-Android look (lavender, tall app bars) for **Seeker dark**: wallpaper gradient backdrop, glass cards, mint accent, compact scrolling headers. Original dApps/Wallet logos restored after a reinstall wiped the home icons.
- Note: the debug signing key changed since October, so updating an old wallet needs a one-time uninstall (then reconnect Seed Vault, PIN 1234).
- **Fixed Devnet "wallet declined":** the Playground reused its Localnet auth token on Devnet; the wallet ties each token to its chain, so it refused. Tokens are now kept per network, and a refused or expired token falls back to a fresh connect once. Tested Localnet → Devnet connect.
- **Live balance:** the Playground re-reads the balance every 3 s (Localnet) / 6 s (Devnet) while it's on screen and connected, so faucet airdrops and outside transfers show up on their own. Stops in the background; a failed read keeps the last value. Tested: 2 SOL sent from the host appeared within seconds.
- **Devnet airdrop → web faucet:** on Devnet the Airdrop row now copies the address and opens faucet.solana.com (the RPC faucet refuses apps). Label and icon change on Devnet; Localnet keeps the in-app airdrop. Tested: address on the clipboard, Chrome opened (first-run screen on a fresh device).

## 2026-12-02: New README photo
- Replaced `docs/img-virtual-seeker.png` (used by the README and `docs/11-seeker-look.md`) with today's home screen: dApps folder, Playground, Wallet and the dock. The old one still showed the stock Google apps from before the Solana-only home screen.
- Made the same way as before: `profiles/seeker/skin/make-preview.swift` puts an `adb` screenshot into the phone frame, scaled to 432 × 900.

## 2026-12-02: A crash can no longer roll the phone back
- The emulator crashed (segfault). The next `sms start` loaded the only quick-boot snapshot, from 1 December, and that replaced newer phone data.
- `sms start` now passes `-no-snapshot`: every start is a normal boot from the newest data. Slower, but safe.
- `sms stop` runs `sync` on the phone before closing it.

## 2026-12-03: Safe fast starts and checked downloads
- Fast start is back, without the rollback risk. `sms stop` saves its own snapshot, `sms_clean`, and records the size and time of every disk file only after the emulator answers OK. `sms start` uses the snapshot only if the disk still matches. Anything else is a normal boot.
- Tested on a throwaway AVD, then deleted: clean stop, forced crash with new data, crash during stop, running outside `sms`, clean again. No file was lost.
- Downloaded APKs must match a SHA-256 hash that the release build puts inside `sms`. A build without hashes doesn't download APKs. Google's SDK packages must match Google's SHA-1; before, a missing checksum or tool was skipped.
- Not tested: the GitHub workflows, a real release download, Linux, a fresh machine.
- Seen once: the first `sms setup` stopped with "adb: unable to connect for root: closed". Running it again worked. Not fixed.

## 2026-12-03: Tested the new features (bugs found)
Throwaway AVD SmsFeatTest, Surfpool 1.6.1. Android unit tests: 7 pass.
- **Fake Genesis Token: broken.** `sms start --localnet` prints "Could not provision mock Seeker tokens": `surfnet_setAccount` wants hex data and `localnet.rs` sends base64. Nothing is created. `sms start` itself still succeeds.
- A scratch copy with hex does create the mint, the token account and the `.skr` account. There the group member extension is unreadable: the code writes type 22 (GroupMemberPointer), TokenGroupMember is 23. The metadata pointer names the group address, with no metadata there.
- Playground labels any Token-2022 account "Genesis Token" (from reading; it checks neither mint nor group).
- **`sms tx`: works** for a good transaction, a failed one, a bad signature, an unknown one, and no network. `--json` works on a good one. A failed transaction still exits 0 (lookup worked), so scripts must read the status.
- **Wallet settings by adb: work on a fresh start only.** With the wallet already open, plain `am start` ignores the extras; `--activity-single-top` works. `am start -S` works too.
- **"Always reject" is skipped on first use:** with no Seed Vault account yet, an app's connect request opens Seed Vault before the policy is checked.
- `invalid_sig` does not affect sign-and-send (from reading).
- An unknown fault name is ignored. Account 9 becomes account 1, but the log says 9.
- Not tested yet (need a PIN): signing with each error mode, account 1 signing, the Maestro flow. `--devnet` and `--no-seeker-tokens` not tested.

### Fixed the same day
- **Fake Genesis Token:** now created. Account data is sent as hex. The mint copies a real mainnet one: 450 bytes, authority `GT2zuH…` (was the group address), the same five extensions, group member type 23. `sms start --localnet` creates it and `--no-seeker-tokens` skips it. The `.skr` record is still a made-up layout, so real AllDomains lookups won't find it.
- **Playground:** shows "Genesis Token" only if the mint's group and metadata are both the SGT group (`GenesisToken.kt`, same rule as `@solana-mobile/skr-genesis-token`). 5 new tests.
- **Wallet:** `MainActivity` is `singleTop`, so adb settings work while it is open. "Always reject" now declines before opening Seed Vault. Account 9 is logged as 1.
- **`invalid_sig`:** now also corrupts sign-and-send. Not run yet (needs a PIN).
- Tests: 18 Rust, 12 Android, all pass. Reject on first use and adb settings checked on SmsFeatTest.
- Not tested: signing in each error mode, account 1 signing, the Playground label on screen, the Maestro flow, the official npm package itself, `sms tx --devnet`.

### PIN tests, same day
- Works: Genesis Token label on Localnet; connect; Normal mode sign in, sign message and send on Devnet; "Bad sig" makes Playground report the signed message as invalid.
- "Bad sig" on send: the wallet broke the signature, but the send failed first with "Blockhash not found" (the bug below). Retry skipped, so not proven.
- **Found and fixed:** "Blockhash not found" on Localnet sends. The wallet set no `preflightCommitment`, so the network used "finalized", which refuses a blockhash under about 8 s old. Repeats every time from the Mac (0, 3, 5, 7 s fail; 10 s works); with "confirmed" all work. `Rpc.kt` now defaults to "confirmed". A real app's own choice still wins. Installed on SmsFeatTest but no send was tried with it (skipped).
- A transaction older than 20 to 40 s is refused on Localnet (250 ms slots), so a slow approval can fail too.
- Skipped: RPC error, slow RPC, bad auth, account 1, Maestro flow.

### First GitHub CI run (2026-12-03)
- Rust job passed. Android job failed in setup, before our code ran: `setup-android` asks for the SDK package `tools`, which no longer exists. Set `packages: ''` in both workflows. The same Gradle command passes on macOS from a clean clone.
- The e2e job was skipped, but its Surfpool link was a 404 (the file is `linux-x64`). Now pinned to v1.6.1 and checked by hash.
- Not yet rerun on GitHub.

### Second GitHub CI run (2026-12-03)
- Rust and Android passed. The e2e job failed: `upload-artifact` kept the folder path, so the APKs were not where the job looked. They are now collected into one folder with their final names.
- Also fixed before it could fail: `sms setup` always booted with `-gpu host`, and GitHub has no graphics card. `SMS_GPU` now sets the default GPU mode for setup.
- The Maestro flow now answers PIN prompts in a loop instead of at four fixed moments. A failed e2e run saves its logs and a screenshot.
- The e2e job has still not run past setup.

### Third GitHub CI run (2026-12-03)
- `sms setup` and `sms start --localnet` worked on Linux for the first time: Seeker booted, Seed Vault privileged, Surfpool up, mock Genesis Token created.
- The e2e job then failed with `adb: command not found`. The workflow now adds the SDK's `platform-tools` to PATH. The Maestro flow has still not run.

### Fourth GitHub CI run (2026-12-03)
- The Maestro flow ran for the first time. It opened Playground, chose Localnet and typed the first Seed Vault PIN, then sign-in failed: "Timed out waiting for response with id=1".
- Cause: first connect needs two PINs, the first took about 80 s on GitHub's machine (software graphics; the on-screen keyboard also froze), and the MWA client gives up after 90 s.
- Changed for CI only: quarter-size screen with the same layout, no animations, no on-screen keyboard, 60 s settle time, and a new `wallet-connect.yaml` flow that uses the first PIN before Playground starts its timer. Not yet rerun on GitHub.

### Fifth GitHub CI run (2026-12-04)
- The timeout fix worked: the wallet connected, and three PINs went through. Sign in, sign message, airdrop and send all worked on Linux. The proof is in the saved screenshot and Surfpool log: both signatures verified, one transaction processed, balance 0.9990 SOL (1 SOL minus the send and fee).
- The e2e job still failed because the flow looked for "1 SOL received" without scrolling. That row, and "Transaction confirmed", are below the bottom of the screen. The flow now scrolls to each result. Not yet rerun on GitHub.

### Sixth GitHub CI run (2026-12-04)
- All three jobs passed (Rust, Android, e2e) on commit 1db0d00, run 47262264525. This is the first full end-to-end pass on GitHub: virtual Seeker boots on Linux, Seed Vault PINs go in, and Playground's sign in, sign message, airdrop and send all pass on Localnet.
- The PR is ready to merge. Not merged yet.
