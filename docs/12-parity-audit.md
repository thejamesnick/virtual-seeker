# Real Seeker vs. Virtual Seeker Parity Audit

Goal (Decision D2): prove *"works on virtual Seeker → works on real Seeker"* by running identical checks over `adb` on both devices (`sms devices` labels them `virtual Seeker` and `real Seeker`).

## 1. Device & Display Matrix
Run against both serials (`adb -s <serial> ...`):

| Check | Command | Expected on Real Seeker | Status on Virtual Seeker |
|---|---|---|---|
| `ro.product.model` | `getprop ro.product.model` | `Seeker` | ✅ `Seeker` |
| `ro.product.brand` | `getprop ro.product.brand` | `solanamobile` | ✅ `solanamobile` |
| `ro.product.manufacturer` | `getprop ro.product.manufacturer` | `Solana Mobile Inc.` | ✅ `Solana Mobile Inc.` |
| Android version | `getprop ro.build.version.release` | `16` (API 36) | ✅ `16` (API 36) |
| Screen size | `wm size` | `1200x2670` | ✅ `1200x2670` |
| Screen density | `wm density` | Verify (`480`?) | ✅ `480` |
| Display cutout | `dumpsys display \| grep Cutout` | Centered punch-hole | ✅ Centered 48 px circle |
| Status bar height | `dumpsys window \| grep statusBars` | Verify exact px | ✅ `134` px |

## 2. MWA + Seed Vault Flow Matrix
| Flow | Virtual Seeker | Real Seeker (USB) | Notes |
|---|---|---|---|
| `authorize` + Seed Vault connection | ✅ | ⏳ Needs physical device | `m/44'/501'/0'` & `'1'` |
| Sign In With Solana (SIWS) | ✅ | ⏳ | Ed25519 verified in Playground |
| `sign_messages` (off-chain) | ✅ | ⏳ | |
| `sign_transactions` (legacy + v0) | ✅ | ⏳ | |
| `sign_and_send_transactions` | ✅ | ⏳ | Localnet via Surfpool; Devnet RPC |
| User decline (`-3`) & fault modes | ✅ | ⏳ | `sms-wallet` fault injection |

## 3. Known Hardware/Platform Limits (Cannot Be Emulated)
- Hardware TEE / secure element key storage and TEEPIN device attestation.
- Mainnet minting of a genuine Seeker Genesis Token (`GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te`) or `.skr` domain (mocked on `--localnet` via Surfpool cheatcodes).
- Proprietary Solana Mobile system apps (dApp Store, Seed Vault Wallet) replaced by open-source equivalents (`dApps`, `SMS Test Wallet`, `Seed Vault Simulator`).
