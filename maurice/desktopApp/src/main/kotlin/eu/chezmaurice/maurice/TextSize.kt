package eu.chezmaurice.maurice

import java.util.concurrent.TimeUnit

/**
 * The text size the member set in Windows (Settings → Accessibility → Text
 * size), which Compose does not read by itself: it only follows the display's
 * scale. Read once, when the app starts; 1 anywhere else, or when Windows
 * does not say.
 */
object SystemTextSize {
    fun scale(): Float {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return 1f
        return runCatching {
            val process = ProcessBuilder("reg", "query", """HKCU\Software\Microsoft\Accessibility""", "/v", "TextScaleFactor")
                .redirectErrorStream(true).start()
            val answer = process.inputStream.bufferedReader().readText()
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroy()
            parse(answer)
        }.getOrDefault(1f)
    }

    /** `TextScaleFactor    REG_DWORD    0x7d` is 125 %. Windows offers 100 to 225. */
    internal fun parse(answer: String): Float {
        val percent = Regex("""TextScaleFactor\s+REG_DWORD\s+0x([0-9a-fA-F]+)""").find(answer)
            ?.groupValues?.get(1)?.toIntOrNull(16) ?: return 1f
        return (percent / 100f).coerceIn(1f, 2.25f)
    }
}
