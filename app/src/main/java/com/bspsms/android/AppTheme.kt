package com.bspsms.android

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

enum class ThemeMode { LIGHT, SYSTEM, DARK }

/** The four colour themes the user can pick (like "Sunset Orange" / "Emerald Green"). */
enum class ThemePalette(
    val key: String,
    val labelEn: String,
    val labelBn: String,
    val brandLight: Color,   // brand colour on light surfaces
    val brandDark: Color,    // brand colour on dark glass
    val deep: Color,         // deep tone for bars / gradients
    val darkTop: Color,
    val darkMid: Color,
    val darkBottom: Color,
    val lightTop: Color,
    val lightBottom: Color
) {
    SUNSET(
        "sunset", "Sunset Orange", "সানসেট অরেঞ্জ",
        Color(0xFFC2570C), Color(0xFFF08A24), Color(0xFF9A3F08),
        Color(0xFF2B1A0E), Color(0xFF4A2410), Color(0xFF3A1424),
        Color(0xFFFFF8F1), Color(0xFFFFE6CF)
    ),
    EMERALD(
        "emerald", "Emerald Green", "এমারেল্ড গ্রিন",
        Color(0xFF15803D), Color(0xFF3FB97A), Color(0xFF0F5E2C),
        Color(0xFF0E241B), Color(0xFF14402E), Color(0xFF0B2A33),
        Color(0xFFF2FBF6), Color(0xFFD5F2E1)
    ),
    OCEAN(
        "ocean", "Ocean Blue", "ওশান ব্লু",
        Color(0xFF123B70), Color(0xFF3D8FE0), Color(0xFF0D2C55),
        Color(0xFF0B1B33), Color(0xFF123B70), Color(0xFF0B2547),
        Color(0xFFF3F7FD), Color(0xFFD8E6F8)
    ),
    ROYAL(
        "royal", "Royal Purple", "রয়্যাল পার্পল",
        Color(0xFF6D28D9), Color(0xFFA46BE8), Color(0xFF4C1D95),
        Color(0xFF1E1230), Color(0xFF3A1E5C), Color(0xFF28123F),
        Color(0xFFF8F4FE), Color(0xFFE6D9F9)
    );

    companion object {
        fun fromKey(key: String?): ThemePalette = entries.firstOrNull { it.key == key } ?: SUNSET
    }
}

/**
 * Global theme tokens. Backed by Compose snapshot state, so reading a token anywhere
 * (even inside Canvas / draw lambdas) re-draws automatically when the user changes the theme.
 * In LIGHT mode every neutral token equals the colour the app used before, so nothing regresses.
 */
object GT {
    var mode by mutableStateOf(ThemeMode.SYSTEM)
    var palette by mutableStateOf(ThemePalette.SUNSET)
    var systemDark by mutableStateOf(false)

    val dark: Boolean get() = mode == ThemeMode.DARK || (mode == ThemeMode.SYSTEM && systemDark)

    // ---- brand ----
    val brand: Color get() = if (dark) palette.brandDark else palette.brandLight
    val brandSoft: Color get() = if (dark) palette.brandDark.copy(alpha = 0.92f) else palette.brandLight.copy(alpha = 0.92f)
    val brandDeep: Color get() = palette.deep
    val selectedBg: Color get() = if (dark) palette.brandDark.copy(alpha = 0.22f) else palette.brandLight.copy(alpha = 0.12f)

    // ---- text ----
    val ink900: Color get() = if (dark) Color(0xFFF8FAFC) else Color(0xFF0F172A)
    val ink800: Color get() = if (dark) Color(0xFFF1F5F9) else Color(0xFF1E293B)
    val ink700: Color get() = if (dark) Color(0xFFE2E8F0) else Color(0xFF334155)
    val ink600: Color get() = if (dark) Color(0xFFCBD5E1) else Color(0xFF475569)
    val ink500: Color get() = if (dark) Color(0xFFB4C0D0) else Color(0xFF64748B)
    val ink400: Color get() = if (dark) Color(0xFF8A97AB) else Color(0xFF94A3B8)

    // ---- glass surfaces ----
    val card: Color get() = if (dark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.86f)
    val soft: Color get() = if (dark) Color.White.copy(alpha = 0.07f) else Color(0xFFF1F5F9)
    val line: Color get() = if (dark) Color.White.copy(alpha = 0.18f) else Color(0xFFE2E8F0)
    val lineStrong: Color get() = if (dark) Color.White.copy(alpha = 0.30f) else Color(0xFFCBD5E1)
    /** Opaque card for panels that sit DIRECTLY over the portal web page (no gradient behind them). */
    val cardSolid: Color get() = if (dark) Color(0xFF2A1A10) else Color.White
    val drawerBg: Color get() = if (dark) Color(0xFF241509) else Color.White
    val pageSolid: Color get() = if (dark) palette.darkTop else Color(0xFFF8FAFC)

    /** Opaque page gradient (dark: deep tinted gradient like the glass design; light: soft tinted wash). */
    val pageBrush: Brush
        get() = if (dark) {
            Brush.linearGradient(
                colors = listOf(palette.darkTop, palette.darkMid, palette.darkBottom),
                start = androidx.compose.ui.geometry.Offset(0f, 0f),
                end = androidx.compose.ui.geometry.Offset(900f, 2400f)
            )
        } else {
            Brush.verticalGradient(listOf(palette.lightTop, palette.lightBottom))
        }

    // ---- persistence ----
    private const val PREFS = "bsp_theme_prefs"

    fun load(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        mode = runCatching { ThemeMode.valueOf(p.getString("mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
        palette = ThemePalette.fromKey(p.getString("palette", ThemePalette.SUNSET.key))
    }

    fun save(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("mode", mode.name)
            .putString("palette", palette.key)
            .apply()
    }

    private fun hex(c: Color): String = String.format("#%06X", 0xFFFFFF and c.toArgb())

    /** Handed to the web pages (hub + extension tools) so they can match the app theme. */
    fun toJson(): String = JSONObject().apply {
        put("dark", dark)
        put("palette", palette.key)
        put("brand", hex(brand))
        put("deep", hex(brandDeep))
        put("bgTop", hex(if (dark) palette.darkTop else palette.lightTop))
        put("bgMid", hex(if (dark) palette.darkMid else palette.lightBottom))
        put("bgBottom", hex(if (dark) palette.darkBottom else palette.lightBottom))
    }.toString()
}

@Composable
fun bspColorScheme(): ColorScheme =
    if (GT.dark) {
        darkColorScheme(
            primary = GT.brand,
            onPrimary = Color.White,
            background = GT.palette.darkTop,
            onBackground = Color(0xFFF8FAFC),
            surface = Color(0xFF2A1A10),
            onSurface = Color(0xFFF8FAFC),
            surfaceVariant = Color(0xFF3A2618),
            onSurfaceVariant = Color(0xFFE2E8F0)
        )
    } else {
        lightColorScheme(
            primary = GT.brand,
            onPrimary = Color.White
        )
    }

/** Light / System / Dark + colour theme chooser (shown in the drawer). */
@Composable
fun ThemeSettingsCard(locale: AppLocale, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bn = locale == AppLocale.BN
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(GT.card)
            .border(1.dp, GT.line, RoundedCornerShape(20.dp))
            .padding(14.dp)
    ) {
        Text(
            text = if (bn) "চেহারা" else "Appearance",
            color = GT.brand,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = if (bn) "অ্যাপ মোড" else "App Mode",
            color = GT.ink500,
            fontSize = 11.sp
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(GT.soft)
                .border(1.dp, GT.line, RoundedCornerShape(50))
                .padding(4.dp)
        ) {
            listOf(
                ThemeMode.LIGHT to (if (bn) "লাইট" else "Light"),
                ThemeMode.SYSTEM to (if (bn) "সিস্টেম" else "System"),
                ThemeMode.DARK to (if (bn) "ডার্ক" else "Dark")
            ).forEach { (m, label) ->
                val on = GT.mode == m
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (on) Brush.verticalGradient(listOf(GT.brand, GT.brandDeep))
                            else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                        )
                        .clickable {
                            GT.mode = m
                            GT.save(context)
                        }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (on) Color.White else GT.ink700,
                        fontSize = 12.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = if (bn) "রঙের থিম" else "App Color Theme",
            color = GT.ink500,
            fontSize = 11.sp
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ThemePalette.entries.forEach { p ->
                val on = GT.palette == p
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Brush.verticalGradient(listOf(p.brandDark, p.deep)))
                        .border(
                            if (on) 2.dp else 1.dp,
                            if (on) Color.White else Color.White.copy(alpha = 0.35f),
                            RoundedCornerShape(50)
                        )
                        .clickable {
                            GT.palette = p
                            GT.save(context)
                        }
                        .padding(horizontal = 13.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (on) {
                        Text("✔ ", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = if (bn) p.labelBn else p.labelEn,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
