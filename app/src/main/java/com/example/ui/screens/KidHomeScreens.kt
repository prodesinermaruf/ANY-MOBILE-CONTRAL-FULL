package com.example.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shop
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.DeviceCommand
import com.example.data.model.DevicePolicy
import com.example.data.model.LiveSession
import com.example.data.model.ManagedDevice
import com.example.system.DeviceTelemetrySnapshot
import com.example.system.InstalledLauncherApp
import com.example.system.UsageReport
import com.example.system.WebRtcAutoSessionEngine
import com.example.system.WebRtcLinkState
import com.example.ui.components.InstalledAppIconBox
import com.example.ui.components.NeonActionTile
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonPillButton
import com.example.ui.components.StatusPill
import com.example.ui.components.formatMinutesCompact
import com.example.ui.components.isPolicyBlockedNow
import com.example.ui.components.policyBlockReason
import com.example.ui.theme.MonospaceNumberStyle
import com.example.ui.theme.NeonBlueEnd
import com.example.ui.theme.NeonBlueStart
import com.example.ui.theme.NeonCrimsonEnd
import com.example.ui.theme.NeonCrimsonStart
import com.example.ui.theme.NeonCyanGlow
import com.example.ui.theme.NeonEmeraldEnd
import com.example.ui.theme.NeonEmeraldStart
import com.example.ui.theme.NeonOrangeEnd
import com.example.ui.theme.NeonOrangeStart
import com.example.ui.theme.NeonPurpleEnd
import com.example.ui.theme.NeonPurpleStart
import com.example.ui.theme.NeonTealEnd
import com.example.ui.theme.NeonTealStart
import com.example.ui.theme.ShieldEmeraldDark
import java.util.Locale

private val PRIORITY_APP_KEYWORDS = listOf(
    "youtube", "chrome", "browser", "whatsapp", "facebook",
    "play store", "vending", "game", "camera", "calculator", "classroom", "khan", "duo"
)

private val GAME_APP_KEYWORDS = listOf(
    "game", "play", "minecraft", "roblox", "chess", "puzzle", "race", "craft",
    "clash", "candy", "subway", "free fire", "pubg", "ludo", "sudoku", "arcade", "sports"
)

@Composable
fun KidHomeDashboardScreen(
    displayName: String,
    localDevice: ManagedDevice?,
    telemetry: DeviceTelemetrySnapshot,
    usageReport: UsageReport,
    policies: List<DevicePolicy>,
    pendingSessions: List<LiveSession>,
    pendingCommands: List<DeviceCommand>,
    isScreenSharing: Boolean,
    onSyncNow: () -> Unit,
    onOpenAllApps: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenSessions: () -> Unit,
    onAskHelp: () -> Unit,
    onRequestSelfPause: (ManagedDevice) -> Unit,
    onRespondCommand: (DeviceCommand, Boolean) -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val webRtcTelemetry by WebRtcAutoSessionEngine.telemetry.collectAsStateWithLifecycle()

    var blockedAppNotice by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showFocusPauseDialog by remember { mutableStateOf(false) }

    // Daily screen time budget (2h default, or sum of policy limits if configured higher)
    val dailyBudgetMinutes = remember(policies) {
        val policySum = policies.filter { it.enabled && it.dailyLimitMinutes > 0 }.sumOf { it.dailyLimitMinutes }
        if (policySum >= 60) policySum.coerceAtMost(480) else 120
    }
    val usedMinutes = usageReport.dailyTotalMinutes.coerceAtLeast(0)
    val remainingMinutes = (dailyBudgetMinutes - usedMinutes).coerceAtLeast(0)
    val progressFraction = (usedMinutes.toFloat() / dailyBudgetMinutes.toFloat()).coerceIn(0f, 1f)

    val usageByPkg = remember(usageReport.dailyEntries) {
        usageReport.dailyEntries.associate { it.packageName to it.minutesUsed }
    }
    val policyByPkg = remember(policies) {
        policies.filter { it.enabled }.associateBy { it.packageName }
    }

    // Prioritize recognizable family/kid apps from real installed launcher apps (exclude FamilyGuard itself)
    val featuredApps = remember(usageReport.installedApps, context.packageName) {
        val ownPkg = context.packageName
        val candidates = usageReport.installedApps.filter { it.packageName != ownPkg }
        val ranked = candidates.sortedByDescending { app ->
            val lower = "${app.appName} ${app.packageName}".lowercase(Locale.ROOT)
            val kwIndex = PRIORITY_APP_KEYWORDS.indexOfFirst { it in lower }
            if (kwIndex >= 0) 100 - kwIndex else 0
        }
        ranked.take(7)
    }

    fun tryLaunchApp(app: InstalledLauncherApp) {
        val policy = policyByPkg[app.packageName]
        val used = usageByPkg[app.packageName] ?: 0
        if (policy != null && isPolicyBlockedNow(policy, used)) {
            blockedAppNotice = policyBlockReason(policy, app.appName, used)
            return
        }
        launchInstalledAndroidApp(context, app, onMessage)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 10.dp)
    ) {
        // 1. Compact Custom Mascot Hero Banner ("You're Safe!")
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(118.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .border(1.5.dp, ShieldEmeraldDark.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                    .testTag("kid_safe_hero_banner")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_kid_safe_mascot_1797266610746),
                    contentDescription = "You're Safe FamilyGuard mascot banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                // Readable dark emerald gradient scrim on the left side
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xE805192E),
                                    Color(0xB808233E),
                                    Color(0x2806142A)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    val liveStatusLabel = when {
                        telemetry.online -> "Protected • Online"
                        else -> "Offline • Auto-Reconnect"
                    }
                    val liveStatusColor = when {
                        telemetry.online -> ShieldEmeraldDark
                        else -> NeonCrimsonStart
                    }
                    StatusPill(
                        label = liveStatusLabel,
                        dotColor = liveStatusColor,
                        containerColor = Color(0xCC061326),
                        contentColor = Color.White
                    )

                    Column(modifier = Modifier.fillMaxWidth(0.72f)) {
                        Text(
                            text = "You're Safe!",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "Hi ${displayName.substringBefore(" ")}! Enjoy your time with approved apps only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFE2E8F0)
                        )
                    }
                }
            }
        }

        // Only show non-screen check-in requests if any (never show screen-share banners on child home)
        val nonScreenSessions = pendingSessions.filter { it.sessionType != "screen" }
        if (nonScreenSessions.isNotEmpty()) {
            item {
                val first = nonScreenSessions.first()
                NeonGlassCard(
                    borderColor = NeonOrangeStart.copy(alpha = 0.7f),
                    onClick = onOpenSessions
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Parent Check-in Request",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = NeonOrangeStart
                            )
                            Text(
                                text = "${first.requesterName} requested ${first.sessionType.replace("_", " ")} on this device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        NeonPillButton(
                            label = "Review",
                            startColor = NeonOrangeStart,
                            endColor = NeonCrimsonStart,
                            onClick = onOpenSessions
                        )
                    }
                }
            }
        }

        if (pendingCommands.isNotEmpty()) {
            items(pendingCommands.take(2), key = { it.id }) { cmd ->
                NeonGlassCard(borderColor = NeonBlueStart.copy(alpha = 0.6f)) {
                    Text(
                        text = "Message from ${cmd.issuedByName}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = cmd.payload.ifBlank { cmd.commandType.replace("_", " ") },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onRespondCommand(cmd, true) },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonEmeraldStart),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) { Text("Accept") }
                        OutlinedButton(
                            onClick = { onRespondCommand(cmd, false) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) { Text("Dismiss") }
                    }
                }
            }
        }

        // 2. Today's Screen Time Glass Card
        item {
            NeonGlassCard(
                borderColor = NeonBlueStart.copy(alpha = 0.5f),
                onClick = onOpenUsage,
                modifier = Modifier.testTag("kid_screen_time_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(NeonBlueStart, NeonEmeraldStart))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = "Screen Time",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "Today's Screen Time",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Surface(
                        color = ShieldEmeraldDark.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(999.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, ShieldEmeraldDark.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = "Time Left: ${formatMinutesCompact(remainingMinutes)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = ShieldEmeraldDark,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                // Glowing Screen Time Progress Bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFraction.coerceAtLeast(0.06f))
                            .height(12.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                Brush.horizontalGradient(
                                    if (progressFraction > 0.85f) listOf(NeonOrangeStart, NeonCrimsonStart)
                                    else listOf(NeonBlueStart, ShieldEmeraldDark)
                                )
                            )
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${formatMinutesCompact(usedMinutes)} / ${formatMinutesCompact(dailyBudgetMinutes)}",
                        style = MonospaceNumberStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (usageReport.permissionGranted) "Tap for details →" else "Grant Usage Access →",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // 3. Your Allowed Apps (Vibrant 4x2 Launcher Grid)
        item {
            NeonGlassCard(
                borderColor = NeonPurpleStart.copy(alpha = 0.45f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Your Allowed Apps",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = onOpenAllApps) {
                        Text("See All (${usageReport.installedApps.size})")
                    }
                }

                val gridSlots = buildList<InstalledLauncherApp?> {
                    addAll(featuredApps)
                    add(null) // Last tile = "More"
                }

                val rows = gridSlots.chunked(4)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { app ->
                                if (app != null) {
                                    val (gradStart, gradEnd, icon) = kidAppStyle(app.appName, app.packageName)
                                    val policy = policyByPkg[app.packageName]
                                    val used = usageByPkg[app.packageName] ?: 0
                                    val isLimitHit = isPolicyBlockedNow(policy, used)
                                    KidAppLauncherTile(
                                        packageName = app.packageName,
                                        name = app.appName,
                                        icon = icon,
                                        startColor = if (isLimitHit) Color(0xFF475569) else gradStart,
                                        endColor = if (isLimitHit) Color(0xFF1E293B) else gradEnd,
                                        limitReached = isLimitHit,
                                        onClick = { tryLaunchApp(app) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("kid_app_tile_${app.packageName}")
                                    )
                                } else {
                                    KidAppLauncherTile(
                                        packageName = null,
                                        name = "More",
                                        icon = Icons.Rounded.Apps,
                                        startColor = NeonPurpleStart,
                                        endColor = NeonBlueStart,
                                        limitReached = false,
                                        onClick = onOpenAllApps,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("kid_apps_more_tile")
                                    )
                                }
                            }
                            repeat(4 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // 4. Quick Options (4 Vibrant Tiles: App Manager, Screen Time, Lock Device, Ask Help)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Quick Options",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NeonActionTile(
                        title = "App Manager",
                        icon = Icons.Rounded.Apps,
                        startColor = NeonBlueStart,
                        endColor = NeonBlueEnd,
                        compact = true,
                        onClick = onOpenAllApps,
                        modifier = Modifier.weight(1f).testTag("kid_quick_app_manager")
                    )
                    NeonActionTile(
                        title = "Screen Time",
                        icon = Icons.Rounded.Timer,
                        startColor = NeonEmeraldStart,
                        endColor = NeonEmeraldEnd,
                        compact = true,
                        onClick = onOpenUsage,
                        modifier = Modifier.weight(1f).testTag("kid_quick_screen_time")
                    )
                    NeonActionTile(
                        title = "Focus Lock",
                        icon = Icons.Rounded.Lock,
                        startColor = NeonPurpleStart,
                        endColor = NeonPurpleEnd,
                        compact = true,
                        onClick = { showFocusPauseDialog = true },
                        modifier = Modifier.weight(1f).testTag("kid_quick_focus_lock")
                    )
                    NeonActionTile(
                        title = "Ask Help",
                        icon = Icons.Rounded.HelpOutline,
                        startColor = NeonOrangeStart,
                        endColor = NeonOrangeEnd,
                        compact = true,
                        onClick = onAskHelp,
                        modifier = Modifier.weight(1f).testTag("kid_quick_ask_help")
                    )
                }
            }
        }

        // 5. Compact "Be Good!" Footer Banner with Custom Rocket Shield Artwork
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, NeonBlueStart.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                    .clickable(onClick = onSyncNow)
                    .testTag("kid_be_good_banner")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_kid_rocket_shield_1797266610803),
                    contentDescription = "Be Good FamilyGuard encouragement banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0x55061028), Color(0xCC061028))
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Be Good!",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Text(
                        text = "Follow the rules and enjoy your apps safely! • Tap to Sync",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFE2E8F0),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        item { Spacer(Modifier.height(18.dp)) }
    }

    // Daily Limit / Block Reached Dialog
    val blocked = blockedAppNotice
    if (blocked != null) {
        AlertDialog(
            onDismissRequest = { blockedAppNotice = null },
            title = { Text(blocked.first) },
            text = { Text(blocked.second) },
            confirmButton = {
                Button(onClick = {
                    blockedAppNotice = null
                    onAskHelp()
                }) {
                    Text("Ask Admin")
                }
            },
            dismissButton = {
                TextButton(onClick = { blockedAppNotice = null }) {
                    Text("OK")
                }
            }
        )
    }

    // Voluntary Study / Focus Pause Confirmation
    if (showFocusPauseDialog) {
        AlertDialog(
            onDismissRequest = { showFocusPauseDialog = false },
            title = { Text("Start Study Focus Pause?") },
            text = {
                Text("This will pause your screen until your Parent/Admin resumes it or you unlock with the Parental PIN.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFocusPauseDialog = false
                        if (localDevice != null) {
                            onRequestSelfPause(localDevice)
                        } else {
                            onSyncNow()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonPurpleStart)
                ) {
                    Text("Pause Now")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFocusPauseDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun KidAppsAndGamesScreen(
    gamesOnly: Boolean,
    usageReport: UsageReport,
    policies: List<DevicePolicy>,
    onRefresh: () -> Unit,
    onAskHelp: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var showAllFallback by remember(gamesOnly) { mutableStateOf(false) }
    var blockedAppNotice by remember { mutableStateOf<Pair<String, String>?>(null) }

    val usageByPkg = remember(usageReport.dailyEntries) {
        usageReport.dailyEntries.associate { it.packageName to it.minutesUsed }
    }
    val policyByPkg = remember(policies) {
        policies.filter { it.enabled }.associateBy { it.packageName }
    }

    val allApps = remember(usageReport.installedApps, context.packageName) {
        usageReport.installedApps.filter { it.packageName != context.packageName }
    }
    val gameApps = remember(allApps) {
        allApps.filter { app ->
            val hay = "${app.appName} ${app.packageName}".lowercase(Locale.ROOT)
            GAME_APP_KEYWORDS.any { it in hay }
        }
    }

    val baseList = if (gamesOnly && !showAllFallback && gameApps.isNotEmpty()) gameApps else allApps
    val filteredApps = remember(baseList, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) baseList
        else baseList.filter { it.appName.lowercase(Locale.ROOT).contains(q) || it.packageName.lowercase(Locale.ROOT).contains(q) }
    }

    // PINNED TOP HEADER + SEARCH + SCROLLABLE LIST ONLY (Zero header scroll-away!)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        NeonGlassCard(
            borderColor = if (gamesOnly) NeonPurpleStart.copy(alpha = 0.6f) else NeonBlueStart.copy(alpha = 0.6f),
            contentPadding = PaddingValues(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    if (gamesOnly) listOf(NeonPurpleStart, NeonOrangeStart)
                                    else listOf(NeonBlueStart, NeonEmeraldStart)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (gamesOnly) Icons.Rounded.SportsEsports else Icons.Rounded.Apps,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = if (gamesOnly) "Kid Games Zone" else "Installed Allowed Apps",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${filteredApps.size} app(s) ready • Tap to launch",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                NeonPillButton(
                    label = "Sync",
                    icon = Icons.Rounded.Sync,
                    startColor = NeonBlueStart,
                    endColor = NeonPurpleStart,
                    onClick = onRefresh
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Search", modifier = Modifier.size(18.dp)) },
                placeholder = { Text(if (gamesOnly) "Search games…" else "Search installed apps…") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(if (gamesOnly) "kid_games_search" else "kid_apps_search")
            )

            if (gamesOnly && gameApps.isEmpty()) {
                Text(
                    text = "No dedicated game packages detected — showing all installed apps.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            } else if (gamesOnly) {
                TextButton(onClick = { showAllFallback = !showAllFallback }) {
                    Text(if (showAllFallback) "Show Games Only (${gameApps.size})" else "Show All Apps (${allApps.size})")
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            items(filteredApps, key = { it.packageName }) { app ->
            val (startColor, endColor, icon) = kidAppStyle(app.appName, app.packageName)
            val used = usageByPkg[app.packageName] ?: 0
            val policy = policyByPkg[app.packageName]
            val limitHit = isPolicyBlockedNow(policy, used)

            NeonGlassCard(
                borderColor = if (limitHit) NeonCrimsonStart.copy(alpha = 0.6f) else startColor.copy(alpha = 0.45f),
                onClick = {
                    if (limitHit && policy != null) {
                        blockedAppNotice = policyBlockReason(policy, app.appName, used)
                    } else {
                        launchInstalledAndroidApp(context, app, onMessage)
                    }
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    InstalledAppIconBox(
                        packageName = app.packageName,
                        appName = app.appName,
                        fallbackIcon = if (limitHit) Icons.Rounded.Lock else icon,
                        startColor = if (limitHit) Color(0xFF475569) else startColor,
                        endColor = if (limitHit) Color(0xFF1E293B) else endColor,
                        boxSize = 46.dp,
                        cornerRadius = 14.dp,
                        iconSize = 24.dp,
                        forceLockedOverlay = limitHit
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = app.appName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append("Today: ${formatMinutesCompact(used)}")
                                if (policy != null) {
                                    if (policy.dailyLimitMinutes <= 0) append(" • Blocked by Admin")
                                    else append(" / Limit: ${policy.dailyLimitMinutes}m")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (limitHit) NeonCrimsonStart else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    NeonPillButton(
                        label = if (limitHit) "Blocked" else "Open",
                        startColor = if (limitHit) NeonCrimsonStart else startColor,
                        endColor = if (limitHit) NeonCrimsonEnd else endColor,
                        onClick = {
                            if (limitHit && policy != null) {
                                blockedAppNotice = policyBlockReason(policy, app.appName, used)
                            } else {
                                launchInstalledAndroidApp(context, app, onMessage)
                            }
                        }
                    )
                }
            }
            }
        }
    }

    val blocked = blockedAppNotice
    if (blocked != null) {
        AlertDialog(
            onDismissRequest = { blockedAppNotice = null },
            title = { Text(blocked.first) },
            text = { Text(blocked.second) },
            confirmButton = {
                Button(onClick = {
                    blockedAppNotice = null
                    onAskHelp()
                }) { Text("Ask Admin") }
            },
            dismissButton = {
                TextButton(onClick = { blockedAppNotice = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun KidAppLauncherTile(
    packageName: String?,
    name: String,
    icon: ImageVector,
    startColor: Color,
    endColor: Color,
    limitReached: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (packageName != null) {
            InstalledAppIconBox(
                packageName = packageName,
                appName = name,
                fallbackIcon = if (limitReached) Icons.Rounded.Lock else icon,
                startColor = startColor,
                endColor = endColor,
                boxSize = 54.dp,
                cornerRadius = 16.dp,
                iconSize = 26.dp,
                forceLockedOverlay = limitReached
            )
        } else {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(listOf(startColor, endColor)))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (limitReached) Icons.Rounded.Lock else icon,
                    contentDescription = name,
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

private fun kidAppStyle(appName: String, packageName: String): Triple<Color, Color, ImageVector> {
    val lower = "$appName $packageName".lowercase(Locale.ROOT)
    return when {
        "youtube" in lower -> Triple(Color(0xFFEF4444), Color(0xFFB91C1C), Icons.Rounded.PlayArrow)
        "chrome" in lower || "browser" in lower -> Triple(NeonBlueStart, NeonBlueEnd, Icons.Rounded.Public)
        "whatsapp" in lower || "message" in lower -> Triple(NeonEmeraldStart, NeonEmeraldEnd, Icons.Rounded.Chat)
        "facebook" in lower -> Triple(Color(0xFF2563EB), Color(0xFF1E3A8A), Icons.Rounded.Language)
        "play store" in lower || "vending" in lower -> Triple(NeonTealStart, NeonTealEnd, Icons.Rounded.Shop)
        "camera" in lower || "photo" in lower -> Triple(NeonOrangeStart, NeonOrangeEnd, Icons.Rounded.CameraAlt)
        "calc" in lower -> Triple(NeonPurpleStart, NeonBlueEnd, Icons.Rounded.Calculate)
        "book" in lower || "learn" in lower || "school" in lower || "khan" in lower -> Triple(NeonEmeraldStart, NeonTealEnd, Icons.Rounded.MenuBook)
        GAME_APP_KEYWORDS.any { it in lower } -> Triple(NeonPurpleStart, NeonPurpleEnd, Icons.Rounded.SportsEsports)
        else -> Triple(NeonBlueStart, NeonPurpleStart, Icons.Rounded.Apps)
    }
}

private fun launchInstalledAndroidApp(
    context: Context,
    app: InstalledLauncherApp,
    onMessage: (String) -> Unit
) {
    val intent = context.packageManager.getLaunchIntentForPackage(app.packageName)
    if (intent != null) {
        runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.onFailure {
            onMessage("Could not launch ${app.appName}.")
        }
    } else {
        onMessage("${app.appName} cannot be opened directly.")
    }
}
