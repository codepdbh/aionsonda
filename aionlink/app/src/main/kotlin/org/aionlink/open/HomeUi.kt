package org.aionlink.open

import androidx.compose.ui.res.stringResource
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Material You: on Android 12+ the colours follow the phone's wallpaper; older phones use AionLink's deep blue.
 * Follows the system light/dark setting.
 */
@Composable fun AionLinkTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(
            primary = Color(0xFF8AB4FF), onPrimary = Color(0xFF002E6B),
            primaryContainer = Color(0xFF14315F), onPrimaryContainer = Color(0xFFD8E2FF),
            secondaryContainer = Color(0xFF223A63), onSecondaryContainer = Color(0xFFD8E2FF),
            tertiary = Color(0xFF7FD8C0),
            background = Color(0xFF0B1220), onBackground = Color(0xFFE2E6EE),
            surface = Color(0xFF0B1220), onSurface = Color(0xFFE2E6EE),
            surfaceContainer = Color(0xFF162036), surfaceContainerHigh = Color(0xFF1C2841),
            surfaceContainerHighest = Color(0xFF243250),
            surfaceVariant = Color(0xFF1C2841), onSurfaceVariant = Color(0xFFB7C0D2),
        )
        else -> lightColorScheme(
            primary = Color(0xFF1F5FD1), onPrimary = Color.White,
            primaryContainer = Color(0xFFD8E2FF), onPrimaryContainer = Color(0xFF001A43),
            secondaryContainer = Color(0xFFDCE4F7), onSecondaryContainer = Color(0xFF14243F),
            tertiary = Color(0xFF00897B),
            background = Color(0xFFF6F8FC), onBackground = Color(0xFF151A23),
            surface = Color(0xFFF6F8FC), onSurface = Color(0xFF151A23),
            surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFEDF1F9),
            surfaceContainerHighest = Color(0xFFE3E8F2),
            surfaceVariant = Color(0xFFE3E8F2), onSurfaceVariant = Color(0xFF4A5366),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** What the owner needs to know at a glance. */
enum class HomeTone { IDLE, SETUP, BUSY, LIVE, PROBLEM }
data class HomeStatus(val title: String, val detail: String, val tone: HomeTone)

private val Live = Color(0xFF2FBF71)
private val Busy = Color(0xFFF2A93B)
private val Problem = Color(0xFFE5534B)

@OptIn(ExperimentalLayoutApi::class)
/** Gradient banner with the logo, the app name and its version. */
@Composable fun HomeHeader(appName: String, version: String) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
        .background(Brush.linearGradient(listOf(scheme.primaryContainer, scheme.secondaryContainer, scheme.surfaceContainerHigh)))
        .padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(scheme.surface.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.aionlink_logo), contentDescription = null, modifier = Modifier.size(48.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(appName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("Android Auto"); Pill("GAC AION"); Pill("v$version")
                }
            }
        }
    }
}

@Composable private fun Pill(text: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
    }
}

/** Large status: tone icon (pulsing while busy or live), title and one-line explanation. */
@Composable fun StatusCard(status: HomeStatus, busy: Boolean) {
    val accent = when (status.tone) {
        HomeTone.IDLE -> MaterialTheme.colorScheme.primary
        HomeTone.SETUP, HomeTone.BUSY -> Busy
        HomeTone.LIVE -> Live
        HomeTone.PROBLEM -> Problem
    }
    val icon = when (status.tone) {
        HomeTone.IDLE -> Icons.Rounded.CheckCircle
        HomeTone.SETUP -> Icons.Rounded.Warning
        HomeTone.BUSY -> Icons.Rounded.Refresh
        HomeTone.LIVE -> Icons.Rounded.PlayArrow
        HomeTone.PROBLEM -> Icons.Rounded.Warning
    }
    val pulse = rememberInfiniteTransition(label = "pulse")
    val ring by pulse.animateFloat(1f, 1.35f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "ring")
    val fade by pulse.animateFloat(0.45f, 0f, infiniteRepeatable(tween(1100), RepeatMode.Restart), label = "fade")
    val animated = busy || status.tone == HomeTone.LIVE
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    if (animated) Box(Modifier.size(48.dp).scale(ring).alpha(fade).clip(CircleShape).background(accent))
                    Box(Modifier.size(48.dp).clip(CircleShape).background(accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(status.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    if (status.detail.isNotBlank()) Text(status.detail, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            AnimatedVisibility(busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)), color = accent,
                    trackColor = accent.copy(alpha = 0.15f))
            }
        }
    }
}

/**
 * One requirement for a new phone; [action] is null when the owner has to do it elsewhere. [required] items block
 * "Listo para conectar"; the others are shown as recommendations.
 */
data class SetupItem(val title: String, val detail: String, val done: Boolean, val actionLabel: String?, val action: (() -> Unit)?,
                     val required: Boolean = true)

/** Checklist with progress; pending items first, each with the button that fixes it. */
@Composable fun SetupCard(items: List<SetupItem>) {
    val pendingRequired = items.count { !it.done && it.required }
    val done = items.count { it.done }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (pendingRequired > 0) stringResource(R.string.sonda_before_connecting) else stringResource(R.string.sonda_recommended),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.sonda_d_of_d_ready, done, items.size), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (pendingRequired > 0) Surface(shape = CircleShape, color = Busy.copy(alpha = 0.18f)) {
                    Text(stringResource(R.string.sonda_d_needed, pendingRequired), Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium, color = Busy, fontWeight = FontWeight.SemiBold)
                }
            }
            LinearProgressIndicator(progress = { if (items.isEmpty()) 1f else done / items.size.toFloat() },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = if (pendingRequired > 0) MaterialTheme.colorScheme.primary else Live, drawStopIndicator = {})
            items.filter { !it.done }.sortedBy { !it.required }.forEach { item -> SetupRow(item) }
            // Finished items stay folded so what is missing is all that shows.
            val finished = items.filter { it.done }
            if (finished.isNotEmpty()) {
                var open by rememberSaveable { mutableStateOf(false) }
                TextButton(onClick = { open = !open }) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Live, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (open) stringResource(R.string.sonda_hide_d_completed, finished.size) else stringResource(R.string.sonda_d_completed, finished.size))
                    Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = null)
                }
                AnimatedVisibility(open) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { finished.forEach { SetupRow(it) } }
                }
            }
        }
    }
}

@Composable private fun SetupRow(item: SetupItem) {
    val tint = when {
        item.done -> Live
        item.required -> Busy
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    // Text gets the full width; the fixing button sits underneath, so large system fonts never squeeze the title.
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(if (item.done) Icons.Rounded.CheckCircle else if (item.required) Icons.Rounded.Warning else Icons.Rounded.Info,
                contentDescription = null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (!item.done) {
                    if (!item.required) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Text(stringResource(R.string.sonda_recommended), Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(item.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (item.action != null && item.actionLabel != null)
                        FilledTonalButton(onClick = item.action, modifier = Modifier.padding(top = 4.dp)) { Text(item.actionLabel) }
                }
            }
        }
    }
}

/**
 * First use of Android Auto, as numbered steps. The first pending step is highlighted with its buttons; earlier
 * ones show a check. [onAction] opens what the step needs, [onConfirm] records a step only the owner can see.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun OnboardingCard(steps: List<AndroidAutoOnboarding.StepState>, testRunning: Boolean,
                               onAction: (AndroidAutoOnboarding.Step) -> Unit, onConfirm: (AndroidAutoOnboarding.Step) -> Unit) {
    val current = steps.firstOrNull { !it.done }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text(stringResource(R.string.sonda_android_auto_setup), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(stringResource(R.string.sonda_complete_this_setup_on_the_phone_before),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                }
            }
            steps.forEachIndexed { index, step ->
                val active = step === current
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(30.dp).clip(CircleShape)
                        .background(if (step.done) Live else if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .border(1.5.dp, if (step.done || active) Color.Transparent else MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.4f), CircleShape),
                        contentAlignment = Alignment.Center) {
                        if (step.done) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        else Text("${index + 1}", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(step.title, style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = if (step.done) 0.7f else 1f))
                        if (active) {
                            Text(step.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val label = when (step.step) {
                                    AndroidAutoOnboarding.Step.INSTALL -> stringResource(R.string.sonda_open_play_store)
                                    AndroidAutoOnboarding.Step.TEST -> if (testRunning) stringResource(R.string.sonda_testing) else stringResource(R.string.sonda_test_now)
                                    else -> stringResource(R.string.sonda_open_android_auto)
                                }
                                Button(onClick = { onAction(step.step) }, enabled = !(step.step == AndroidAutoOnboarding.Step.TEST && testRunning)) { Text(label) }
                                if (!step.auto) OutlinedButton(onClick = { onConfirm(step.step) }) { Text(stringResource(R.string.sonda_done), maxLines = 1, softWrap = false) }
                            }
                            if (step.step == AndroidAutoOnboarding.Step.TEST && testRunning)
                                LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)))
                        }
                    }
                }
            }
        }
    }
}

/** The main action: large pill button with an icon. */
@Composable fun PrimaryAction(label: String, icon: ImageVector, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, shape = CircleShape, modifier = Modifier.fillMaxWidth().height(60.dp),
        colors = if (danger) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors()) {
        Icon(icon, contentDescription = null); Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** A found receiver, shown as one tappable card. */
@Composable fun ReceiverRow(name: String, enabled: Boolean, onConnect: () -> Unit) {
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.sonda_iccoa_carlink_receiver), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = onConnect, enabled = enabled, shape = CircleShape) { Text(stringResource(R.string.sonda_connect)) }
        }
    }
}

/**
 * Android 13+ blocks accessibility and notification access for apps installed from an APK until the owner allows
 * "restricted settings" for this app. Three numbered steps, each with its own button; on many phones the menu entry
 * only appears after trying the switch once, hence the order.
 */
@Composable fun RestrictedSettingsGuide(kind: SpecialAccess.Kind, onDismiss: () -> Unit, onTry: () -> Unit, onAppInfo: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
        title = { Text(stringResource(R.string.sonda_settings_activate,
            stringResource(if (kind == SpecialAccess.Kind.ACCESSIBILITY) R.string.sonda_settings_touch else R.string.sonda_settings_notifications))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.sonda_android_restricts_this_setting_for_apps_installed),
                    style = MaterialTheme.typography.bodyMedium)
                GuideStep(1, stringResource(R.string.sonda_try_enabling_it), stringResource(R.string.sonda_toggle_aionsonda_if_android_shows_restricted_setting),
                    stringResource(R.string.sonda_try_enabling), onTry)
                GuideStep(2, stringResource(R.string.sonda_allow_restricted_settings), stringResource(R.string.sonda_settings_allow_detail),
                    stringResource(R.string.sonda_open_app_info), onAppInfo)
                GuideStep(3, stringResource(R.string.sonda_enable_it_again), stringResource(R.string.sonda_turn_on_the_aionsonda_switch), stringResource(R.string.sonda_enable), onTry)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sonda_homeui_done)) } })
}

@Composable private fun GuideStep(number: Int, title: String, detail: String, button: String, onClick: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Text("$number", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilledTonalButton(onClick = onClick) { Text(button) }
        }
    }
}
