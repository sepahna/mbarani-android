package com.v2ray.ang.ui.main

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.ui.QuickAccessActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.compose.AppDivider
import com.v2ray.ang.ui.compose.verticalScrollbar

enum class MainDestination(@DrawableRes val iconRes: Int, @StringRes val labelRes: Int) {
    Subscriptions(R.drawable.ic_subscriptions_24dp, R.string.title_sub_setting),
    PerAppProxy(R.drawable.ic_per_apps_24dp, R.string.per_app_proxy_settings),
    Routing(R.drawable.ic_routing_24dp, R.string.routing_settings_title),
    UserAssets(R.drawable.ic_file_24dp, R.string.title_user_asset_setting),
    Settings(R.drawable.ic_settings_24dp, R.string.title_settings),
    QuickAccess(R.drawable.ic_promotion_24dp, R.string.title_quick_access),
    Logcat(R.drawable.ic_logcat_24dp, R.string.title_logcat),
    CheckUpdate(R.drawable.ic_check_update_24dp, R.string.update_check_for_update),
    BackupRestore(R.drawable.ic_restore_24dp, R.string.title_configuration_backup_restore),
    About(R.drawable.ic_about_24dp, R.string.title_about)
}

private val primaryDrawerItems = listOf(
    MainDestination.QuickAccess,
    MainDestination.Subscriptions,
    MainDestination.PerAppProxy,
    MainDestination.Routing,
    MainDestination.UserAssets,
    MainDestination.Settings
)

private val drawerItems = primaryDrawerItems + listOf(
    MainDestination.Logcat,
    MainDestination.CheckUpdate,
    MainDestination.BackupRestore,
    MainDestination.About
)

@Composable
fun MainDrawerContent(drawerState: DrawerState, onNavigate: (MainDestination) -> Unit) {
    val drawerScrollState = rememberScrollState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val language = LocalConfiguration.current.locales[0].language
    val fa = language == "fa"
    fun openSite(path: String) {
        context.startActivity(Intent(context, QuickAccessActivity::class.java)
            .putExtra(QuickAccessActivity.EXTRA_URL, "https://mbarani.ir" + path))
    }

    ModalDrawerSheet(
        drawerState = drawerState,
        modifier = Modifier.fillMaxWidth(0.75f),
        drawerContainerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(drawerScrollState)
                .verticalScrollbar(drawerScrollState)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_barani_logo),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier
                            .size(76.dp)
                            .clickable { onNavigate(MainDestination.QuickAccess) }
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(Triple(R.drawable.ic_telegram_24dp, "/channel", "Channel"),
                    Triple(R.drawable.ic_home_24dp, "", "Website"),
                    Triple(R.drawable.ic_feedback_24dp, "/support", "Support"),
                    Triple(R.drawable.ic_cart_24dp, "", "Shop")).forEach { (icon, path, label) ->
                    androidx.compose.material3.IconButton(onClick = { openSite(path) }) {
                        Icon(painterResource(icon), contentDescription = label)
                    }
                }
            }
            AppDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = fa, onClick = { AppLocaleManager.setApplicationLanguage("fa") },
                    label = { Text("🇮🇷 FA") }, modifier = Modifier.weight(1f))
                FilterChip(selected = language == "en", onClick = { AppLocaleManager.setApplicationLanguage("en") },
                    label = { Text("🇬🇧 EN") }, modifier = Modifier.weight(1f))
            }
            AppDivider()
            drawerItems.forEachIndexed { index, item ->
                if (index == 1) {
                    val shortcuts = listOf(
                        Triple(R.drawable.ic_cloud_download_24dp, "/apps", if (fa) "برنامه‌ها" else "Apps"),
                        Triple(R.drawable.ic_video_24dp, "/video", if (fa) "ویدیو" else "Videos"),
                        Triple(R.drawable.ic_description_24dp, "/blog", if (fa) "بلاگ" else "Blog"),
                        Triple(R.drawable.ic_drawer_game, "/games", if (fa) "بازی" else "Games"),
                        Triple(R.drawable.ic_drawer_market, "/market", if (fa) "قیمت ارز و طلا" else "Currency & Gold"),
                        Triple(R.drawable.ic_feedback_24dp, "/support", if (fa) "پشتیبانی" else "Support")
                    )
                    shortcuts.forEach { (icon, path, label) ->
                        NavigationDrawerItem(label = { Text(label) }, selected = false,
                            onClick = { openSite(path) }, icon = { Icon(painterResource(icon), null) },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding))
                    }
                    AppDivider()
                }
                if (item == MainDestination.About) {
                    AppDivider()
                    FreeToolsGrid(fa) { path ->
                        scope.launch { drawerState.close() }
                        context.startActivity(Intent(context, QuickAccessActivity::class.java)
                            .putExtra(QuickAccessActivity.EXTRA_URL, "https://tools.baranix.ir" + path))
                    }
                    AppDivider()
                }
                if (index == primaryDrawerItems.size) AppDivider()
                NavigationDrawerItem(
                    label = { Text(stringResource(item.labelRes)) },
                    selected = false,
                    onClick = { onNavigate(item) },
                    icon = { Icon(painterResource(item.iconRes), contentDescription = null) },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
            }
        }
    }
}

private data class DrawerTool(val icon: Int, val fa: String, val en: String, val path: String)

@Composable
private fun FreeToolsGrid(fa: Boolean, onOpen: (String) -> Unit) {
    val tools = listOf(
        DrawerTool(R.drawable.ic_tool_edit, "ویرایش عکس", "Image editor", "/image-generic/editor"),
        DrawerTool(R.drawable.ic_tool_compress, "فشرده‌سازی عکس", "Compress", "/image-generic/compress"),
        DrawerTool(R.drawable.ic_tool_qr, "QR", "QR", "/image-generic/qr-code"),
        DrawerTool(R.drawable.ic_tool_pdf, "ابزار PDF", "PDF tools", "/categories/pdf"),
        DrawerTool(R.drawable.ic_video_24dp, "ابزار ویدیو", "Video tools", "/categories/video"),
        DrawerTool(R.drawable.ic_tool_audio, "ابزار صدا", "Audio tools", "/categories/audio"),
        DrawerTool(R.drawable.ic_tool_text, "ابزار متن", "Text tools", "/categories/string"),
        DrawerTool(R.drawable.ic_tool_more, "ابزار بیشتر", "More tools", "/")
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (fa) "ابزار رایگان" else "Free Tools",
            style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 8.dp))
        tools.chunked(4).forEach { items ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items.forEach { tool ->
                    Surface(onClick = { onOpen(tool.path) }, modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Column(Modifier.padding(horizontal = 2.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.size(32.dp).background(
                                Brush.linearGradient(listOf(Color(0xFF06B6D4), Color(0xFF2563EB))),
                                RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                Icon(painterResource(tool.icon), null, tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            Text(if (fa) tool.fa else tool.en, fontSize = 10.sp, lineHeight = 13.sp,
                                textAlign = TextAlign.Center, minLines = 3, maxLines = 3)
                        }
                    }
                }
            }
        }
    }
}
