package com.v2ray.ang.ui.main

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.v2ray.ang.handler.ConnectionMonitor
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun HomeConnectionCard(running: Boolean, modifier: Modifier = Modifier, active: Boolean = true) {
    val context = LocalContext.current
    var raw by remember { mutableStateOf("") }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var network by remember { mutableStateOf("Unknown") }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(running, active, lifecycle) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        while (true) {
            raw = if (running) withContext(Dispatchers.IO) { ConnectionMonitor.snapshot() } else ""
            now = SystemClock.elapsedRealtime()
            if (!running) break
            delay(1000)
        }
        }
    }
    LaunchedEffect(active, lifecycle) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            network = withContext(Dispatchers.IO) { runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val caps = cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }.filter { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
                val wifi = caps.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
                val mobile = caps.any { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) }
                when { wifi && mobile -> "Wi-Fi / Mobile"; wifi -> "Wi-Fi"; mobile -> "Mobile data"; else -> "Unknown" }
            }.getOrDefault("Unknown") }
            delay(10000)
        }
        }
    }
    val parts = remember(raw) { raw.split("|") }
    val start = parts.getOrNull(0)?.toLongOrNull() ?: now
    fun number(i: Int) = parts.getOrNull(i)?.toIntOrNull() ?: 0
    val good = number(1)
    val bad = number(2)
    val status = number(5)
    val history = remember(raw) { parts.getOrNull(6).orEmpty().split(",").mapNotNull {
        val p = it.split(":")
        val k = p.getOrNull(0)?.toLongOrNull()
        val v = p.getOrNull(1)?.toIntOrNull()
        if (k != null && v != null) k to v else null
    }.toMap() }
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    val colors = listOf(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.25f), if(dark) Color(0xFF2DD4BF) else Color(0xFF087F79), if(dark) Color(0xFFF3BA63) else Color(0xFF946000), MaterialTheme.colorScheme.error, if(dark) Color(0xFF609BFF) else Color(0xFF245FC5))
    val elapsed = if (running && raw.isNotEmpty()) ((now-start)/1000).coerceAtLeast(0) else 0L
    Surface(modifier=modifier,shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("Connection Monitor",style=MaterialTheme.typography.labelLarge)
                Text(if(!running) "Offline" else listOf("Checking","Stable","Unstable","Unreachable","Recovered").getOrElse(status){"Checking"},color=colors.getOrElse(status){colors[0]},style=MaterialTheme.typography.labelMedium)
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Text("Connected for",style=MaterialTheme.typography.labelMedium)
                Text(String.format(Locale.US,"%02d:%02d:%02d",elapsed/3600,elapsed/60%60,elapsed%60),style=MaterialTheme.typography.titleLarge,color=colors[1])
            }
            Canvas(Modifier.fillMaxWidth().weight(1f)) {
                val step=size.width/60
                for(i in 0 until 60) {
                    val state=history[now/60000-59+i] ?: 0
                    drawRoundRect(colors.getOrElse(state){colors[0]},Offset(i*step,0f),Size(step*.72f,size.height),CornerRadius(step*.25f))
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("60 min ago",style=MaterialTheme.typography.labelSmall)
                Text("Now",style=MaterialTheme.typography.labelSmall)
            }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf("Probe success" to if(good+bad>0) String.format(Locale.US,"%.1f%%",100.0*good/(good+bad)) else "—", "Disconnects" to number(3).toString(), "Recovered" to number(4).toString()).forEachIndexed { i,item ->
                    Surface(Modifier.weight(1f),shape=RoundedCornerShape(8.dp),color=MaterialTheme.colorScheme.surface) {
                        Column(Modifier.padding(4.dp)) {
                            Text(item.first,style=MaterialTheme.typography.labelSmall,maxLines=1)
                            Text(item.second,style=MaterialTheme.typography.titleMedium,color=colors[listOf(1,2,4)[i]])
                        }
                    }
                }
            }
            Text("Network: "+network,style=MaterialTheme.typography.labelSmall)
        }
    }
}
