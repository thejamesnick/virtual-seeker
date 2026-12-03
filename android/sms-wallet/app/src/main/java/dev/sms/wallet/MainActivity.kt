package dev.sms.wallet

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.solanamobile.seedvault.SeedVault
import com.solanamobile.seedvault.Wallet
import com.solanamobile.seedvault.WalletContractV1
import kotlinx.coroutines.launch

/** "Wallet" on the home screen: Seed Vault connection, account, and how app requests are answered. */
class MainActivity : ComponentActivity() {
    private data class Status(
        val vault: Boolean,
        val permitted: Boolean,
        val account: SeedVaultAccount?,
        val policy: Policy,
        val fault: FaultMode,
        val slot: Int,
    )

    private var status by mutableStateOf(Status(false, false, null, Policy.ASK, FaultMode.NORMAL, 0))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        applyDevExtras(intent)
        setContent {
            SeekerTheme {
                WalletScreen(
                    status = status,
                    onConnect = ::connectSeedVault,
                    onPolicy = { Policy.set(this, it); refresh() },
                    onFault = { FaultMode.set(this, it); refresh() },
                    onSlot = { AccountSlot.set(this, it); refresh() },
                    onCopy = { value -> getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Address", value)) },
                )
            }
        }
        if (checkSelfPermission(WalletContractV1.PERMISSION_ACCESS_SEED_VAULT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(WalletContractV1.PERMISSION_ACCESS_SEED_VAULT), REQUEST_PERMISSION)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyDevExtras(intent)
        refresh()
    }

    /** `adb shell am start -n dev.sms.wallet/.MainActivity --es policy approve --es fault normal --ei account 0` */
    private fun applyDevExtras(intent: Intent?) {
        Policy.parse(intent?.getStringExtra("policy"))?.let {
            Policy.set(this, it)
            Log.i(TAG, "Policy set to $it")
        }
        FaultMode.parse(intent?.getStringExtra("fault"))?.let {
            FaultMode.set(this, it)
            Log.i(TAG, "Fault mode set to $it")
        }
        if (intent?.hasExtra("account") == true) {
            val slot = intent.getIntExtra("account", 0).coerceIn(0, 1)
            AccountSlot.set(this, slot)
            Log.i(TAG, "Account slot set to $slot")
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    @Deprecated("Activity result API")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    private fun refresh() {
        val vault = SeedVault.isAvailable(this, true)
        val permitted = checkSelfPermission(WalletContractV1.PERMISSION_ACCESS_SEED_VAULT) == PackageManager.PERMISSION_GRANTED
        val slot = AccountSlot.get(this)
        status = Status(vault, permitted, if (vault && permitted) SeedVaultAccount.load(this, slot) else null, Policy.get(this), FaultMode.get(this), slot)
    }

    private fun connectSeedVault() {
        startActivityForResult(Wallet.authorizeSeed(this, WalletContractV1.PURPOSE_SIGN_SOLANA_TRANSACTION), REQUEST_AUTHORIZE)
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_AUTHORIZE) {
            runCatching { Wallet.onAuthorizeSeedResult(resultCode, data) }
                .onSuccess { SeedVaultAccount.saveAuthToken(this, it) }
                .onFailure { Log.w(TAG, "Seed authorization not granted", it) }
            refresh()
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun WalletScreen(
        status: Status,
        onConnect: () -> Unit,
        onPolicy: (Policy) -> Unit,
        onFault: (FaultMode) -> Unit,
        onSlot: (Int) -> Unit,
        onCopy: (String) -> Unit,
    ) {
        val scheme = MaterialTheme.colorScheme
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = { StatusBarScrim() },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { SeekerHeader("Wallet", "SMS Test Wallet · Seed Vault") }
                // Account
                item {
                    run {
                        Column(Modifier.fillMaxWidth().seekerCard(28.dp).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("SMS Test Wallet", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                            val account = status.account
                            if (account != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(account.address, style = DataStyle.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize), maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { onCopy(account.address); scope.launch { snackbar.showSnackbar("Address copied") } }) {
                                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy address")
                                    }
                                }
                                Text("Seed Vault · ${account.derivationPath}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                            } else {
                                Text("Not connected to Seed Vault", style = MaterialTheme.typography.titleMedium)
                                Text("Connect once; apps then get this account and Seed Vault signs for it.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                                Button(onClick = onConnect, enabled = status.vault && status.permitted,
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp)) {
                                    Text("Connect Seed Vault")
                                }
                            }
                        }
                    }
                }
                // Checks
                item {
                    run {
                        Column(Modifier.seekerCard()) {
                            CheckRow(Icons.Outlined.Shield, "Seed Vault", if (status.vault) "Installed as a system app" else "Not found. Run `sms setup`", status.vault)
                            HorizontalDivider(Modifier.padding(start = 56.dp), color = scheme.outlineVariant)
                            CheckRow(Icons.Outlined.Key, "Seed Vault access", if (status.permitted) "Granted" else "Not granted yet", status.permitted)
                        }
                    }
                }
                // Policy
                item {
                    Text("When an app asks", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, start = 4.dp))
                }
                item {
                    val options = listOf(Policy.ASK to "Ask", Policy.APPROVE to "Approve", Policy.REJECT to "Reject")
                    PillToggle(
                        options = options.map { it.second },
                        selected = options.indexOfFirst { it.first == status.policy },
                        onSelect = { onPolicy(options[it].first) },
                    )
                }
                item {
                    Text(
                        when (status.policy) {
                            Policy.ASK -> "You approve each request. Seed Vault still asks for its PIN to sign."
                            Policy.APPROVE -> "Requests are approved without asking, for scripts and CI. Seed Vault still asks for its PIN."
                            Policy.REJECT -> "Every request is declined, to test how apps handle a refusal."
                        },
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                // Account slot
                item {
                    Text("Account slot", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, start = 4.dp))
                }
                item {
                    PillToggle(
                        options = listOf("Account 0 (0')", "Account 1 (1')"),
                        selected = status.slot,
                        onSelect = onSlot,
                    )
                }
                // Fault simulation
                item {
                    Text("Fault simulation", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, start = 4.dp))
                }
                item {
                    val modes = FaultMode.entries
                    PillToggle(
                        options = modes.map { it.label },
                        selected = modes.indexOf(status.fault),
                        onSelect = { onFault(modes[it]) },
                    )
                }
                // Test funds warning
                item {
                    Surface(shape = RoundedCornerShape(16.dp), color = scheme.surfaceContainerHigh, contentColor = scheme.onSurface, modifier = Modifier.padding(top = 12.dp)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = scheme.onSurfaceVariant)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "Test funds only. This wallet uses a public test seed in a simulated Seed Vault. Never send real funds to it.",
                                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun CheckRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, ok: Boolean) {
        val scheme = MaterialTheme.colorScheme
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Icon(icon, contentDescription = null, tint = scheme.onSurfaceVariant) },
            headlineContent = { Text(title) },
            supportingContent = { Text(detail) },
            trailingContent = {
                Icon(if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                    contentDescription = if (ok) "OK" else "Problem", tint = if (ok) scheme.tertiary else scheme.error,
                    modifier = Modifier.size(24.dp))
            },
        )
    }

    companion object {
        const val TAG = "SmsWallet"
        private const val REQUEST_PERMISSION = 1
        private const val REQUEST_AUTHORIZE = 2
    }
}
