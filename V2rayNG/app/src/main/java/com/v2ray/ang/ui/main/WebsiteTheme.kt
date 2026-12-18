package com.v2ray.ang.ui.main

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.R

/** Colors traced to the deployed Barani app bundle and CSS; keep website-facing screens on these. */
internal object BaraniSitePalette {
    val midnight = Color(0xff07111f)
    val card = Color(0xff122038)
    val raised = Color(0xff182a45)
    val teal = Color(0xff2dd4bf)
    val cyan = Color(0xff22d3ee)
    val sky = Color(0xff38bdf8)
    val text = Color(0xffe8eef8)
    val muted = Color(0xff8fa3c1)
    val border = Color(0xff243553)
}

@Composable
internal fun WebsiteTheme(content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val siteFont = FontFamily(
        Font(R.font.vazirmatn_regular, FontWeight.Normal),
        Font(R.font.vazirmatn_medium, FontWeight.Medium),
        Font(R.font.vazirmatn_semibold, FontWeight.SemiBold),
        Font(R.font.vazirmatn_bold, FontWeight.Bold),
        Font(R.font.vazirmatn_extrabold, FontWeight.ExtraBold),
    )
    val baseTypography = MaterialTheme.typography
    val siteTypography = baseTypography.copy(
        displayLarge = baseTypography.displayLarge.copy(fontFamily = siteFont),
        displayMedium = baseTypography.displayMedium.copy(fontFamily = siteFont),
        displaySmall = baseTypography.displaySmall.copy(fontFamily = siteFont),
        headlineLarge = baseTypography.headlineLarge.copy(fontFamily = siteFont),
        headlineMedium = baseTypography.headlineMedium.copy(fontFamily = siteFont),
        headlineSmall = baseTypography.headlineSmall.copy(fontFamily = siteFont),
        titleLarge = baseTypography.titleLarge.copy(fontFamily = siteFont),
        titleMedium = baseTypography.titleMedium.copy(fontFamily = siteFont),
        titleSmall = baseTypography.titleSmall.copy(fontFamily = siteFont),
        bodyLarge = baseTypography.bodyLarge.copy(fontFamily = siteFont),
        bodyMedium = baseTypography.bodyMedium.copy(fontFamily = siteFont),
        bodySmall = baseTypography.bodySmall.copy(fontFamily = siteFont),
        labelLarge = baseTypography.labelLarge.copy(fontFamily = siteFont),
        labelMedium = baseTypography.labelMedium.copy(fontFamily = siteFont),
        labelSmall = baseTypography.labelSmall.copy(fontFamily = siteFont),
    )
    val colors = if (LocalDarkTheme.current) base.copy(
        background=BaraniSitePalette.midnight, onBackground=BaraniSitePalette.text,
        surface=BaraniSitePalette.card, onSurface=BaraniSitePalette.text,
        surfaceContainer=BaraniSitePalette.card, surfaceContainerLow=BaraniSitePalette.card,
        surfaceContainerHighest=BaraniSitePalette.raised, surfaceVariant=BaraniSitePalette.raised,
        onSurfaceVariant=BaraniSitePalette.muted, outlineVariant=BaraniSitePalette.border,
        primary=BaraniSitePalette.teal, onPrimary=BaraniSitePalette.midnight,
        primaryContainer=BaraniSitePalette.raised, onPrimaryContainer=BaraniSitePalette.text,
        secondary=Color(0xff38bdf8), error=Color(0xfffb7185)
    ) else base.copy(
        background=Color(0xfff4f7fb), onBackground=Color(0xff0f1b2d),
        surface=Color.White, onSurface=Color(0xff0f1b2d),
        surfaceContainer=Color.White, surfaceContainerLow=Color(0xfff4f7fb),
        surfaceContainerHighest=Color(0xfff0f4fa), surfaceVariant=Color(0xfff0f4fa),
        onSurfaceVariant=Color(0xff5b6b82), outlineVariant=Color(0xffd0dae8),
        primary=Color(0xff0d9488), onPrimary=Color.White,
        primaryContainer=Color(0xfff0f4fa), onPrimaryContainer=Color(0xff0f1b2d),
        secondary=Color(0xff0284c7),
    )
    MaterialTheme(colorScheme=colors, typography=siteTypography, shapes=Shapes(
        extraSmall=RoundedCornerShape(16.dp), small=RoundedCornerShape(16.dp),
        medium=RoundedCornerShape(24.dp), large=RoundedCornerShape(24.dp))) {
        Surface(color=colors.background, contentColor=colors.onBackground, content=content)
    }
}

@Composable
internal fun SitePrimaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp))
            .background(Brush.horizontalGradient(listOf(BaraniSitePalette.cyan, BaraniSitePalette.sky)))
            .semantics { role = Role.Button }
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Text(text, color = BaraniSitePalette.midnight, fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelLarge)
    }
}
