package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import android.graphics.Bitmap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.model.AppUsageEntry
import com.example.data.model.DevicePolicy
import com.example.data.model.ManagedDevice
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MidnightNavyBase
import com.example.ui.theme.MonospaceNumberStyle
import com.example.ui.theme.NeonBlueEnd
import com.example.ui.theme.NeonBlueStart
import com.example.ui.theme.NeonCrimsonStart
import com.example.ui.theme.NeonCyanGlow
import com.example.ui.theme.NeonEmeraldEnd
import com.example.ui.theme.NeonEmeraldStart
import com.example.ui.theme.NeonOrangeStart
import com.example.ui.theme.NeonPurpleEnd
import com.example.ui.theme.NeonPurpleStart
import com.example.ui.theme.ShieldEmeraldDark
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NeonBackdropBox(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val telemetry = LocalTelemetryColors.current
    val brush = if (telemetry.isDark) {
        Brush.verticalGradient(
            colors = listOf(
                telemetry.heroGlowStart,
                MidnightNavyBase,
                DeepObsidian
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                MaterialTheme.colorScheme.background,
                MaterialTheme.colorScheme.surfaceContainerLow
            )
        )
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(brush)
    ) {
        content()
    }
}

@Composable
fun NeonGlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    cornerRadius: Dp = 20.dp,
    containerColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val telemetry = LocalTelemetryColors.current
    val resolvedBorder = borderColor ?: telemetry.glassBorder
    val resolvedBg = containerColor ?: telemetry.glassSurface

    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = resolvedBg,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.2.dp, resolvedBorder),
        tonalElevation = 0.dp,
        shadowElevation = if (telemetry.isDark) 6.dp else 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun NeonGradientKpiCard(
    title: String,
    value: String,
    deltaText: String,
    icon: ImageVector,
    startColor: Color,
    endColor: Color,
    modifier: Modifier = Modifier,
    deltaPositive: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(startColor, endColor)))
            .border(1.dp, Color.White.copy(alpha = 0.24f), shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.90f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = value,
                    style = MonospaceNumberStyle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1
                )
                Text(
                    text = deltaText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (deltaPositive) Color(0xFFB9F6CA) else Color(0xFFFFD180),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun NeonPhonePreview(
    accentStart: Color,
    accentEnd: Color,
    online: Boolean,
    modifier: Modifier = Modifier
) {
    val frameShape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .size(width = 48.dp, height = 84.dp)
            .clip(frameShape)
            .background(Color(0xFF070C1F))
            .border(
                width = 1.5.dp,
                color = if (online) ShieldEmeraldDark.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.28f),
                shape = frameShape
            )
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(9.dp))
                .background(Brush.linearGradient(listOf(accentStart, accentEnd)))
        ) {
            // Subtle wallpaper wave glow
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.24f),
                    radius = size.width * 0.65f,
                    center = Offset(size.width * 0.2f, size.height * 0.35f)
                )
                drawCircle(
                    color = NeonCyanGlow.copy(alpha = 0.30f),
                    radius = size.width * 0.55f,
                    center = Offset(size.width * 0.85f, size.height * 0.75f)
                )
            }
            // Top speaker notch
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp)
                    .size(width = 16.dp, height = 3.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
            )
        }
    }
}

@Composable
fun NeonPillButton(
    label: String,
    icon: ImageVector? = null,
    startColor: Color = NeonBlueStart,
    endColor: Color = NeonBlueEnd,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .height(38.dp)
                .clip(shape)
                .background(Brush.horizontalGradient(listOf(startColor, endColor)))
                .border(1.dp, Color.White.copy(alpha = 0.24f), shape)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun NeonActionTile(
    title: String,
    icon: ImageVector,
    startColor: Color,
    endColor: Color,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(if (compact) 14.dp else 18.dp)
    Column(
        modifier = modifier
            .height(if (compact) 74.dp else 88.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(startColor, endColor)))
            .border(1.dp, Color.White.copy(alpha = 0.26f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 6.dp else 10.dp, vertical = if (compact) 8.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = Color.White,
            modifier = Modifier.size(if (compact) 20.dp else 26.dp)
        )
        Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
        Text(
            text = title,
            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = if (compact) 13.sp else 15.sp
        )
    }
}

@Composable
fun DeviceStatusOverviewCard(
    onlineCount: Int,
    offlineCount: Int,
    restrictedCount: Int,
    trendPoints: List<Float>,
    onViewAll: () -> Unit
) {
    val total = (onlineCount + offlineCount + restrictedCount).coerceAtLeast(1)
    val onlinePct = ((onlineCount * 100) / total).coerceIn(0, 100)

    NeonGlassCard(
        borderColor = NeonBlueStart.copy(alpha = 0.45f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Device Status Overview",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            NeonPillButton(
                label = "View All",
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                startColor = NeonBlueStart.copy(alpha = 0.85f),
                endColor = NeonPurpleStart.copy(alpha = 0.85f),
                onClick = onViewAll,
                modifier = Modifier.testTag("overview_view_all_devices_btn")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            // Left: Glowing Donut Ring
            Box(
                modifier = Modifier.size(104.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = 11.dp.toPx()
                    val diameter = size.minDimension - stroke
                    val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                    val arcSize = Size(diameter, diameter)

                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                    val onlineSweep = (onlineCount.toFloat() / total.toFloat()) * 360f
                    val offlineSweep = (offlineCount.toFloat() / total.toFloat()) * 360f
                    if (onlineSweep > 0f) {
                        drawArc(
                            color = ShieldEmeraldDark,
                            startAngle = -90f,
                            sweepAngle = onlineSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                    if (offlineSweep > 0f) {
                        drawArc(
                            color = NeonCrimsonStart,
                            startAngle = -90f + onlineSweep,
                            sweepAngle = offlineSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "$onlinePct%",
                        style = MonospaceNumberStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Online",
                        style = MaterialTheme.typography.labelSmall,
                        color = ShieldEmeraldDark
                    )
                }
            }

            // Middle: Legend
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.widthIn(min = 82.dp)
            ) {
                LegendRow("Online", onlineCount, ShieldEmeraldDark)
                LegendRow("Offline", offlineCount, NeonCrimsonStart)
                LegendRow("Restricted", restrictedCount, Color(0xFF94A3B8))
            }

            // Right: Smooth Glowing Emerald Trend Line
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(92.dp)
            ) {
                val pts = if (trendPoints.size >= 2) trendPoints else listOf(0.3f, 0.55f, 0.72f, 0.9f)
                val maxVal = (pts.maxOrNull() ?: 1f).coerceAtLeast(1f)
                val w = size.width
                val h = size.height
                val padY = 10.dp.toPx()
                val usableH = (h - padY * 2f).coerceAtLeast(10f)

                // Horizontal grid lines
                for (i in 0..2) {
                    val y = padY + (usableH * i / 2f)
                    drawLine(
                        color = trackColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                val coords = pts.mapIndexed { idx, v ->
                    val x = if (pts.size == 1) w / 2f else (idx.toFloat() / (pts.size - 1)) * w
                    val norm = (v / maxVal).coerceIn(0.08f, 1f)
                    val y = padY + usableH * (1f - norm)
                    Offset(x, y)
                }

                val linePath = Path().apply {
                    coords.forEachIndexed { idx, pt ->
                        if (idx == 0) moveTo(pt.x, pt.y)
                        else {
                            val prev = coords[idx - 1]
                            val midX = (prev.x + pt.x) / 2f
                            cubicTo(midX, prev.y, midX, pt.y, pt.x, pt.y)
                        }
                    }
                }
                val areaPath = Path().apply {
                    addPath(linePath)
                    lineTo(coords.last().x, h)
                    lineTo(coords.first().x, h)
                    close()
                }
                drawPath(
                    path = areaPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            ShieldEmeraldDark.copy(alpha = 0.34f),
                            Color.Transparent
                        )
                    )
                )
                drawPath(
                    path = linePath,
                    color = ShieldEmeraldDark,
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                )
                coords.forEach { pt ->
                    drawCircle(color = ShieldEmeraldDark.copy(alpha = 0.35f), radius = 6.dp.toPx(), center = pt)
                    drawCircle(color = Color.White, radius = 2.8.dp.toPx(), center = pt)
                }
            }
        }
    }
}

@Composable
private fun LegendRow(label: String, count: Int, dotColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = "$label $count",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
fun TopAppsSummaryCard(
    entries: List<AppUsageEntry>,
    onViewAll: () -> Unit
) {
    val totalMinutes = entries.sumOf { it.minutesUsed }.coerceAtLeast(1)
    val topFour = entries.sortedByDescending { it.minutesUsed }.take(4)
    val othersMinutes = (entries.sumOf { it.minutesUsed } - topFour.sumOf { it.minutesUsed }).coerceAtLeast(0)

    NeonGlassCard(
        borderColor = NeonPurpleStart.copy(alpha = 0.42f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Top Apps",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            NeonPillButton(
                label = "View All",
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                startColor = NeonPurpleStart.copy(alpha = 0.85f),
                endColor = NeonBlueStart.copy(alpha = 0.85f),
                onClick = onViewAll
            )
        }

        if (topFour.isEmpty()) {
            Text(
                text = "Grant App Usage Access on connected devices to see real-time Top Apps shares here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                topFour.forEach { app ->
                    val pct = ((app.minutesUsed * 100f) / totalMinutes).coerceIn(1f, 100f)
                    val (bg, icon) = resolveAppVisual(app.appName)
                    TopAppTile(
                        name = app.appName,
                        pctLabel = String.format(Locale.US, "%.0f%%", pct),
                        bgColor = bg,
                        icon = icon,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (othersMinutes > 0) {
                    val pct = ((othersMinutes * 100f) / totalMinutes).coerceIn(1f, 100f)
                    TopAppTile(
                        name = "Others",
                        pctLabel = String.format(Locale.US, "%.0f%%", pct),
                        bgColor = Color(0xFF334155),
                        icon = Icons.Rounded.Apps,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun TopAppTile(
    name: String,
    pctLabel: String,
    bgColor: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(bgColor)
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = name,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = pctLabel,
            style = MonospaceNumberStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            color = ShieldEmeraldDark
        )
    }
}

fun resolveAppVisual(appName: String): Pair<Color, ImageVector> {
    val lower = appName.lowercase(Locale.ROOT)
    return when {
        "youtube" in lower -> Color(0xFFDC2626) to Icons.Rounded.PlayArrow
        "chrome" in lower || "browser" in lower -> Color(0xFF2563EB) to Icons.Rounded.Public
        "whatsapp" in lower || "message" in lower -> Color(0xFF16A34A) to Icons.Rounded.Chat
        "facebook" in lower || "social" in lower -> Color(0xFF1D4ED8) to Icons.Rounded.Language
        else -> NeonPurpleStart to Icons.Rounded.Apps
    }
}

@Composable
fun FamilyGuardBrandHeader(
    subtitle: String,
    isAdmin: Boolean,
    displayName: String,
    unreadNotifications: Int,
    showBack: Boolean = false,
    onBack: () -> Unit = {},
    onOpenNotifications: () -> Unit,
    onOpenProfile: () -> Unit
) {
    val telemetry = LocalTelemetryColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (showBack) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("header_back_btn")
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(telemetry.glassSurface)
                        .border(1.dp, telemetry.glassBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Glowing FamilyGuard Shield Crest
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(Brush.linearGradient(listOf(NeonBlueStart, NeonEmeraldStart)))
                .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = "FamilyGuard Shield",
                tint = Color.White,
                modifier = Modifier.size(23.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.ExtraBold)) {
                        append("Family")
                    }
                    withStyle(SpanStyle(color = ShieldEmeraldDark, fontWeight = FontWeight.ExtraBold)) {
                        append("Guard")
                    }
                },
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = if (showBack) 17.sp else 20.sp
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Notification Bell with Red Unread Badge
        IconButton(
            onClick = onOpenNotifications,
            modifier = Modifier.testTag("header_notifications_btn")
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(telemetry.glassSurface)
                    .border(1.dp, telemetry.glassBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Notifications,
                    contentDescription = "Notifications",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
                if (unreadNotifications > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 2.dp, end = 2.dp)
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(NeonCrimsonStart),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (unreadNotifications > 9) "9+" else "$unreadNotifications",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                }
            }
        }

        // Right Profile / Role Pill
        if (isAdmin) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(telemetry.glassSurface)
                    .border(1.dp, NeonBlueStart.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenProfile)
                    .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
                    .testTag("header_admin_profile_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box {
                    Image(
                        painter = painterResource(id = R.drawable.img_admin_avatar_1797266625404),
                        contentDescription = "Admin avatar",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, ShieldEmeraldDark, CircleShape)
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(ShieldEmeraldDark)
                            .border(1.dp, DeepObsidian, CircleShape)
                    )
                }
                Column {
                    Text(
                        text = "Admin",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = displayName.take(10),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        } else {
            val pillBrush = if (telemetry.isDark) {
                Brush.horizontalGradient(listOf(Color(0xFF1E293B), Color(0xFF312E81)))
            } else {
                Brush.horizontalGradient(listOf(Color(0xFFE0F2FE), Color(0xFFECFDF5)))
            }
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(999.dp))
                    .background(pillBrush)
                    .border(1.dp, NeonEmeraldStart.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenProfile)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("header_kid_monitored_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = "Monitored by Admin",
                    tint = ShieldEmeraldDark,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Protected",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (telemetry.isDark) Color.White else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

data class NeonNavItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val testTag: String
)

@Composable
fun NeonBottomNavigationBar(
    items: List<NeonNavItem>,
    selectedId: String,
    onSelect: (String) -> Unit
) {
    val telemetry = LocalTelemetryColors.current
    Surface(
        color = if (telemetry.isDark) Color(0xF0081029) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, telemetry.glassBorder),
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val isSelected = item.id == selectedId
                val pillShape = RoundedCornerShape(999.dp)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(pillShape)
                        .then(
                            if (isSelected) {
                                Modifier
                                    .background(Brush.horizontalGradient(listOf(NeonBlueStart, NeonPurpleStart)))
                                    .border(1.dp, Color.White.copy(alpha = 0.3f), pillShape)
                            } else {
                                Modifier
                            }
                        )
                        .clickable { onSelect(item.id) }
                        .padding(vertical = 7.dp, horizontal = 4.dp)
                        .testTag(item.testTag),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 10.sp
                        ),
                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun DeviceLocationDialog(
    device: ManagedDevice,
    onRefreshGps: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val hasFix = device.latitude != null && device.longitude != null
    val formattedUpdated = if (device.locationUpdatedAtMillis > 0L) {
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(device.locationUpdatedAtMillis))
    } else {
        "Awaiting GPS check-in"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        NeonGlassCard(
            borderColor = NeonPurpleStart.copy(alpha = 0.7f),
            containerColor = Color(0xFA0B1430),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .widthIn(max = 460.dp)
                .testTag("device_location_dialog")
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
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.linearGradient(listOf(NeonPurpleStart, NeonOrangeStart))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = "Device GPS Location",
                            tint = Color.White
                        )
                    }
                    Column {
                        Text(
                            text = device.deviceName.ifBlank { device.model },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "Foreground GPS Check-in",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFA3B4D9)
                        )
                    }
                }
                StatusPill(
                    label = if (hasFix) "GPS Active" else "No Fix Yet",
                    dotColor = if (hasFix) ShieldEmeraldDark else NeonOrangeStart,
                    containerColor = if (hasFix) ShieldEmeraldDark.copy(alpha = 0.2f) else NeonOrangeStart.copy(alpha = 0.2f),
                    contentColor = if (hasFix) ShieldEmeraldDark else NeonOrangeStart
                )
            }

            // Real Interactive OpenStreetMap + Leaflet Map View (pan, zoom, marker, coordinates)
            if (hasFix) {
                val lat = device.latitude ?: 0.0
                val lon = device.longitude ?: 0.0
                val escapedLabel = (device.locationLabel.ifBlank { device.deviceName.ifBlank { "Device" } })
                    .replace("\\", "\\\\")
                    .replace("'", "\\'")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                val mapHtml = """
                    <!DOCTYPE html>
                    <html>
                    <head>
                      <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=yes" />
                      <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
                      <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
                      <style>
                        html, body, #map { height: 100%; width: 100%; margin: 0; padding: 0; background: #0B1430; }
                      </style>
                    </head>
                    <body>
                      <div id="map"></div>
                      <script>
                        var map = L.map('map', { zoomControl: true }).setView([$lat, $lon], 15);
                        L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
                          maxZoom: 19,
                          attribution: '&copy; OpenStreetMap'
                        }).addTo(map);
                        var marker = L.marker([$lat, $lon]).addTo(map);
                        marker.bindPopup('<b>$escapedLabel</b><br/>' + ($lat).toFixed(5) + ', ' + ($lon).toFixed(5)).openPopup();
                      </script>
                    </body>
                    </html>
                """.trimIndent()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, NeonCyanGlow.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .testTag("live_interactive_gps_map")
                    ) {
                        @SuppressLint("SetJavaScriptEnabled")
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.builtInZoomControls = false
                                    webViewClient = WebViewClient()
                                    loadDataWithBaseURL("https://openstreetmap.org/", mapHtml, "text/html", "UTF-8", null)
                                }
                            },
                            update = { webView ->
                                val tagKey = "$lat,$lon,$escapedLabel"
                                if (webView.tag != tagKey) {
                                    webView.tag = tagKey
                                    webView.loadDataWithBaseURL("https://openstreetmap.org/", mapHtml, "text/html", "UTF-8", null)
                                }
                            }
                        )
                    }
                    Text(
                        text = device.locationLabel.ifBlank {
                            String.format(Locale.US, "%.5f, %.5f", lat, lon)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White
                    )
                    Text(
                        text = String.format(Locale.US, "LAT %.5f  •  LON %.5f", lat, lon),
                        style = MonospaceNumberStyle.copy(fontSize = 11.sp),
                        color = NeonCyanGlow
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.radialGradient(listOf(Color(0xFF1A2B63), Color(0xFF070C1F))))
                        .border(1.dp, NeonCyanGlow.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = "GPS Pin",
                            tint = NeonOrangeStart,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Tap Refresh GPS to fetch live coordinates",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }
            }

            Text(
                text = "Last GPS update: $formattedUpdated",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFA3B4D9)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onRefreshGps,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonBlueStart),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("refresh_gps_now_btn")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Refresh GPS")
                }

                if (hasFix) {
                    OutlinedButton(
                        onClick = {
                            val lat = device.latitude ?: return@OutlinedButton
                            val lon = device.longitude ?: return@OutlinedButton
                            val label = Uri.encode(device.deviceName.ifBlank { "FamilyGuard Device" })
                            val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon($label)")
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("open_in_maps_btn")
                    ) {
                        Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Maps")
                    }
                }
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.End)
                    .heightIn(min = 48.dp)
            ) {
                Text("Close", color = Color(0xFFCBD5E1))
            }
        }
    }
}

fun isPolicyBlockedNow(policy: DevicePolicy?, usedMinutes: Int): Boolean {
    if (policy == null || !policy.enabled) return false
    if (policy.dailyLimitMinutes <= 0) return true
    if (usedMinutes >= policy.dailyLimitMinutes) return true
    val nowHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val start = policy.allowedStartHour.coerceIn(0, 23)
    val end = policy.allowedEndHour.coerceIn(0, 24)
    return if (start < end) {
        nowHour < start || nowHour >= end
    } else if (start > end) {
        nowHour in end until start
    } else {
        true
    }
}

fun policyBlockReason(policy: DevicePolicy, appName: String, usedMinutes: Int): Pair<String, String> {
    if (policy.dailyLimitMinutes <= 0) {
        return "App Blocked by Admin" to "$appName is currently blocked on this device by your parent or administrator."
    }
    if (usedMinutes >= policy.dailyLimitMinutes) {
        return "Daily Time Limit Reached" to "You have reached the ${policy.dailyLimitMinutes} min daily limit set for $appName. Ask your parent/admin if you need extra time."
    }
    return "Outside Allowed Hours" to "$appName is only allowed between ${policy.allowedStartHour}:00 and ${policy.allowedEndHour}:00."
}

@Composable
fun InstalledAppIconBox(
    packageName: String,
    appName: String,
    fallbackIcon: ImageVector,
    startColor: Color,
    endColor: Color,
    boxSize: Dp,
    cornerRadius: Dp,
    iconSize: Dp,
    forceLockedOverlay: Boolean = false
) {
    val context = LocalContext.current
    val appBitmapState = produceState<ImageBitmap?>(initialValue = null, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                drawable.toBitmap(width = 96, height = 96, config = Bitmap.Config.ARGB_8888).asImageBitmap()
            }.getOrNull()
        }
    }
    val bmp = appBitmapState.value
    Box(
        modifier = Modifier
            .size(boxSize)
            .clip(RoundedCornerShape(cornerRadius))
            .then(
                if (bmp != null && !forceLockedOverlay) Modifier
                else Modifier.background(Brush.linearGradient(listOf(startColor, endColor)))
            )
            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(cornerRadius)),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null && !forceLockedOverlay) {
            Image(
                bitmap = bmp,
                contentDescription = appName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(cornerRadius))
            )
        } else {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = appName,
                tint = Color.White,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

