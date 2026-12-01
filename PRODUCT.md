# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users
Two audiences, weighted equally (confirmed):
- **Developers** building Solana Mobile apps who don't own a Seeker. They use the virtual Seeker daily to check that their app's wallet flows (connect, Sign In With Solana, sign, send) work before release, often while watching logs on their computer.
- **People seeing a demo or screenshots**: hackathon judges, the Solana community, the Solana Mobile team. They judge the project from how these screens look and behave.

## Product Purpose
Virtual Seeker is a free, open-source virtual Solana Seeker phone on the computer (Android emulator + Seeker identity + Seed Vault + a built-in-style wallet). The on-device apps make that real:
- **Seeker Playground**: a test dApp that exercises Mobile Wallet Adapter end to end (connect, Sign In With Solana, sign message, send SOL, airdrop) on Localnet or Devnet, and shows each result with signature verification.
- **SMS Test Wallet**: stands in for the Seeker's built-in wallet. dApp requests arrive over MWA, the wallet asks for approval, and Seed Vault does the signing (PIN 1234 on the test seed).
Success: a developer can see in seconds whether a flow worked, and a viewer immediately understands what the project does.

## Positioning
The only virtual *Seeker*: the official tooling gives a generic Android emulator with a test wallet. Here the full Seeker path (app → MWA → built-in wallet → Seed Vault) runs on a device that reports itself as a Seeker, with the Seeker screen, camera cutout and look.

## Operating Context
- Runs inside the Android emulator window on a Mac (scaled ~56%), next to a terminal running `sms logs`.
- Virtual Seeker: Android 16, 1200×2670, density 480, light mode, system colors derived from a navy/teal wallpaper, centered punch-hole camera, rounded corners.
- Flows are also driven by scripts/CI that tap buttons by their visible label (`profiles/seeker/tap.sh`, Maestro).
- Networks: Localnet (Surfpool on the computer via `adb reverse`, free airdrops) and Devnet (public, faucet often refuses airdrops).

## Capabilities and Constraints
- Kotlin Android apps; Playground uses the MWA client library, the wallet uses walletlib + the Seed Vault Wallet SDK.
- Test funds only. The seed is a public test phrase; never invite real funds.
- Must feel like it belongs on a Seeker (match the device's look) (confirmed).
- Must be fast: every test flow in as few taps as possible (confirmed).
- Must stay easy to automate: stable, unique, visible labels on actions (confirmed).
- Addresses, signatures and similar values must be easy to copy (user request).
- Icons where they aid recognition (user request).

## Brand Commitments
- Name: "Virtual Seeker" (project), "Seeker Playground" and "SMS Test Wallet" / "Wallet" (apps), `sms` (CLI).
- Community project, not affiliated with Solana Mobile: no Solana Mobile logos or copied artwork (decision D6 in docs/decisions.md).

## Evidence on Hand
- Working flows verified on device: connect, sign transaction, sign message, decline, sign-and-send confirmed on localnet (docs/10-sms-test-wallet.md).
- Screens of a real Seeker are known only from review photos (docs/11-seeker-look.md). No user testimonials or usage numbers exist; don't invent any.

## Product Principles
1. Show the truth: every result says what happened and whether the signature verified.
2. One tap per test: no setup screens between the developer and the flow.
3. Belongs on a Seeker: native to the device, not a web page in a phone.
4. Scriptable by default: labels are stable and unique.

## Accessibility & Inclusion
No product-specific standard confirmed. Follow Android defaults: 48dp touch targets, TalkBack labels, contrast in light and dark themes, respect font scaling.
