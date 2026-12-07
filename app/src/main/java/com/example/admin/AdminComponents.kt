package com.example.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatAdminTimestamp(millis: Long): String {
    if (millis <= 0L) return "Not set"
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(millis))
}

@Composable
fun AdminCard(
    modifier: Modifier = Modifier,
    borderColor: Color = AdminBorderNeon,
    containerColor: Color = AdminSurfaceNavy,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun AdminNeonButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isDanger: Boolean = false,
    testTag: String? = null
) {
    val bgColor = when {
        !enabled -> AdminSurfaceElevated
        isDanger -> AdminRedNeon
        else -> AdminGreenNeon
    }
    val textColor = when {
        !enabled -> AdminTextMuted
        isDanger -> Color.White
        else -> Color(0xFF04170B)
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = bgColor,
            disabledContainerColor = AdminSurfaceElevated,
            contentColor = textColor,
            disabledContentColor = AdminTextMuted
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AdminOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = AdminBorderNeon,
    textColor: Color = AdminTextPrimary,
    enabled: Boolean = true,
    testTag: String? = null
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (enabled) accentColor else AdminBorderNeon),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = textColor,
            disabledContentColor = AdminTextMuted
        ),
        modifier = modifier
            .height(48.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun AdminField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    testTag: String? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = if (placeholder.isNotEmpty()) { { Text(placeholder, color = AdminTextMuted) } } else null,
        singleLine = singleLine,
        visualTransformation = visualTransformation,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AdminGreenNeon,
            unfocusedBorderColor = AdminBorderNeon,
            focusedContainerColor = AdminBgBlack,
            unfocusedContainerColor = AdminBgBlack,
            focusedTextColor = AdminTextPrimary,
            unfocusedTextColor = AdminTextPrimary,
            focusedLabelColor = AdminGreenNeon,
            unfocusedLabelColor = AdminTextMuted,
            cursorColor = AdminGreenNeon
        ),
        modifier = modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    )
}

@Composable
fun AdminStatusBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.65f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = color,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AdminToggleRow(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    testTag: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = AdminTextPrimary, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AdminGreenNeon,
                uncheckedThumbColor = AdminTextMuted,
                uncheckedTrackColor = AdminSurfaceElevated
            )
        )
    }
}

@Composable
fun CopyableFieldRow(
    label: String,
    value: String,
    onCopied: (String) -> Unit,
    modifier: Modifier = Modifier,
    valueColor: Color = AdminTextPrimary,
    testTag: String? = null
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = AdminBgBlack,
        border = BorderStroke(1.dp, AdminBorderNeon),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = value.isNotBlank()) {
                clipboard.setText(AnnotatedString(value))
                onCopied("Copied $label")
            }
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
                Text(
                    text = value.ifBlank { "—" },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = {
                    if (value.isNotBlank()) {
                        clipboard.setText(AnnotatedString(value))
                        onCopied("Copied $label")
                    }
                },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy $label",
                    tint = AdminGreenNeon,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun AdminKpiTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(14.dp),
        color = AdminSurfaceNavy,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = AdminTextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = accent)
        }
    }
}

@Composable
fun AdminFilterChipsRow(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    selectedColor: Color = AdminGreenNeon
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { opt ->
            FilterChip(
                selected = selected == opt,
                onClick = { onSelect(opt) },
                label = { Text(opt) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = selectedColor,
                    selectedLabelColor = if (selectedColor == AdminRedNeon) Color.White else Color(0xFF04170B),
                    containerColor = AdminSurfaceElevated,
                    labelColor = AdminTextMuted
                )
            )
        }
    }
}

@Composable
fun RedGreenUidCenterCard(
    totalUsers: Int,
    verifiedNumericCount: Int,
    activeUids: Int,
    flaggedUids: Int,
    latestUidNumber: Long?,
    uidSearchQuery: String,
    onUidSearchChange: (String) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("red_green_uid_center_card"),
        shape = RoundedCornerShape(18.dp),
        color = AdminSurfaceNavy,
        border = BorderStroke(1.5.dp, AdminBorderNeon)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AdminSurfaceElevated)
                        .border(1.dp, AdminGreenNeon.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Badge, contentDescription = "UID Center", tint = AdminGreenNeon)
                }
                Column {
                    Text(
                        text = "UID Center (Red-Green Monitor)",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = AdminTextPrimary
                    )
                    Text(
                        text = "Latest UID: #${latestUidNumber ?: 100001} • $verifiedNumericCount/$totalUsers numeric assigned",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = AdminTextMuted
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color = AdminGreenNeon.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, AdminGreenNeon.copy(alpha = 0.65f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AdminGreenNeon, modifier = Modifier.size(16.dp))
                            Text("Active UIDs", style = MaterialTheme.typography.labelMedium, color = AdminGreenNeon)
                        }
                        Text(activeUids.toString(), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = AdminTextPrimary)
                    }
                }

                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    color = AdminRedNeon.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, AdminRedNeon.copy(alpha = 0.65f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AdminRedNeon, modifier = Modifier.size(16.dp))
                            Text("Flagged / Suspended", style = MaterialTheme.typography.labelMedium, color = AdminRedNeon)
                        }
                        Text(flaggedUids.toString(), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = AdminTextPrimary)
                    }
                }
            }

            AdminField(
                value = uidSearchQuery,
                onValueChange = onUidSearchChange,
                label = "Search UID #, Email, Name, or Code",
                placeholder = "e.g., 100001 or CC-...",
                testTag = "admin_uid_center_search"
            )
        }
    }
}

@Composable
fun AnalyticsRangeBar(
    selected: AnalyticsRangeFilter,
    onSelect: (AnalyticsRangeFilter) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnalyticsRangeFilter.entries.forEach { range ->
            FilterChip(
                selected = selected == range,
                onClick = { onSelect(range) },
                label = { Text(range.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = AdminGreenNeon,
                    selectedLabelColor = Color(0xFF04170B),
                    containerColor = AdminSurfaceElevated,
                    labelColor = AdminTextMuted
                )
            )
        }
    }
}

@Composable
fun AdminLineChartCard(
    title: String,
    values: List<Float>,
    labels: List<String>,
    lineColor: Color = AdminGreenNeon
) {
    AdminCard {
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = AdminTextPrimary)
        if (values.isEmpty()) {
            Text("No chart datapoints recorded yet.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp)
                    .padding(top = 6.dp)
            ) {
                val maxV = (values.maxOrNull() ?: 1f).coerceAtLeast(1f)
                val stepX = if (values.size > 1) size.width / (values.size - 1).toFloat() else size.width
                val path = Path()
                values.forEachIndexed { idx, v ->
                    val x = idx * stepX
                    val ratio = (v / maxV).coerceIn(0f, 1f)
                    val y = size.height - (ratio * (size.height - 16f)) - 8f
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    drawCircle(color = lineColor, radius = 4.dp.toPx(), center = Offset(x, y))
                }
                drawPath(path = path, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            }
            if (labels.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(labels.first(), style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
                    Text(labels.last(), style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
                }
            }
        }
    }
}

@Composable
fun AdminBarChartCard(
    title: String,
    bars: List<Pair<String, Float>>,
    barColor: Color = AdminGreenNeon
) {
    AdminCard {
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = AdminTextPrimary)
        if (bars.isEmpty()) {
            Text("No bar datapoints recorded yet.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
            ) {
                val maxV = (bars.maxOfOrNull { it.second } ?: 1f).coerceAtLeast(1f)
                val slotW = size.width / bars.size.toFloat()
                val barW = (slotW * 0.56f).coerceAtLeast(12f)
                bars.forEachIndexed { i, (_, value) ->
                    val ratio = (value / maxV).coerceIn(0.05f, 1f)
                    val barH = size.height * ratio
                    val x = i * slotW + (slotW - barW) / 2f
                    drawRect(color = barColor, topLeft = Offset(x, size.height - barH), size = Size(barW, barH))
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                bars.takeLast(5).forEach { (lbl, v) ->
                    Text("$lbl (${v.toInt()})", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
                }
            }
        }
    }
}

@Composable
fun AdminDonutChartCard(
    title: String,
    activeCount: Int,
    suspendedCount: Int,
    lockedZeroCoinsCount: Int
) {
    AdminCard {
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = AdminTextPrimary)
        val total = (activeCount + suspendedCount + lockedZeroCoinsCount).coerceAtLeast(1)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Canvas(modifier = Modifier.size(92.dp)) {
                val strokeW = 14.dp.toPx()
                val arcSize = Size(size.width - strokeW, size.height - strokeW)
                val topLeft = Offset(strokeW / 2f, strokeW / 2f)
                val activeSweep = (activeCount.toFloat() / total) * 360f
                val suspSweep = (suspendedCount.toFloat() / total) * 360f
                val lockedSweep = 360f - activeSweep - suspSweep
                var start = -90f
                if (activeSweep > 0f) {
                    drawArc(AdminGreenNeon, start, activeSweep, false, topLeft, arcSize, style = Stroke(strokeW))
                    start += activeSweep
                }
                if (suspSweep > 0f) {
                    drawArc(AdminRedNeon, start, suspSweep, false, topLeft, arcSize, style = Stroke(strokeW))
                    start += suspSweep
                }
                if (lockedSweep > 0f) {
                    drawArc(AdminAmberNeon, start, lockedSweep, false, topLeft, arcSize, style = Stroke(strokeW))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Active: $activeCount", style = MaterialTheme.typography.bodySmall, color = AdminGreenNeon)
                Text("Suspended / Banned: $suspendedCount", style = MaterialTheme.typography.bodySmall, color = AdminRedNeon)
                Text("0 Coins / Expired: $lockedZeroCoinsCount", style = MaterialTheme.typography.bodySmall, color = AdminAmberNeon)
            }
        }
    }
}
