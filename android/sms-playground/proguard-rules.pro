# Mobile Wallet Adapter and Seed Vault SDKs use reflection/JSON; keep them whole.
-keep class com.solana.** { *; }
-keep class com.solanamobile.** { *; }
-dontwarn com.solana.**
-dontwarn com.solanamobile.**
-dontwarn org.bouncycastle.**
