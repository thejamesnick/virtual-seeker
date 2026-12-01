package dev.sms.wallet

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap

/**
 * Sits where the Solana dApp Store is on a real Seeker's home screen. The real store only runs on Solana
 * Mobile devices, so this lists the apps you installed (e.g. `sms install app.apk`) and opens them.
 */
class DappsActivity : ComponentActivity() {
    private data class App(val name: String, val packageName: String, val activity: String, val icon: ImageBitmap)

    private var apps by mutableStateOf<List<App>>(emptyList())

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent {
            SeekerTheme {
                val scheme = MaterialTheme.colorScheme
                val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
                Scaffold(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
                    topBar = { StatusBarScrim() },
                ) { padding ->
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item { SeekerHeader("dApps", "Apps on this Seeker") }
                        item {
                            run {
                                Column(Modifier.fillMaxWidth().seekerCard().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Install your app", style = MaterialTheme.typography.titleMedium)
                                    Text("On a real Seeker this is where the Solana dApp Store lives. Here, install your build from your computer:",
                                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                                    Surface(shape = RoundedCornerShape(12.dp), color = scheme.surfaceContainerHighest, contentColor = scheme.primary) {
                                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Outlined.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("sms install your-app.apk", style = DataStyle)
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Text("Installed", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, start = 4.dp))
                        }
                        if (apps.isEmpty()) {
                            item {
                                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Apps, contentDescription = null, tint = scheme.onSurfaceVariant)
                                    Spacer(Modifier.width(12.dp))
                                    Text("No apps installed yet.", color = scheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            item {
                                run {
                                    Column(Modifier.seekerCard()) {
                                        apps.forEachIndexed { i, app ->
                                            if (i > 0) HorizontalDivider(Modifier.padding(start = 72.dp), color = scheme.outlineVariant)
                                            ListItem(
                                                modifier = Modifier.clickable { open(app) },
                                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                                leadingContent = { Image(app.icon, contentDescription = null, modifier = Modifier.size(40.dp)) },
                                                headlineContent = { Text(app.name) },
                                                supportingContent = { Text(app.packageName, style = DataStyle, color = scheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val pm = packageManager
        val iconPx = (40 * resources.displayMetrics.density).toInt()
        apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
            .filter { it.activityInfo.packageName != packageName }
            .map { App(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name,
                it.loadIcon(pm).toBitmap(iconPx, iconPx).asImageBitmap()) }
            .sortedBy { it.name.lowercase() }
    }

    private fun open(app: App) {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClassName(app.packageName, app.activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

