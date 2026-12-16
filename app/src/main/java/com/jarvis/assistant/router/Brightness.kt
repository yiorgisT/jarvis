package com.jarvis.assistant.router

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import kotlin.math.roundToInt

/**
 * Screen brightness as an instant command: "lower the brightness", "brightness up", "set brightness to 40 percent",
 * and the Greek "χαμήλωσε τη φωτεινότητα" (rewritten by [GreekCommands]). Fork addition.
 *
 * Android lets an app change the system brightness only after the user allows "Modify system settings" for it.
 * Until then Jarvis opens that page and says so, instead of pretending it worked.
 */
object BrightnessCommand {
    private val WORDS = setOf("brightness", "brighter", "dimmer", "dim")
    private val UP = setOf("up", "increase", "raise", "higher", "brighter", "more", "max", "maximum", "full")
    private val DOWN = setOf("down", "decrease", "lower", "reduce", "dim", "dimmer", "less", "min", "minimum")
    private val OK = UP + DOWN + WORDS + setOf("the", "screen", "set", "to", "percent", "a", "bit", "little", "turn", "make", "it", "at", "%")

    /** Parses cleaned text ([Lexicon.clean]). */
    fun parse(t: String, words: List<String>): FastCommand? {
        if (words.none { it in WORDS } || words.size > 8) return null
        if ("settings" in words || "setting" in words) return null
        if (words.any { it !in OK && !it.all(Char::isDigit) }) return null
        val number = words.firstOrNull { it.all(Char::isDigit) }?.toIntOrNull()
        return when {
            number != null -> FastCommand.Brightness(BrightnessChange.SET, number.coerceIn(0, 100))
            words.any { it in setOf("max", "maximum", "full") } -> FastCommand.Brightness(BrightnessChange.SET, 100)
            words.any { it in setOf("min", "minimum") } -> FastCommand.Brightness(BrightnessChange.SET, 0)
            words.any { it in DOWN } -> FastCommand.Brightness(BrightnessChange.DOWN)
            words.any { it in UP } -> FastCommand.Brightness(BrightnessChange.UP)
            else -> null
        }
    }

    /** One step up or down: a quarter of the range, on a perceptual (square-root) scale so dim steps stay usable. */
    fun next(current255: Int, change: BrightnessChange, percent: Int?): Int {
        val now = kotlin.math.sqrt(current255.coerceIn(0, 255) / 255.0)
        val target = when (change) {
            BrightnessChange.UP -> (now + 0.25).coerceAtMost(1.0)
            BrightnessChange.DOWN -> (now - 0.25).coerceAtLeast(0.05)
            BrightnessChange.SET -> ((percent ?: 50).coerceIn(0, 100) / 100.0).coerceAtLeast(0.05)
        }
        return (target * target * 255).roundToInt().coerceIn(1, 255)
    }

    /** Percent as people read the brightness slider (perceptual). */
    fun percentOf(value255: Int) = (kotlin.math.sqrt(value255.coerceIn(0, 255) / 255.0) * 100).roundToInt()

    fun execute(context: Context, cmd: FastCommand.Brightness, open: (Intent) -> Boolean): FastActionExecutor.Result {
        if (!AndroidSettings.System.canWrite(context)) {
            val intent = Intent(AndroidSettings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + context.packageName))
            val opened = open(intent)
            return FastActionExecutor.Result(
                true, false,
                if (opened) "To change the brightness, allow Jarvis to modify system settings on the page I opened, then ask again."
                else "Allow Jarvis to modify system settings in Android's settings, then ask again.",
            )
        }
        val resolver = context.contentResolver
        // Adaptive brightness would undo the change at once: switch to manual, as the slider in quick settings does.
        AndroidSettings.System.putInt(resolver, AndroidSettings.System.SCREEN_BRIGHTNESS_MODE, AndroidSettings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val current = AndroidSettings.System.getInt(resolver, AndroidSettings.System.SCREEN_BRIGHTNESS, 128)
        val target = next(current, cmd.change, cmd.percent)
        AndroidSettings.System.putInt(resolver, AndroidSettings.System.SCREEN_BRIGHTNESS, target)
        val now = AndroidSettings.System.getInt(resolver, AndroidSettings.System.SCREEN_BRIGHTNESS, -1)
        return if (now == target) FastActionExecutor.Result(true, true, "Brightness is ${percentOf(now)} percent.")
        else FastActionExecutor.Result(true, false, "I couldn't change the brightness.")
    }
}
