package dev.gamerewind.ui

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dev.gamerewind.core.Log
import net.minecraft.client.Minecraft
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * Translations for everything GameRewind shows. Follows the game language (OneClient's language selection);
 * a missing language or key falls back to English. Files: `assets/gamerewind/lang/<code>.json` (e.g. `de_de`).
 * The same files are used by OneConfig for the option titles (via their translation keys).
 */
object Lang {
    private const val PREFIX = "gamerewind."
    private val type = object : TypeToken<Map<String, String>>() {}.type
    private val english: Map<String, String> by lazy { load("en_us") ?: emptyMap() }
    @Volatile private var code: String = ""
    @Volatile private var current: Map<String, String> = emptyMap()

    /** Full key incl. prefix, for OneConfig option `nameKey`s. */
    fun key(key: String): String = PREFIX + key

    /** Translated text; `args` are inserted with String.format rules (%s, %d, %%). */
    fun t(key: String, vararg args: Any?): String {
        val full = PREFIX + key
        val pattern = languageMap()[full] ?: english[full] ?: return full
        return if (args.isEmpty()) pattern else runCatching { pattern.format(*args) }.getOrDefault(pattern)
    }

    private fun languageMap(): Map<String, String> {
        val lang = runCatching { Minecraft.getInstance()?.options?.language }.getOrNull()?.lowercase() ?: "en_us"
        if (lang != code) {
            current = if (lang == "en_us") english else load(lang) ?: emptyMap()
            code = lang
        }
        return current
    }

    private fun load(code: String): Map<String, String>? {
        val stream = Lang::class.java.getResourceAsStream("/assets/gamerewind/lang/$code.json") ?: return null
        return try {
            InputStreamReader(stream, StandardCharsets.UTF_8).use { Gson().fromJson<Map<String, String>>(it, type) }
        } catch (t: Throwable) {
            Log.warn("Could not read language file $code", t)
            null
        }
    }
}
