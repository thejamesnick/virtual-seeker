---
version: 1
slug: "dev-sms-playground-playgroundactivity-kt-c8c13e9e"
primary_target: "android/sms-playground/src/main/java/dev/sms/playground/PlaygroundActivity.kt"
related_targets: ["android/sms-wallet/app/src/main/java/dev/sms/wallet/MwaActivity.kt","android/sms-wallet/app/src/main/java/dev/sms/wallet/MainActivity.kt","android/sms-wallet/app/src/main/java/dev/sms/wallet/DappsActivity.kt"]
---

# Seeker Playground + SMS Test Wallet screens

Scope: Seeker Playground (test dApp) main screen; SMS Test Wallet approval sheet, status screen and dApps screen. Mode: Operate.
Audience: developers testing Solana Mobile wallet flows on the virtual Seeker, and people watching demos (equal weight).
Job: run a wallet flow in one tap and see at a glance whether it worked, with copyable proof (addresses, signatures).
Constraints: feel native to the virtual Seeker; fast; stable unique visible labels for scripts (Connect wallet, Sign in with Solana, Sign message, Send 0.001 SOL, Airdrop 1 SOL, Run all, Approve, Decline).

## Direction contract
THESIS: The screen is a test checklist, not a dashboard: each wallet flow is a row you tap to run, and its proof lands inline under it. Refuses the default of a button grid plus a separate log.
OWN-WORLD: Material 3 with dynamic color from the Seeker's navy/teal wallpaper, light by default with a first-class dark scheme. Tonal surfaces, rounded list rows, leading icons in tonal circles, monospace only for addresses and signatures, copy affordances on every value.
STORY: Connect once, then tap flows (or Run all); each row turns ✓ or ✕ with the reason and the signature to copy. The wallet answers in a bottom sheet that says who is asking, for what, on which network.
FIRST VIEWPORT: Top app bar "Playground"; account panel (status dot, address + copy, balance, network segmented button, Connect); "Tests" header with Run all; the five flow rows fill the rest. Approval sheet: requester, request title, details, Decline / Approve pinned at the bottom.
FORM: Test checklist, 2nd on my ordered list (1 button grid + log, 2 test checklist, 3 list + tabs, 4 nav tabs, 5 console split, 6 cards + Run all FAB, 7 chat timeline); dealt card chosen by the user ("use the best one"). seed:72fd2e5cb97215d5
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
