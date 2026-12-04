package dev.sms.playground

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowOutward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.solana.mobilewalletadapter.common.signin.SignInWithSolana
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Seeker Playground: a test checklist for Mobile Wallet Adapter on the virtual Seeker. Each wallet flow is
 * a row you tap to run; its proof (verification, signature) lands inline under it.
 */
class PlaygroundActivity : ComponentActivity() {
    private val mwa by lazy { Mwa(this) }
    private val state by lazy { PlaygroundState(getSharedPreferences("playground", MODE_PRIVATE)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent { SeekerTheme { PlaygroundScreen(state, mwa, ::copy) } }
    }

    private fun copy(label: String, value: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, value))
    }
}

// ---- state ----------------------------------------------------------------------------------------

enum class Flow(val title: String, val description: String, val icon: ImageVector, val needsConnection: Boolean) {
    SIGN_IN("Sign in with Solana", "Connect and sign the sign-in message in one step", Icons.Outlined.Login, false),
    SIGN_MESSAGE("Sign message", "Seed Vault signs a text message", Icons.Outlined.Draw, true),
    SEND("Send 0.001 SOL", "Sign and send a transfer, then wait for confirmation", Icons.Outlined.ArrowOutward, true),
    AIRDROP("Airdrop 1 SOL", "Free test SOL from the network", Icons.Outlined.WaterDrop, true),
}

/** Devnet's RPC faucet refuses apps ("faucet is closed"); its web faucet works. */
const val FAUCET_URL = "https://faucet.solana.com"

fun Flow.usesFaucetSite(network: Network) = this == Flow.AIRDROP && network == Network.DEVNET

data class Proof(val label: String, val value: String, val data: Boolean = true)
data class Result(val ok: Boolean, val headline: String, val proofs: List<Proof>, val time: String)
data class HistoryEntry(val ok: Boolean, val title: String, val detail: String, val time: String)

class PlaygroundState(private val prefs: android.content.SharedPreferences) {
    var network by mutableStateOf(
        prefs.getString("network", null)?.let { runCatching { Network.valueOf(it) }.getOrNull() } ?: Network.LOCALNET
    )
    var publicKey by mutableStateOf<ByteArray?>(null)
    var balance by mutableStateOf<Long?>(null)
    var hasGenesisToken by mutableStateOf<Boolean?>(null)
    var running by mutableStateOf<Flow?>(null)
    var connecting by mutableStateOf(false)
    var runningAll by mutableStateOf(false)
    val results = mutableStateMapOf<Flow, Result>()
    val history = mutableStateListOf<HistoryEntry>()

    val busy get() = running != null || connecting

    fun selectNetwork(n: Network) {
        network = n
        prefs.edit().putString("network", n.name).apply()
        publicKey = null; balance = null; hasGenesisToken = null
        results.clear()
    }

    fun record(flow: String, result: Result) {
        history.add(0, HistoryEntry(result.ok, "$flow · ${result.headline}", result.proofs.firstOrNull()?.value.orEmpty(), result.time))
        if (history.size > 40) history.removeAt(history.lastIndex)
    }
}

private fun now(): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

// ---- actions --------------------------------------------------------------------------------------

private class Actions(private val s: PlaygroundState, private val mwa: Mwa, private val scope: CoroutineScope) {

    fun connect(onDone: (String?) -> Unit = {}) {
        if (s.busy) return
        s.connecting = true
        scope.launch {
            val error = runCatching {
                mwa.session(s.network) { _, _ -> }
                s.publicKey = mwa.publicKey
                refreshBalance()
                s.record("Connect", Result(true, "connected", listOf(Proof("Account", Base58.encode(s.publicKey!!))), now()))
            }.exceptionOrNull()?.message
            if (error != null) s.record("Connect", Result(false, error, emptyList(), now()))
            s.connecting = false
            onDone(error)
        }
    }

    fun disconnect() {
        if (s.busy) return
        s.connecting = true
        scope.launch {
            mwa.disconnect(s.network)
            s.publicKey = null; s.balance = null; s.hasGenesisToken = null
            s.results.clear()
            s.connecting = false
        }
    }

    suspend fun refreshBalance() {
        val pk = s.publicKey ?: return
        val network = s.network
        val addr = Base58.encode(pk)
        val (fresh, sgt) = withContext(Dispatchers.IO) {
            val rpc = Rpc(network.rpcUrl)
            val bal = runCatching { rpc.balanceLamports(addr) }.getOrNull()
            val hasSgt = if (network == Network.LOCALNET) runCatching { rpc.hasGenesisToken(addr) }.getOrNull() else null
            bal to hasSgt
        }
        // Keep the last known balance through a failed request; drop it if the account or network changed meanwhile.
        if (s.publicKey.contentEquals(pk) && s.network == network) {
            if (fresh != null) s.balance = fresh
            if (sgt != null) s.hasGenesisToken = sgt
        }
    }

    /** Runs one flow; returns whether it succeeded. */
    suspend fun run(flow: Flow): Boolean {
        s.running = flow
        val result = try {
            when (flow) {
                Flow.SIGN_IN -> signIn()
                Flow.SIGN_MESSAGE -> signMessage()
                Flow.SEND -> send()
                Flow.AIRDROP -> airdrop()
            }
        } catch (e: Exception) {
            Result(false, e.message ?: "Something went wrong", emptyList(), now())
        }
        s.results[flow] = result
        s.record(flow.title, result)
        refreshBalance()
        s.running = null
        return result.ok
    }

    fun runOne(flow: Flow) {
        if (s.busy) return
        scope.launch { run(flow) }
    }

    /** Every flow in order. Airdrop first on Localnet so the send has funds; Devnet's faucet refuses apps. */
    fun runAll() {
        if (s.busy) return
        s.runningAll = true
        scope.launch {
            // Sign-in goes first: it also connects, so the rest have an account to use.
            val order = buildList {
                add(Flow.SIGN_IN)
                if (s.network == Network.LOCALNET) add(Flow.AIRDROP)
                addAll(listOf(Flow.SIGN_MESSAGE, Flow.SEND))
            }
            for (flow in order) if (!run(flow)) break
            s.runningAll = false
        }
    }

    private suspend fun signIn(): Result {
        val payload = SignInWithSolana.Payload(mwa.identityUri.host, "Sign in to Seeker Playground")
        val signIn = mwa.session(s.network, signIn = payload) { _, auth -> auth.signInResult }
        s.publicKey = mwa.publicKey
        signIn ?: return Result(false, "Wallet connected but returned no sign-in", emptyList(), now())
        val ok = Solana.verify(signIn.publicKey, signIn.signedMessage, signIn.signature)
        return Result(ok, if (ok) "Signature verified" else "Signature invalid", listOf(
            Proof("Account", Base58.encode(signIn.publicKey)),
            Proof("Signed message", String(signIn.signedMessage), data = false),
            Proof("Signature", Base58.encode(signIn.signature)),
        ), now())
    }

    private suspend fun signMessage(): Result {
        val pk = s.publicKey ?: error("Connect your wallet first")
        val text = "Hello from Seeker Playground · ${now()}"
        val signed = mwa.session(s.network) { client, _ ->
            client.signMessagesDetached(arrayOf(text.toByteArray()), arrayOf(pk)).get().messages.first()
        }
        val ok = Solana.verify(pk, signed.message, signed.signatures.first())
        return Result(ok, if (ok) "Signature verified" else "Signature invalid", listOf(
            Proof("Message", text, data = false),
            Proof("Signature", Base58.encode(signed.signatures.first())),
        ), now())
    }

    private suspend fun send(): Result {
        val pk = s.publicKey ?: error("Connect your wallet first")
        val rpc = Rpc(s.network.rpcUrl)
        val recipient = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val tx = withContext(Dispatchers.IO) { Solana.transferTx(pk, recipient, Solana.LAMPORTS_PER_SOL / 1000, rpc.latestBlockhash()) }
        val signature = Base58.encode(mwa.session(s.network) { client, _ ->
            client.signAndSendTransactions(arrayOf(tx), null).get().signatures.first()
        })
        val status = withContext(Dispatchers.IO) { rpc.awaitConfirmation(signature) }
        val ok = status == "confirmed" || status == "finalized"
        return Result(ok, if (ok) "Transaction $status" else "Transaction $status", listOf(
            Proof("Signature", signature),
            Proof("Recipient", Base58.encode(recipient)),
        ), now())
    }

    private suspend fun airdrop(): Result {
        val address = Base58.encode(s.publicKey ?: error("Connect your wallet first"))
        val rpc = Rpc(s.network.rpcUrl)
        val (signature, status) = withContext(Dispatchers.IO) {
            val sig = rpc.requestAirdrop(address, Solana.LAMPORTS_PER_SOL)
            sig to rpc.awaitConfirmation(sig)
        }
        val ok = status == "confirmed" || status == "finalized"
        return Result(ok, if (ok) "1 SOL received" else "Airdrop $status", listOf(Proof("Signature", signature)), now())
    }
}

// ---- UI -------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaygroundScreen(s: PlaygroundState, mwa: Mwa, copy: (String, String) -> Unit) {
    val scope = rememberCoroutineScope()
    val actions = remember { Actions(s, mwa, scope) }
    val snackbar = remember { SnackbarHostState() }
    val uriHandler = LocalUriHandler.current
    // Live balance: re-read it every few seconds while the screen is on and connected, so funds sent from
    // outside (a faucet, another wallet) show up on their own. Stops when the app goes to the background.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(s.publicKey, s.network) {
        if (s.publicKey == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                if (!s.busy) actions.refreshBalance()
                delay(if (s.network == Network.LOCALNET) 3_000 else 6_000)
            }
        }
    }
    val onCopy: (Proof) -> Unit = { proof ->
        copy(proof.label, proof.value)
        scope.launch { snackbar.showSnackbar("${proof.label} copied") }
    }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = { StatusBarScrim() },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SeekerHeader("Playground", "Test dApp for Mobile Wallet Adapter") }
            item { AccountPanel(s, actions, onCopy) }
            item {
                val scheme = MaterialTheme.colorScheme
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Tests", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    OutlinedButton(
                        onClick = actions::runAll, enabled = !s.busy,
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (s.busy) scheme.outlineVariant else scheme.primary),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.primary),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        if (s.runningAll) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("Run all")
                    }
                }
            }
            item {
                Column(Modifier.seekerCard()) {
                    run {
                        Flow.entries.forEachIndexed { i, flow ->
                            if (i > 0) HorizontalDivider(Modifier.padding(start = 72.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            FlowRow(flow, s, onRun = {
                                if (flow.needsConnection && s.publicKey == null) {
                                    scope.launch { snackbar.showSnackbar("Connect your wallet first") }
                                } else if (flow.usesFaucetSite(s.network)) {
                                    // Devnet's RPC faucet is closed to apps: hand off to the web faucet with the address ready to paste.
                                    val address = Base58.encode(s.publicKey!!)
                                    copy("Address", address)
                                    uriHandler.openUri(FAUCET_URL)
                                    scope.launch { snackbar.showSnackbar("Address copied. Paste it on the faucet; the balance updates by itself.") }
                                } else {
                                    actions.runOne(flow)
                                }
                            }, onCopy = onCopy)
                        }
                    }
                }
            }
            item {
                Row(Modifier.padding(top = 12.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("History", style = MaterialTheme.typography.titleLarge)
                }
            }
            if (s.history.isEmpty()) {
                item {
                    Text(
                        "Nothing yet. Connect your wallet, then tap a test.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
            items(s.history) { entry -> HistoryRow(entry) }
        }
    }
}

@Composable
private fun AccountPanel(s: PlaygroundState, actions: Actions, onCopy: (Proof) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val connected = s.publicKey != null
    Column(Modifier.fillMaxWidth().seekerCard(28.dp).padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            PillToggle(
                options = Network.entries.map { it.label },
                selected = s.network.ordinal,
                onSelect = { if (!s.busy) s.selectNetwork(Network.entries[it]) },
                enabled = !s.busy,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(if (connected) scheme.primary else scheme.outline, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    val perks = if (s.network == Network.LOCALNET && s.hasGenesisToken == true) " · Genesis Token" else ""
                    Text(if (connected) "Connected · ${s.network.label}$perks" else "Not connected", style = MaterialTheme.typography.labelLarge,
                        color = if (connected) scheme.primary else scheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        s.balance?.let { String.format(Locale.US, "%.4f", it.toDouble() / Solana.LAMPORTS_PER_SOL) } ?: "—",
                        style = MaterialTheme.typography.displaySmall,
                    )
                    Text(" SOL", style = MaterialTheme.typography.titleLarge, color = scheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                }
                val address = s.publicKey?.let { Base58.encode(it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        address ?: "Connect to see your Seed Vault account",
                        style = if (address != null) DataStyle else MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (address != null) {
                        IconButton(onClick = { onCopy(Proof("Address", address)) }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy address")
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (connected) {
                    FilledTonalButton(onClick = actions::disconnect, enabled = !s.busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text("Disconnect")
                    }
                    val scope = rememberCoroutineScope()
                    IconButton(onClick = { scope.launch { actions.refreshBalance() } }, enabled = !s.busy) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh balance")
                    }
                } else {
                    Button(onClick = { actions.connect() }, enabled = !s.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        if (s.connecting) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = scheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Connect wallet")
                    }
                }
            }
    }
}

@Composable
private fun FlowRow(flow: Flow, s: PlaygroundState, onRun: () -> Unit, onCopy: (Proof) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val result = s.results[flow]
    val running = s.running == flow
    val enabled = !s.busy
    Column(Modifier.animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp)
                .clickable(enabled = enabled, onClick = onRun)
                .semantics { contentDescription = flow.title }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).background(scheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(flow.icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(flow.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        running -> "Waiting for the wallet…"
                        result != null -> "${result.headline} · ${result.time}"
                        flow.needsConnection && s.publicKey == null -> "Connect your wallet first"
                        flow.usesFaucetSite(s.network) -> "Opens faucet.solana.com with your address copied"
                        else -> flow.description
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (result?.ok == false && !running) scheme.error else scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                when {
                    running -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    result?.ok == true -> Icon(Icons.Outlined.CheckCircle, contentDescription = "Passed", tint = scheme.primary)
                    result?.ok == false -> Icon(Icons.Outlined.ErrorOutline, contentDescription = "Failed", tint = scheme.error)
                    flow.usesFaucetSite(s.network) -> Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open faucet", tint = scheme.onSurfaceVariant)
                    else -> Icon(Icons.Outlined.PlayArrow, contentDescription = "Run", tint = scheme.onSurfaceVariant)
                }
            }
        }
        AnimatedVisibility(visible = result != null && result.proofs.isNotEmpty() && !running) {
            Column(Modifier.padding(start = 72.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                result?.proofs?.forEach { proof -> ProofRow(proof, onCopy) }
            }
        }
    }
}

@Composable
private fun ProofRow(proof: Proof, onCopy: (Proof) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(12.dp), color = scheme.surfaceContainerHighest) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(proof.label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                Text(
                    proof.value,
                    style = if (proof.data) DataStyle else MaterialTheme.typography.bodyMedium,
                    maxLines = if (proof.data) 1 else 3,
                    overflow = if (proof.data) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { onCopy(proof) }) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy ${proof.label.lowercase()}", modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Icon(
            if (entry.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
            contentDescription = if (entry.ok) "Passed" else "Failed",
            tint = if (entry.ok) scheme.tertiary else scheme.error,
            modifier = Modifier.size(20.dp).padding(top = 2.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.title, style = MaterialTheme.typography.bodyMedium)
            if (entry.detail.isNotEmpty()) {
                Text(entry.detail, style = DataStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                    color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(entry.time, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = scheme.onSurfaceVariant)
    }
}

