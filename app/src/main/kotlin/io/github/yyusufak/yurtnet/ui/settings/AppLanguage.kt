package io.github.yyusufak.yurtnet.ui.settings

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi

/** The language the user picked for this app. Choosing needs Android 13+; older versions follow the system. */
enum class AppLanguage(val tag: String?) {
    SYSTEM(null), TURKISH("tr"), ENGLISH("en");

    companion object {
        /** Unknown or empty language tags (e.g. another locale set from system settings) mean [SYSTEM]. */
        fun fromTag(tag: String?): AppLanguage = entries.firstOrNull { it.tag != null && it.tag == tag } ?: SYSTEM

        val selectable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        fun current(context: Context): AppLanguage {
            if (!selectable) return SYSTEM
            return currentApi33(context)
        }

        fun apply(context: Context, language: AppLanguage) {
            if (!selectable) return
            applyApi33(context, language)
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun currentApi33(context: Context): AppLanguage {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            return if (locales.isEmpty) SYSTEM else fromTag(locales[0].language)
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun applyApi33(context: Context, language: AppLanguage) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                language.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
        }
    }
}
