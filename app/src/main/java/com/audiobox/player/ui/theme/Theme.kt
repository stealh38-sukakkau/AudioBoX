package com.audiobox.player.ui.theme

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import coil.imageLoader
import com.audiobox.player.data.AppThemeChoice
import com.audiobox.player.data.jellyfin.JellyfinAuthManager
import com.audiobox.player.ui.components.createArtworkRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppThemeState(
    val primary: Color,
    val dark: Color,
    val accent: Color,
    val onAccent: Color
)

private val FallbackThemeState = AppThemeState(
    primary = Color(0xFF26A69A),
    dark = Color(0xFF002D2A),
    accent = Color(0xFF64D8CB),
    onAccent = Color(0xFF00201D)
)

val LocalAppThemeState = staticCompositionLocalOf { FallbackThemeState }

@Composable
fun AudioboxTheme(
    choice: AppThemeChoice = AppThemeChoice.DARK,
    dynamicColors: Boolean = true,
    artworkUrl: String? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val authManager = remember(context) { JellyfinAuthManager(context) }
    val session = authManager.getSession()
    val artworkRequest = remember(
        context, artworkUrl, dynamicColors, session?.accessToken, session?.serverUrl
    ) {
        artworkUrl?.takeIf { dynamicColors && it.isNotBlank() }?.let {
            createArtworkRequest(context, it, authManager, softwareBitmap = true, decodeSizePx = 128)
        }
    }
    val imageLoader = context.imageLoader
    val paletteState = remember { mutableStateOf(FallbackThemeState) }
    LaunchedEffect(artworkRequest, dynamicColors, imageLoader) {
        if (!dynamicColors || artworkRequest == null) {
            paletteState.value = FallbackThemeState
        } else {
            val result = try {
                imageLoader.execute(artworkRequest)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val bitmap = (result?.drawable as? BitmapDrawable)?.bitmap
            val extracted = bitmap?.let { withContext(Dispatchers.Default) { extractArtworkPalette(it) } }
            paletteState.value = extracted ?: FallbackThemeState
        }
    }
    val targetPalette = paletteState.value

    val primary by animateColorAsState(targetPalette.primary, tween(400), label = "themePrimary")
    val dark by animateColorAsState(targetPalette.dark, tween(400), label = "themeDark")
    val accent by animateColorAsState(targetPalette.accent, tween(400), label = "themeAccent")
    val animatedPalette = remember(primary, dark, accent) {
        AppThemeState(
            primary = primary,
            dark = dark,
            accent = accent,
            onAccent = if (accent.luminance() > 0.179f) Color.Black else Color.White
        )
    }

    val view = LocalView.current
    val isLight = when (choice) {
        AppThemeChoice.LIGHT -> true
        AppThemeChoice.DARK -> false
        AppThemeChoice.SYSTEM -> !androidx.compose.foundation.isSystemInDarkTheme()
    }
    val lightBackground = Color(0xFFF7F7F8)
    val background = if (isLight) lightBackground else dark
    val scheme = remember(isLight, accent, primary, background, animatedPalette.onAccent) {
        if (isLight) {
            lightColorScheme(
                primary = accent,
                secondary = primary,
                background = lightBackground,
                surface = lerp(Color.White, accent, 0.025f),
                onPrimary = animatedPalette.onAccent,
                onSecondary = if (primary.luminance() > 0.48f) Color.Black else Color.White,
                onBackground = Color(0xFF17171B),
                onSurface = Color(0xFF17171B)
            )
        } else {
            darkColorScheme(
                primary = accent,
                secondary = primary,
                background = background,
                surface = lerp(Color(0xFF121212), dark, 0.24f),
                onPrimary = animatedPalette.onAccent,
                onSecondary = if (primary.luminance() > 0.48f) Color.Black else Color.White,
                onBackground = Color.White,
                onSurface = Color.White
            )
        }
    }

    if (!view.isInEditMode) {
        SideEffect {
            setAudioboxPalette(isLight, animatedPalette)
            val window = (view.context as Activity).window
            window.statusBarColor = background.toArgb()
            window.navigationBarColor = background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = isLight
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = isLight
        }
    }

    CompositionLocalProvider(LocalAppThemeState provides animatedPalette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = Typography,
            content = content
        )
    }
}

private fun extractArtworkPalette(bitmap: Bitmap): AppThemeState? {
    if (bitmap.width <= 0 || bitmap.height <= 0) return null

    val stride = maxOf(1, maxOf(bitmap.width, bitmap.height) / 64)
    val counts = HashMap<Int, Int>()
    var y = 0
    while (y < bitmap.height) {
        var x = 0
        while (x < bitmap.width) {
            val pixel = bitmap.getPixel(x, y)
            if (AndroidColor.alpha(pixel) >= 180) {
                val r = AndroidColor.red(pixel)
                val g = AndroidColor.green(pixel)
                val b = AndroidColor.blue(pixel)
                val hsv = FloatArray(3)
                AndroidColor.RGBToHSV(r, g, b, hsv)
                if (hsv[2] in 0.12f..0.94f) {
                    val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
                    counts[key] = (counts[key] ?: 0) + 1
                }
            }
            x += stride
        }
        y += stride
    }
    if (counts.isEmpty()) return null

    val dominant = counts.maxByOrNull { (key, count) ->
        val r = (((key shr 10) and 31) shl 3) + 4
        val g = (((key shr 5) and 31) shl 3) + 4
        val b = ((key and 31) shl 3) + 4
        val hsv = FloatArray(3)
        AndroidColor.RGBToHSV(r, g, b, hsv)
        val saturationWeight = 0.35f + hsv[1] * 0.65f
        val midToneWeight = 1f - kotlin.math.abs(hsv[2] - 0.58f) * 0.7f
        count * saturationWeight * midToneWeight
    }?.key ?: return null

    val red = (((dominant shr 10) and 31) shl 3) + 4
    val green = (((dominant shr 5) and 31) shl 3) + 4
    val blue = ((dominant and 31) shl 3) + 4
    val primary = Color(AndroidColor.rgb(red, green, blue))
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(primary.toArgb(), hsv)
    val darkHsv = hsv.copyOf().also { it[2] = (it[2] * 0.22f).coerceIn(0.035f, 0.20f) }
    val accentHsv = hsv.copyOf().also {
        it[1] = it[1].coerceIn(0.52f, 0.88f)
        it[2] = it[2].coerceIn(0.72f, 0.96f)
    }
    return AppThemeState(
        primary = primary,
        dark = Color(AndroidColor.HSVToColor(darkHsv)),
        accent = Color(AndroidColor.HSVToColor(accentHsv)),
        onAccent = Color.White
    )
}
