package dev.sms.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowOutward
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** What a dApp is asking for, shown in the approval sheet. */
data class Prompt(
    val kind: Kind,
    val appName: String,
    val appUri: String?,
    val account: String,
    val network: String,
    val details: List<Pair<String, String>> = emptyList(),
    /** Text the user is about to sign (sign-in message or a readable message), shown in full. */
    val message: String? = null,
    val onApprove: () -> Unit,
    val onDecline: () -> Unit,
) {
    enum class Kind(val verb: String, val icon: ImageVector) {
        CONNECT("Connect", Icons.Outlined.Link),
        SIGN_IN("Sign in", Icons.Outlined.Login),
        SIGN_TRANSACTION("Sign transaction", Icons.Outlined.ReceiptLong),
        SIGN_AND_SEND("Sign and send", Icons.Outlined.ArrowOutward),
        SIGN_MESSAGE("Sign message", Icons.Outlined.Draw),
    }
}

/**
 * The wallet's answer to a dApp request, as a Material bottom sheet: who is asking, for what, with which
 * account and network. Swiping it away declines. Approving hands the signing to Seed Vault.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApprovalSheet(prompt: Prompt, onApprove: () -> Unit, onDecline: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDecline,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.padding(horizontal = 24.dp).navigationBarsPadding()) {
            // Requester
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).background(scheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                    Text(
                        prompt.appName.firstOrNull()?.uppercase() ?: "?",
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSecondaryContainer,
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(prompt.appName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    prompt.appUri?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Spacer(Modifier.height24())
            Row(verticalAlignment = Alignment.Top) {
                Icon(prompt.kind.icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    when (prompt.kind) {
                        Prompt.Kind.CONNECT -> "Connect to ${prompt.appName}?"
                        Prompt.Kind.SIGN_IN -> "Sign in to ${prompt.appName}?"
                        else -> "${prompt.kind.verb}?"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            Spacer(Modifier.padding(top = 8.dp))
            AssistChip(
                onClick = {},
                label = { Text(prompt.network) },
                colors = AssistChipDefaults.assistChipColors(labelColor = scheme.onSurfaceVariant),
            )

            // Details
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    DetailRow("Account", prompt.account, data = true)
                    prompt.details.forEach { (label, value) ->
                        HorizontalDivider(color = scheme.outlineVariant, modifier = Modifier.padding(horizontal = 16.dp))
                        DetailRow(label, value, data = false)
                    }
                }
            }
            prompt.message?.let { message ->
                Text("Message", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                Surface(shape = RoundedCornerShape(16.dp), color = scheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(16.dp),
                    )
                }
            }

            // Seed Vault note
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (prompt.kind == Prompt.Kind.CONNECT) "Your account comes from Seed Vault. Keys stay there."
                    else "Seed Vault will ask for your PIN to sign.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            // Actions (labels are stable for automation: "Decline" / "Approve")
            Row(
                Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(onClick = onDecline, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Decline") }
                Button(onClick = onApprove, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Approve") }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, data: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp))
        Text(
            value,
            style = if (data) DataStyle else MaterialTheme.typography.bodyMedium,
            maxLines = if (data) 1 else 2,
            overflow = if (data) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun Modifier.height24() = this.padding(top = 24.dp)
