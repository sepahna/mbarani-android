package com.v2ray.ang.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.v2ray.ang.AppConfig

/** Use the installed browser engine in a Custom Tab, not a separate WebView. */
class QuickAccessActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val requested = Uri.parse(intent.getStringExtra(EXTRA_URL).orEmpty())
            val url = if (requested.scheme == "https" &&
                requested.host in listOf("mbarani.ir", "www.mbarani.ir", "tools.baranix.ir")) requested
                else Uri.parse(AppConfig.SITE_URL)
            val tab = Intent(Intent.ACTION_VIEW, url).apply {
                putExtras(Bundle().apply {
                    putBinder("android.support.customtabs.extra.SESSION", null)
                })
                putExtra("android.support.customtabs.extra.TITLE_VISIBILITY", 1)
            }
            runCatching { startActivity(tab) }.recoverCatching {
                startActivity(Intent(Intent.ACTION_VIEW, url))
            }.onFailure {
                Toast.makeText(this, "No browser available", Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }
    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
    }
}
