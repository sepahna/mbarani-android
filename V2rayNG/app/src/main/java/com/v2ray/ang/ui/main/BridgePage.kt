package com.v2ray.ang.ui.main

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.QuickAccessActivity

@Composable
internal fun BridgeNavigation(selected: Int, select: (Int) -> Unit) {
    val fa = LocalConfiguration.current.locales[0].language == "fa"
    val labels = if (fa) listOf("VPN", "خدمات", "حساب من", "پشتیبانی") else listOf("VPN", "Services", "Account", "Support")
    NavigationBar {
        labels.forEachIndexed { index, label ->
            NavigationBarItem(selected = selected == index, onClick = { select(index) },
                icon = { Text(listOf("◈", "▦", "◎", "☏")[index], style = MaterialTheme.typography.titleLarge) },
                label = { Text(label, maxLines = 1) })
        }
    }
    BackHandler(selected != 0) { select(0) }
}

@Composable
internal fun BridgePage(tab: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val fa = LocalConfiguration.current.locales[0].language == "fa"
    fun open(path: String) {
        context.startActivity(Intent(context, QuickAccessActivity::class.java)
            .putExtra(QuickAccessActivity.EXTRA_URL, "https://mbarani.ir" + path))
    }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(when(tab) {
            1 -> if (fa) "خدمات بارانی" else "Barani Services"
            2 -> if (fa) "حساب کاربری" else "Barani Account"
            else -> if (fa) "مرکز پشتیبانی" else "Support Center"
        }, style = MaterialTheme.typography.headlineSmall)
        Text(if (fa) "نسخه آزمایشی — خدمات وب فعلی" else "Preview — existing web services",
            style = MaterialTheme.typography.bodySmall)
        if (tab == 1) {
            val items = listOf(
                Triple("خرید سرویس", "Plans", "/"),
                Triple("اپلیکیشن‌ها", "Apps", "/apps"),
                Triple("بلاگ", "Blog", "/blog"),
                Triple("ویدیوها", "Videos", "/video"),
                Triple("بازی‌ها", "Games", "/games"),
                Triple("مارکت", "Market", "/market")
            )
            items.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { item ->
                        OutlinedCard(onClick = { open(item.third) }, modifier = Modifier.weight(1f)) {
                            Text(if (fa) item.first else item.second, Modifier.padding(20.dp))
                        }
                    }
                }
            }
            Text(if (fa) "اطلاعیه‌ها و قیمت‌های زنده پس از آماده شدن API فعال می‌شوند." else "Live announcements and prices require the mobile API.")
        } else if (tab == 2) {
            Text(if (fa) "ورود اختصاصی پس از تکمیل امنیت API فعال می‌شود." else "Native sign-in will follow API security work.")
            Button(onClick = { open("/") }) { Text(if (fa) "سایت بارانی" else "Barani website") }
        } else {
            Button(onClick = { open("/support") }) { Text(if (fa) "ارتباط با پشتیبانی" else "Open support") }
        }
    }
}
