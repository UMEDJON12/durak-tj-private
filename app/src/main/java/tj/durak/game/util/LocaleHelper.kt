package tj.durak.game.util

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import tj.durak.game.data.PrefsManager
import java.util.Locale

object LocaleHelper {

    private val SUPPORTED = setOf("ru", "tg", "en")

    fun resolveLanguageCode(savedCode: String): String {
        if (savedCode in SUPPORTED) return savedCode
        val sysLang = Resources.getSystem().configuration.locales.get(0)?.language?.lowercase() ?: "en"
        return when {
            sysLang in SUPPORTED -> sysLang
            sysLang in setOf("uk", "be", "kk", "ky", "uz", "az", "hy", "ka", "mo", "ro") -> "ru"
            else -> "en"
        }
    }

    fun wrapContext(base: Context): Context {
        val saved = PrefsManager(base).languageCode
        val lang = resolveLanguageCode(saved)
        val locale = Locale(lang)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    fun applyLanguage(context: Context, code: String) {
        PrefsManager(context).languageCode = code
        val resolved = resolveLanguageCode(code)
        val locales = LocaleListCompat.forLanguageTags(resolved)
        AppCompatDelegate.setApplicationLocales(locales)
    }
}
