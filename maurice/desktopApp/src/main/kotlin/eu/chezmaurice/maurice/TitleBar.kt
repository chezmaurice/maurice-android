package eu.chezmaurice.maurice

import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import eu.chezmaurice.ui.MauriceTheme

/**
 * The window's title bar in the theme's colours, on Windows: without it the
 * system draws a white bar over a dark app. Windows 11 takes the exact
 * colours; Windows 10 only knows a dark bar from a light one. Elsewhere, and
 * whenever the system refuses, the bar stays as the system draws it.
 */
internal object TitleBar {
    private interface Dwm : Library {
        fun DwmSetWindowAttribute(hwnd: Pointer, attribute: Int, value: IntByReference, size: Int): Int
    }

    private const val USE_IMMERSIVE_DARK_MODE = 20
    private const val CAPTION_COLOR = 35
    private const val TEXT_COLOR = 36

    private val dwm: Dwm? by lazy {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) null
        else runCatching { Native.load("dwmapi", Dwm::class.java) }.getOrNull()
    }

    /** The system's answer to each of the three settings (0 is yes), or null off Windows. */
    fun apply(window: ComposeWindow, theme: MauriceTheme): List<Int>? {
        val dwm = dwm ?: return null
        return runCatching {
            val hwnd = Pointer(window.windowHandle)
            fun set(attribute: Int, value: Int) = dwm.DwmSetWindowAttribute(hwnd, attribute, IntByReference(value), 4)
            listOf(
                set(USE_IMMERSIVE_DARK_MODE, if (theme.isDark) 1 else 0),
                set(CAPTION_COLOR, colorRef(theme.bg)),
                set(TEXT_COLOR, colorRef(theme.ink)),
            )
        }.getOrNull()
    }

    /** A COLORREF: 0x00BBGGRR. */
    internal fun colorRef(color: Color): Int {
        val argb = color.toArgb()
        return ((argb and 0xFF) shl 16) or (argb and 0xFF00) or ((argb shr 16) and 0xFF)
    }
}
