package dev.sms.wallet

import android.content.Context

/**
 * How the wallet answers dapp requests (connect / sign). Seed Vault still asks for its own PIN,
 * exactly like on a real Seeker.
 *
 * Set from the app, or from a script:
 *   adb shell am start -n dev.sms.wallet/.MainActivity --es policy approve
 */
enum class Policy(val label: String) {
    ASK("Ask me"),
    APPROVE("Always approve"),
    REJECT("Always reject");

    companion object {
        private const val PREFS = "sms_wallet"
        private const val KEY = "policy"

        fun get(context: Context): Policy =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
                ?.let { name -> entries.firstOrNull { it.name.equals(name, ignoreCase = true) } } ?: ASK

        fun set(context: Context, policy: Policy) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, policy.name).apply()
        }

        fun parse(value: String?): Policy? = entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
    }
}

/**
 * Fault-injection mode for testing dApp error handling:
 *   adb shell am start -n dev.sms.wallet/.MainActivity --es fault slow_rpc
 */
enum class FaultMode(val label: String) {
    NORMAL("Normal"),
    SLOW_RPC("Slow RPC"),
    RPC_ERROR("RPC err"),
    EXPIRED_AUTH("Bad auth"),
    INVALID_SIG("Bad sig");

    companion object {
        private const val PREFS = "sms_wallet"
        private const val KEY = "fault_mode"

        fun get(context: Context): FaultMode =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
                ?.let { name -> entries.firstOrNull { it.name.equals(name, ignoreCase = true) } } ?: NORMAL

        fun set(context: Context, mode: FaultMode) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, mode.name).apply()
        }

        fun parse(value: String?): FaultMode? = entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
    }
}

/**
 * Seed Vault account index (`m/44'/501'/0'` or `m/44'/501'/1'`):
 *   adb shell am start -n dev.sms.wallet/.MainActivity --ei account 1
 */
object AccountSlot {
    private const val PREFS = "sms_wallet"
    private const val KEY = "account_slot"

    fun get(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, 0).coerceIn(0, 1)

    fun set(context: Context, slot: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, slot.coerceIn(0, 1)).apply()
    }
}
