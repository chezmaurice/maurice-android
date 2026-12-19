package eu.chezmaurice.maurice

import eu.chezmaurice.carnet.platform.forgetsCarnetOfThoseWhoLeave
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import eu.chezmaurice.core.session.DeviceInfo
import eu.chezmaurice.core.session.FilePairings
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.core.store.FileKeyValueStore
import kotlin.system.exitProcess

/**
 * What the household's server is told this app runs on: Windows or Linux.
 * None on the Mac, where this build is only a development convenience.
 */
private fun desktopDevice(): DeviceInfo? {
    val os = System.getProperty("os.name").orEmpty()
    val platform = when {
        os.startsWith("Windows") -> "Windows"
        os.startsWith("Linux") -> "Linux"
        else -> return null
    }
    return DeviceInfo(platform = platform, model = null, osVersion = System.getProperty("os.version"), app = "maurice", appVersion = System.getProperty("maurice.version"))
}

fun main() {
    // The households shared with Carnet (SharedPairings): one file both apps read.
    val store = FileKeyValueStore("Maurice")
    eu.chezmaurice.maurice.chat.FreshInstallDefaults.applyOnce(store)
    val session = Session(store, prefix = "maurice", device = desktopDevice(), shared = FilePairings())
    // A tower on the developer's machine, to try the entry by mail end to end: -Dmaurice.tower=http://localhost:8790.
    System.getProperty("maurice.tower")?.trim()?.trimEnd('/')?.takeIf { it.startsWith("http") }?.let { eu.chezmaurice.core.signup.towerBaseUrl = it }
    // What the tower shows on the page "this device is waiting". No link opens this app: the
    // page behind the mailed link, opened in a browser on any device, lets it in.
    eu.chezmaurice.maurice.onboarding.ThisDevice.entry = eu.chezmaurice.core.signup.EntryDevice("desktop", desktopDevice()?.platform ?: "Desktop")
    // Carnet, a section of the app since 7 December 2026.
    eu.chezmaurice.maurice.sections.AppSections.carnet = eu.chezmaurice.carnet.CarnetInMaurice
    // Whoever leaves the device takes what Carnet kept for them, the section opened or not.
    session.forgetsCarnetOfThoseWhoLeave()
    // CI: open the real window, draw for a few seconds, leave with 0. Proves the
    // app starts on that system (AWT, Skia, fonts), which a test scene cannot.
    if (System.getenv("MAURICE_SMOKE") != null) {
        Thread { Thread.sleep(8_000); println("smoke: window up"); exitProcess(0) }.apply { isDaemon = true }.start()
    }
    val textScale = SystemTextSize.scale()
    if (System.getenv("MAURICE_SMOKE") != null) println("smoke: text size $textScale")
    application {
        Window(
            onCloseRequest = ::exitApplication,
            icon = appIcon(),
            title = "Maurice",
            state = rememberWindowState(size = DpSize(1100.dp, 760.dp)),
        ) {
            // Back in front: what Carnet changed meanwhile.
            androidx.compose.runtime.LaunchedEffect(window) {
                window.addWindowFocusListener(object : java.awt.event.WindowAdapter() {
                    override fun windowGainedFocus(e: java.awt.event.WindowEvent?) = session.applyShared()
                })
            }
            // The title bar follows the look the member chose.
            val prefs by session.prefs.collectAsState()
            val theme = eu.chezmaurice.ui.themeFor(prefs.palette)
            androidx.compose.runtime.LaunchedEffect(window, theme) {
                val answers = TitleBar.apply(window, theme)
                if (System.getenv("MAURICE_SMOKE") != null) println("smoke: title bar $answers")
            }
            // The text size set in Windows: labels follow it up to their limit, replies to the end.
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides
                    if (textScale > 1f) androidx.compose.ui.unit.Density(density.density, density.fontScale * textScale) else density,
            ) { MauriceApp(session) }
        }
    }
}

/** The window's icon (and the taskbar's): `icon.png`, from the export in `art/icons-2026-11/`. */
@Composable
private fun appIcon(): BitmapPainter? = remember {
    object {}.javaClass.getResourceAsStream("/icon.png")?.use { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()) }
}
