package dev.sms.wallet

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.solana.mobilewalletadapter.common.ProtocolContract
import com.solana.mobilewalletadapter.walletlib.association.AssociationUri
import com.solana.mobilewalletadapter.walletlib.authorization.AuthIssuerConfig
import com.solana.mobilewalletadapter.walletlib.protocol.MobileWalletAdapterConfig
import com.solana.mobilewalletadapter.walletlib.scenario.AuthorizeRequest
import com.solana.mobilewalletadapter.walletlib.scenario.AuthorizedAccount
import com.solana.mobilewalletadapter.walletlib.scenario.DeauthorizedEvent
import com.solana.mobilewalletadapter.walletlib.scenario.LocalScenario
import com.solana.mobilewalletadapter.walletlib.scenario.ReauthorizeRequest
import com.solana.mobilewalletadapter.walletlib.scenario.Scenario
import com.solana.mobilewalletadapter.walletlib.scenario.SignAndSendTransactionsRequest
import com.solana.mobilewalletadapter.walletlib.scenario.SignInResult
import com.solana.mobilewalletadapter.walletlib.scenario.SignMessagesRequest
import com.solana.mobilewalletadapter.walletlib.scenario.SignTransactionsRequest
import com.solanamobile.seedvault.SigningRequest
import com.solanamobile.seedvault.Wallet
import com.solanamobile.seedvault.WalletContractV1
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The bridge: Mobile Wallet Adapter requests from a dapp come in here, and every key operation
 * goes to Seed Vault (which shows its own approval + PIN), like the Seeker's built-in wallet.
 */
class MwaActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var scenario: Scenario? = null

    /** The request waiting for a Seed Vault result. */
    private var pending: Pending? = null

    private sealed interface Pending {
        data class Connect(val request: AuthorizeRequest) : Pending
        data class SignTx(val request: SignTransactionsRequest, val account: SeedVaultAccount) : Pending
        data class SignAndSend(val request: SignAndSendTransactionsRequest, val account: SeedVaultAccount) : Pending
        data class SignMsg(val request: SignMessagesRequest, val account: SeedVaultAccount) : Pending
        data class SignIn(val request: AuthorizeRequest, val account: SeedVaultAccount, val message: ByteArray) : Pending
    }

    /** The request on screen right now (policy "ask"). */
    private var prompt by mutableStateOf<Prompt?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent {
            SeekerTheme(backdrop = false) {
                prompt?.let { p ->
                    ApprovalSheet(
                        p,
                        onApprove = { prompt = null; p.onApprove() },
                        onDecline = { prompt = null; p.onDecline() },
                    )
                }
            }
        }
        if (!startSession(intent)) finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        scenario?.close()
        if (!startSession(intent)) finish()
    }

    override fun onDestroy() {
        scenario?.close()
        scope.cancel()
        super.onDestroy()
    }

    private fun startSession(intent: Intent?): Boolean {
        val uri = intent?.data ?: return false.also { Log.e(TAG, "No association URI") }
        val association = AssociationUri.parse(uri) ?: return false.also { Log.e(TAG, "Unsupported association URI $uri") }
        val config = MobileWalletAdapterConfig(
            10, // max transactions per request
            10, // max messages per request
            arrayOf<Any>(MobileWalletAdapterConfig.LEGACY_TRANSACTION_VERSION, 0),
            3_000L,
            arrayOf(ProtocolContract.FEATURE_ID_SIGN_TRANSACTIONS, ProtocolContract.FEATURE_ID_SIGN_IN_WITH_SOLANA),
        )
        scenario = association.createScenario(applicationContext, config, AuthIssuerConfig("sms-wallet"), Callbacks()).also {
            it.startAsync()
        }
        Log.i(TAG, "MWA session starting (policy=${Policy.get(this)})")
        return true
    }

    // ---- requests -------------------------------------------------------------------------------

    private fun onAuthorize(request: AuthorizeRequest) {
        val account = SeedVaultAccount.load(this)
        if (account == null) {
            if (Policy.get(this) == Policy.REJECT) {
                Log.i(TAG, "Declined authorize (policy=REJECT, no Seed Vault account yet)")
                request.completeWithDecline()
                return
            }
            // First use: ask Seed Vault to authorize a seed for this wallet, then continue.
            Log.i(TAG, "No Seed Vault account yet; asking Seed Vault to authorize a seed")
            pending = Pending.Connect(request)
            startActivityForResult(Wallet.authorizeSeed(this, WalletContractV1.PURPOSE_SIGN_SOLANA_TRANSACTION), REQ_AUTHORIZE_SEED)
            return
        }
        val name = request.identityName ?: "Unknown app"
        request.signInPayload?.let { payload ->
            // Sign In With Solana: connect + sign the standard sign-in message in Seed Vault, in one step.
            if (payload.domain == null) payload.domain = request.identityUri?.host
            val message = runCatching { payload.prepareMessage(account.publicKey) }.getOrElse {
                Log.w(TAG, "Invalid sign-in payload", it)
                request.completeWithDecline()
                return
            }
            decide(Prompt(
                Prompt.Kind.SIGN_IN, name, request.identityUri?.toString(), account.address, networkLabel(request.chain ?: request.cluster),
                message = message,
                onApprove = {
                    val bytes = message.toByteArray()
                    pending = Pending.SignIn(request, account, bytes)
                    startActivityForResult(
                        Wallet.signMessages(this, account.authToken, arrayListOf(SigningRequest(bytes, arrayListOf(account.derivationPath)))),
                        REQ_SIGN_IN,
                    )
                },
                onDecline = {
                    Log.i(TAG, "Declined sign-in for $name")
                    request.completeWithDecline()
                },
            ))
            return
        }
        decide(Prompt(
            Prompt.Kind.CONNECT, name, request.identityUri?.toString(), account.address, networkLabel(request.chain ?: request.cluster),
            onApprove = {
                Log.i(TAG, "Authorized $name with ${account.address}")
                request.completeWithAuthorize(
                    arrayOf(AuthorizedAccount(account.publicKey, account.address, "base58", "SMS test account", null, null, null)),
                    null,
                    "sms-wallet".toByteArray(),
                    null,
                )
            },
            onDecline = {
                Log.i(TAG, "Declined authorize for $name")
                request.completeWithDecline()
            },
        ))
    }

    private fun onSignTransactions(request: SignTransactionsRequest) = withAccount(request::completeWithAuthorizationNotValid) { account ->
        decide(Prompt(
            Prompt.Kind.SIGN_TRANSACTION, request.identityName ?: "Unknown app", request.identityUri?.toString(), account.address,
            networkLabel(request.chain ?: request.cluster),
            details = listOf("Transactions" to request.payloads.size.toString()),
            onApprove = { startSeedVaultTxSigning(request.payloads, account, Pending.SignTx(request, account)) },
            onDecline = { request.completeWithDecline() }))
    }

    private fun onSignAndSend(request: SignAndSendTransactionsRequest) = withAccount(request::completeWithAuthorizationNotValid) { account ->
        decide(Prompt(
            Prompt.Kind.SIGN_AND_SEND, request.identityName ?: "Unknown app", request.identityUri?.toString(), account.address,
            networkLabel(request.chain ?: request.cluster),
            details = listOf("Transactions" to request.payloads.size.toString(), "Sends to" to Rpc.urlForChain(request.chain ?: request.cluster)),
            onApprove = { startSeedVaultTxSigning(request.payloads, account, Pending.SignAndSend(request, account)) },
            onDecline = { request.completeWithDecline() }))
    }

    private fun onSignMessages(request: SignMessagesRequest) = withAccount(request::completeWithAuthorizationNotValid) { account ->
        if (request.addresses.none { it.contentEquals(account.publicKey) }) {
            request.completeWithAuthorizationNotValid()
            return@withAccount
        }
        decide(Prompt(
            Prompt.Kind.SIGN_MESSAGE, request.identityName ?: "Unknown app", request.identityUri?.toString(), account.address,
            networkLabel(request.chain ?: request.cluster),
            details = if (request.payloads.size > 1) listOf("Messages" to request.payloads.size.toString()) else emptyList(),
            message = request.payloads.first().readableText(),
            onApprove = {
                val signing = ArrayList(request.payloads.map { SigningRequest(it, arrayListOf(account.derivationPath)) })
                pending = Pending.SignMsg(request, account)
                startActivityForResult(Wallet.signMessages(this, account.authToken, signing), REQ_SIGN_MESSAGES)
            },
            onDecline = { request.completeWithDecline() }))
    }

    private inline fun withAccount(onMissing: () -> Unit, block: (SeedVaultAccount) -> Unit) {
        val account = SeedVaultAccount.load(this)
        if (account == null) {
            Log.w(TAG, "Signing request but no Seed Vault account")
            onMissing()
        } else {
            block(account)
        }
    }

    /** Asks Seed Vault to sign each transaction's message with our account. */
    private fun startSeedVaultTxSigning(payloads: Array<ByteArray>, account: SeedVaultAccount, next: Pending) {
        val messages = payloads.map { tx ->
            runCatching {
                val parsed = SolanaTx.parse(tx)
                require(SolanaTx.signerIndex(parsed, account.publicKey) >= 0) { "account is not a signer" }
                SolanaTx.message(tx, parsed)
            }.getOrNull()
        }
        if (messages.any { it == null }) {
            val valid = messages.map { it != null }.toBooleanArray()
            Log.w(TAG, "Invalid transaction payload(s): ${valid.toList()}")
            when (next) {
                is Pending.SignTx -> next.request.completeWithInvalidPayloads(valid)
                is Pending.SignAndSend -> next.request.completeWithInvalidSignatures(valid)
                else -> Unit
            }
            return
        }
        val signing = ArrayList(messages.map { SigningRequest(it!!, arrayListOf(account.derivationPath)) })
        pending = next
        startActivityForResult(Wallet.signTransactions(this, account.authToken, signing), REQ_SIGN_TRANSACTIONS)
    }

    // ---- Seed Vault results ---------------------------------------------------------------------

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val p = pending.also { pending = null } ?: return
        when (requestCode) {
            REQ_AUTHORIZE_SEED -> {
                val request = (p as Pending.Connect).request
                runCatching { Wallet.onAuthorizeSeedResult(resultCode, data) }
                    .onSuccess {
                        SeedVaultAccount.saveAuthToken(this, it)
                        onAuthorize(request)
                    }
                    .onFailure {
                        // NO_AVAILABLE_SEEDS can mean "already authorized"; try loading the account again.
                        if (SeedVaultAccount.load(this) != null) onAuthorize(request)
                        else {
                            Log.w(TAG, "Seed Vault did not authorize a seed", it)
                            request.completeWithDecline()
                        }
                    }
            }
            REQ_SIGN_TRANSACTIONS -> {
                val signatures = runCatching { Wallet.onSignTransactionsResult(resultCode, data).map { it.signatures[0] } }
                    .getOrElse { e -> return seedVaultFailed(p, resultCode, e) }
                when (p) {
                    is Pending.SignTx -> {
                        val signed = p.request.payloads.mapIndexed { i, tx ->
                            SolanaTx.withSignature(tx, p.account.publicKey, maybeCorrupt(signatures[i]))
                        }
                        Log.i(TAG, "Signed ${signed.size} transaction(s) via Seed Vault: ${signatures.joinToString { Base58.encode(it) }}")
                        p.request.completeWithSignedPayloads(signed.toTypedArray())
                    }
                    is Pending.SignAndSend -> send(p, signatures)
                    else -> Unit
                }
            }
            REQ_SIGN_IN -> {
                val p2 = p as Pending.SignIn
                val signature = runCatching { Wallet.onSignMessagesResult(resultCode, data).first().signatures[0] }
                    .getOrElse { e -> return seedVaultFailed(p, resultCode, e) }
                Log.i(TAG, "Signed in ${p2.request.identityName} via Seed Vault (${p2.account.address})")
                p2.request.completeWithAuthorize(
                    arrayOf(AuthorizedAccount(p2.account.publicKey, p2.account.address, "base58", "SMS test account", null, null, null)),
                    null,
                    "sms-wallet".toByteArray(),
                    SignInResult(p2.account.publicKey, p2.message, maybeCorrupt(signature), "ed25519"),
                )
            }
            REQ_SIGN_MESSAGES -> {
                val p2 = p as Pending.SignMsg
                val signatures = runCatching { Wallet.onSignMessagesResult(resultCode, data).map { it.signatures[0] } }
                    .getOrElse { e -> return seedVaultFailed(p, resultCode, e) }
                // MWA signed message payload = message bytes followed by the signature.
                val signed = p2.request.payloads.mapIndexed { i, msg -> msg + maybeCorrupt(signatures[i]) }
                Log.i(TAG, "Signed ${signed.size} message(s) via Seed Vault")
                p2.request.completeWithSignedPayloads(signed.toTypedArray())
            }
        }
    }

    private fun seedVaultFailed(p: Pending, resultCode: Int, e: Throwable) {
        Log.w(TAG, "Seed Vault signing failed (result=$resultCode)", e)
        when (p) {
            is Pending.SignTx -> p.request.completeWithDecline()
            is Pending.SignAndSend -> p.request.completeWithDecline()
            is Pending.SignMsg -> p.request.completeWithDecline()
            is Pending.Connect -> p.request.completeWithDecline()
            is Pending.SignIn -> p.request.completeWithDecline()
        }
    }

    private fun maybeCorrupt(signature: ByteArray): ByteArray =
        if (FaultMode.get(this) == FaultMode.INVALID_SIG && signature.isNotEmpty()) {
            Log.w(TAG, "Fault injection: corrupting signature")
            signature.clone().also { it[0] = (it[0].toInt() xor 0xff).toByte() }
        } else signature

    private fun send(p: Pending.SignAndSend, raw: List<ByteArray>) {
        val signatures = raw.map(::maybeCorrupt)
        val req = p.request
        val fault = FaultMode.get(this)
        val url = Rpc.urlForChain(req.chain ?: req.cluster)
        val signed = req.payloads.mapIndexed { i, tx -> SolanaTx.withSignature(tx, p.account.publicKey, signatures[i]) }
        scope.launch(Dispatchers.IO) {
            if (fault == FaultMode.RPC_ERROR) {
                Log.w(TAG, "Fault injection: simulating RPC submission failure")
                req.completeWithNotSubmitted(Array(signatures.size) { null })
                return@launch
            }
            if (fault == FaultMode.SLOW_RPC) {
                Log.i(TAG, "Fault injection: delaying RPC by 2.5s")
                kotlinx.coroutines.delay(2_500L)
            }
            val submitted = signed.map { tx ->
                runCatching { Rpc.sendTransaction(url, tx, req.skipPreflight, req.commitment, req.maxRetries, req.minContextSlot) }
                    .onSuccess { Log.i(TAG, "Sent transaction $it to $url") }
                    .onFailure { Log.w(TAG, "sendTransaction to $url failed", it) }
                    .isSuccess
            }
            if (submitted.all { it }) {
                req.completeWithSignatures(signatures.toTypedArray())
            } else {
                req.completeWithNotSubmitted(Array(signatures.size) { i -> if (submitted[i]) signatures[i] else null })
            }
        }
    }

    // ---- approval -------------------------------------------------------------------------------

    /** "solana:localnet" -> "Localnet", unknown -> "Default network". */
    private fun networkLabel(chain: String?): String = when (chain) {
        null -> "Default network"
        "solana:mainnet", "mainnet-beta" -> "Mainnet"
        else -> chain.substringAfter(':').replaceFirstChar { it.uppercase() }
    }

    /** UTF-8 text if the payload is readable, else a size note (never show binary as text). */
    private fun ByteArray.readableText(): String {
        val text = runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(this)).toString() }.getOrNull()
        return if (text != null && text.all { !it.isISOControl() || it == '\n' || it == '\t' }) text else "Binary data, $size bytes"
    }

    /** Applies the policy, or shows the approval sheet. */
    private fun decide(p: Prompt) {
        when (Policy.get(this)) {
            Policy.APPROVE -> p.onApprove()
            Policy.REJECT -> p.onDecline()
            Policy.ASK -> prompt = p
        }
    }

    private inner class Callbacks : LocalScenario.Callbacks {
        override fun onScenarioReady() = Unit
        override fun onScenarioServingClients() = Unit
        override fun onScenarioServingComplete() {
            runOnUiThread { scenario?.close() }
        }
        override fun onScenarioComplete() = Unit
        override fun onScenarioError() = Unit
        override fun onScenarioTeardownComplete() {
            Log.i(TAG, "MWA session ended")
            runOnUiThread { finish() }
        }

        override fun onAuthorizeRequest(request: AuthorizeRequest) = runOnUiThread { onAuthorize(request) }
        override fun onReauthorizeRequest(request: ReauthorizeRequest) {
            if (FaultMode.get(this@MwaActivity) == FaultMode.EXPIRED_AUTH) {
                Log.w(TAG, "Fault injection: rejecting reauthorize (expired auth)")
                request.completeWithDecline()
            } else {
                request.completeWithReauthorize()
            }
        }
        override fun onSignTransactionsRequest(request: SignTransactionsRequest) = runOnUiThread { onSignTransactions(request) }
        override fun onSignMessagesRequest(request: SignMessagesRequest) = runOnUiThread { onSignMessages(request) }
        override fun onSignAndSendTransactionsRequest(request: SignAndSendTransactionsRequest) = runOnUiThread { onSignAndSend(request) }
        override fun onDeauthorizedEvent(event: DeauthorizedEvent) = event.complete()
        override fun onLowPowerAndNoConnection() {
            Log.w(TAG, "Low power mode and no connection; the dapp's connection may have been blocked")
        }
    }

    companion object {
        private const val TAG = "SmsWallet"
        private const val REQ_AUTHORIZE_SEED = 10
        private const val REQ_SIGN_TRANSACTIONS = 11
        private const val REQ_SIGN_MESSAGES = 12
        private const val REQ_SIGN_IN = 13
    }
}
