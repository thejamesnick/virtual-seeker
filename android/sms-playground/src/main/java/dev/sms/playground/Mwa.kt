package dev.sms.playground

import android.app.Activity
import android.content.ActivityNotFoundException
import android.net.Uri
import com.solana.mobilewalletadapter.clientlib.protocol.JsonRpc20Client
import com.solana.mobilewalletadapter.clientlib.protocol.MobileWalletAdapterClient
import com.solana.mobilewalletadapter.clientlib.scenario.LocalAssociationIntentCreator
import com.solana.mobilewalletadapter.clientlib.scenario.LocalAssociationScenario
import com.solana.mobilewalletadapter.clientlib.scenario.Scenario
import com.solana.mobilewalletadapter.common.ProtocolContract
import com.solana.mobilewalletadapter.common.signin.SignInWithSolana
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/**
 * Mobile Wallet Adapter, dApp side: opens a session with the installed wallet (on a Seeker, the
 * built-in wallet backed by Seed Vault), authorizes, then runs one operation.
 */
class Mwa(private val activity: Activity) {
    val identityUri: Uri = Uri.parse("https://github.com/thejamesnick/virtual-seeker")
    private val identityName = "Seeker Playground"

    var authToken: String? = null
    var publicKey: ByteArray? = null

    class WalletException(message: String) : Exception(message)

    /** Opens a session, authorizes (reusing the auth token), and runs [block] with the client. */
    suspend fun <T> session(
        network: Network,
        signIn: SignInWithSolana.Payload? = null,
        block: (MobileWalletAdapterClient, MobileWalletAdapterClient.AuthorizationResult) -> T,
    ): T = withContext(Dispatchers.IO) {
        val scenario = LocalAssociationScenario(Scenario.DEFAULT_CLIENT_TIMEOUT_MS)
        val intent = LocalAssociationIntentCreator.createAssociationIntent(null, scenario.port, scenario.session)
        withContext(Dispatchers.Main) {
            try {
                activity.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                scenario.close()
                throw WalletException("No Mobile Wallet Adapter wallet installed")
            }
        }
        try {
            val client = scenario.start().get(30, TimeUnit.SECONDS)
            val auth = unwrap {
                client.authorize(identityUri, Uri.parse("favicon.ico"), identityName, network.chain,
                    if (signIn == null) authToken else null, null, null, signIn).get()
            }
            authToken = auth.authToken
            publicKey = auth.accounts.firstOrNull()?.publicKey ?: auth.publicKey
            unwrap { block(client, auth) }
        } finally {
            runCatching { scenario.close().get(3, TimeUnit.SECONDS) }
        }
    }

    suspend fun disconnect(network: Network) {
        val token = authToken ?: return
        runCatching { session(network) { client, _ -> client.deauthorize(token).get() } }
        authToken = null
        publicKey = null
    }

    /** Turns MWA's wrapped errors into a readable message. */
    private fun <T> unwrap(op: () -> T): T = try {
        op()
    } catch (e: ExecutionException) {
        val cause = e.cause
        throw WalletException(
            when {
                cause is JsonRpc20Client.JsonRpc20RemoteException -> when (cause.code) {
                    ProtocolContract.ERROR_AUTHORIZATION_FAILED -> "Wallet declined to connect"
                    ProtocolContract.ERROR_NOT_SIGNED -> "Declined in the wallet"
                    ProtocolContract.ERROR_NOT_SUBMITTED -> "Signed, but the wallet couldn't send it"
                    ProtocolContract.ERROR_CLUSTER_NOT_SUPPORTED -> "Wallet doesn't support this network"
                    else -> "Wallet error ${cause.code}: ${cause.message}"
                }
                else -> cause?.message ?: e.message ?: "Wallet error"
            }
        )
    }
}
