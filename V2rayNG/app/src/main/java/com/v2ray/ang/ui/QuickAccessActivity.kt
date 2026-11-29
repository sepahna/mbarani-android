package com.v2ray.ang.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.v2ray.ang.R

/** External browser access is disabled in the isolated Alpha branch. */
class QuickAccessActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            Toast.makeText(this, R.string.bridge_external_disabled, Toast.LENGTH_SHORT).show()
        }
        finish()
    }
    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
    }
}
