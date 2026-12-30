package com.v2ray.ang.ui.main

import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.v2ray.ang.R
import com.v2ray.ang.ui.compose.AppDivider
import com.v2ray.ang.ui.compose.colorFabActive
import kotlinx.coroutines.launch

@Composable
fun MainBottomBar(
    displayText: String,
    saver: Boolean = false,
    isRunning: Boolean,
    isDarkTheme: Boolean,
    onAction: (MainAction) -> Unit
) {
    val scope = rememberCoroutineScope()
    val rotationAnim = remember { Animatable(0f) }
    var showGuide by remember { mutableStateOf(false) }
    val powerColor by animateColorAsState(
        targetValue = if (isRunning) Color(0xFF1B8A4A) else Color(0xFFC43838),
        animationSpec = tween(durationMillis = 450),
        label = "powerColor",
    )

    LaunchedEffect(isRunning) {
        if (!isRunning && !saver) {
            rotationAnim.snapTo(0f)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        AppDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = displayText,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                modifier = Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable { onAction(MainAction.TestCurrentServer) }
                    .wrapContentHeight(Alignment.CenterVertically)
                    .padding(horizontal = 4.dp),
            )
            CompactBottomAction(
                icon = R.drawable.ic_help_24dp,
                label = stringResource(R.string.compact_guide),
                description = stringResource(R.string.acc_guide),
                isDarkTheme = isDarkTheme,
                onClick = { showGuide = true },
            )
            CompactBottomAction(
                icon = R.drawable.ic_refresh_24dp,
                label = stringResource(R.string.compact_update),
                description = stringResource(R.string.acc_update_current_subscription),
                isDarkTheme = isDarkTheme,
                onClick = { onAction(MainAction.UpdateSubscriptions) },
            )
            Box(modifier = Modifier.size(60.dp), contentAlignment = Alignment.Center) {
                if (isRunning && !saver) PowerPulse()
                Surface(shape = RoundedCornerShape(16.dp), color = powerColor, modifier = Modifier.size(56.dp).combinedClickable(
                    onLongClick = { onAction(MainAction.Panel(true)) }, onLongClickLabel = stringResource(R.string.sc_panel),
                    onClick = {
                        if (!isRunning && !saver) {
                            scope.launch {
                                rotationAnim.animateTo(720f, animationSpec = tween(durationMillis = 3000))
                            }
                        }
                        onAction(MainAction.ToggleService)
                    },
                )
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_power_24dp),
                            contentDescription = stringResource(if (isRunning) R.string.acc_stop else R.string.acc_start),
                            tint = Color.White,
                            modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = rotationAnim.value },
                        )
                        Text(
                            text = stringResource(if (isRunning) R.string.vpn_fab_on else R.string.vpn_fab_off),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
    if (showGuide) {
        ConnectionGuideDialog(onDismiss = { showGuide = false })
    }
}

@Composable
private fun CompactBottomAction(
    @androidx.annotation.DrawableRes icon: Int,
    label: String,
    description: String,
    isDarkTheme: Boolean,
    onClick: () -> Unit,
) {
    FloatingActionButton(
        onClick = onClick,
        containerColor = if (isDarkTheme) Color(0xFF1B3A4B) else Color(0xFF24566A),
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            Text(label, color = Color.White, fontSize = 10.sp, lineHeight = 12.sp,
                modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

@Composable
private fun PowerPulse() {
    val pulse by rememberInfiniteTransition(label = "powerPulse").animateFloat(
        initialValue = 1f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 900), RepeatMode.Reverse),
        label = "powerPulseScale",
    )
    Box(
        modifier = Modifier
            .size(56.dp)
            .graphicsLayer {
                scaleX = pulse
                scaleY = pulse
            }
            .background(Color(0x331B8A4A), CircleShape)
    )
}

@Composable
private fun ConnectionGuideDialog(onDismiss: () -> Unit) {
    val scroll = rememberScrollState()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 18.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 560.dp)
                    .verticalScroll(scroll)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .background(colorFabActive, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_help_24dp),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(
                            text = stringResource(R.string.guide_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.guide_intro),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                GuideCard("۱", R.string.guide_config_title, R.string.guide_config_body)
                GuideCard("۲", R.string.guide_sub_title, R.string.guide_sub_body)
                GuideCard("۳", R.string.guide_update_title, R.string.guide_update_body)
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(stringResource(R.string.guide_done))
                }
            }
        }
    }
}

@Composable
private fun GuideCard(step: String, titleRes: Int, bodyRes: Int) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = step,
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = stringResource(bodyRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 22.sp
            )
        }
    }
}
