package com.v2ray.ang.ui.main

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.v2ray.ang.ui.compose.LocalDarkTheme

@Composable
internal fun WebsiteTheme(content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val colors = if (LocalDarkTheme.current) base.copy(
        background=Color(0xff07111f), onBackground=Color(0xffe8eef8),
        surface=Color(0xff122038), onSurface=Color(0xffe8eef8),
        surfaceContainer=Color(0xff122038), surfaceContainerLow=Color(0xff122038),
        surfaceContainerHighest=Color(0xff182a45), surfaceVariant=Color(0xff182a45),
        onSurfaceVariant=Color(0xff8fa3c1), outlineVariant=Color(0xff243553),
        primary=Color(0xff2dd4bf), onPrimary=Color(0xff07111f),
        primaryContainer=Color(0xff182a45), onPrimaryContainer=Color(0xffe8eef8),
        secondary=Color(0xff38bdf8), error=Color(0xfffb7185)
    ) else base.copy(primary=Color(0xff00695c), onPrimary=Color.White,
        primaryContainer=Color(0xffdcf7f3), onPrimaryContainer=Color(0xff07111f))
    MaterialTheme(colorScheme=colors, shapes=Shapes(
        extraSmall=RoundedCornerShape(16.dp), small=RoundedCornerShape(16.dp),
        medium=RoundedCornerShape(24.dp), large=RoundedCornerShape(24.dp))) {
        Surface(color=colors.background, contentColor=colors.onBackground, content=content)
    }
}
