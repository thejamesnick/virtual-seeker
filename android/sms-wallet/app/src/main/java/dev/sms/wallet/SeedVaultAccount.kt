package dev.sms.wallet

import android.content.Context
import android.net.Uri
import com.solanamobile.seedvault.Wallet
import com.solanamobile.seedvault.WalletContractV1

/** Account `m/44'/501'/<slot>'` of the seed authorized in Seed Vault. */
data class SeedVaultAccount(
    val authToken: Long,
    val publicKey: ByteArray,
    val address: String,
    val derivationPath: Uri,
) {
    companion object {
        fun pathForSlot(slot: Int): Uri = Uri.parse("bip32:/m/44'/501'/${slot.coerceIn(0, 1)}'")

        private const val PREFS = "sms_wallet"
        private const val KEY_AUTH_TOKEN = "auth_token"

        /** Loads the active account slot if a seed is already authorized for this wallet, else null. */
        fun load(context: Context, slot: Int = AccountSlot.get(context)): SeedVaultAccount? {
            val token = savedAuthToken(context) ?: findAuthorizedSeed(context) ?: return null
            return accountFor(context, token, pathForSlot(slot))
        }

        fun saveAuthToken(context: Context, authToken: Long) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong(KEY_AUTH_TOKEN, authToken).apply()
        }

        fun clear(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_AUTH_TOKEN).apply()
        }

        private fun savedAuthToken(context: Context): Long? {
            val token = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_AUTH_TOKEN, -1)
            return token.takeIf { it != -1L }
        }

        /** An auth token Seed Vault already granted this app (e.g. after a reinstall of our prefs). */
        private fun findAuthorizedSeed(context: Context): Long? = runCatching {
            Wallet.getAuthorizedSeeds(
                context,
                arrayOf(WalletContractV1.AUTHORIZED_SEEDS_AUTH_TOKEN, WalletContractV1.AUTHORIZED_SEEDS_AUTH_PURPOSE),
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getInt(1) == WalletContractV1.PURPOSE_SIGN_SOLANA_TRANSACTION) return@use c.getLong(0)
                }
                null
            }
        }.getOrNull()?.also { saveAuthToken(context, it) }

        private fun accountFor(context: Context, authToken: Long, path: Uri): SeedVaultAccount? = runCatching {
            Wallet.getAccounts(
                context,
                authToken,
                arrayOf(
                    WalletContractV1.ACCOUNTS_BIP32_DERIVATION_PATH,
                    WalletContractV1.ACCOUNTS_PUBLIC_KEY_RAW,
                    WalletContractV1.ACCOUNTS_PUBLIC_KEY_ENCODED,
                ),
            )?.use { c ->
                while (c.moveToNext()) {
                    if (c.getString(0) == path.toString()) {
                        return@use SeedVaultAccount(authToken, c.getBlob(1), c.getString(2), path)
                    }
                }
                null
            }
        }.getOrNull()
    }

    override fun equals(other: Any?) = other is SeedVaultAccount && other.authToken == authToken && other.publicKey.contentEquals(publicKey)
    override fun hashCode() = publicKey.contentHashCode()
}
