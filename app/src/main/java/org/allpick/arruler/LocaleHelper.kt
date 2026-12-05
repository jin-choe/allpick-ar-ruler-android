package org.allpick.arruler

import android.app.Activity
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * 5-language live in-app UI switcher (English, Korean, Simplified Chinese, Japanese, Hindi)
 * backed by AndroidX AppCompatDelegate.setApplicationLocales.
 */
object LocaleHelper {
    data class LangOption(
        val tag: String,
        val shortLabel: String,
        val nativeLabel: String
    )

    val SUPPORTED_LANGUAGES = listOf(
        LangOption("en", "EN", "English"),
        LangOption("ko", "KO", "한국어"),
        LangOption("zh", "中文", "中文 (简体)"),
        LangOption("ja", "日本語", "日本語"),
        LangOption("hi", "हिन्दी", "हिन्दी")
    )

    fun currentLangTag(): String {
        val appLocales = AppCompatDelegate.getApplicationLocales()
        val raw = if (!appLocales.isEmpty) {
            appLocales.toLanguageTags()
        } else {
            Locale.getDefault().language
        }
        val lower = raw.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("ko") -> "ko"
            lower.startsWith("zh") -> "zh"
            lower.startsWith("ja") -> "ja"
            lower.startsWith("hi") -> "hi"
            else -> "en"
        }
    }

    fun currentShortLabel(): String {
        val tag = currentLangTag()
        return SUPPORTED_LANGUAGES.firstOrNull { it.tag == tag }?.shortLabel ?: "EN"
    }

    fun applyLanguage(tag: String) {
        val normalized = when (tag.lowercase(Locale.ROOT)) {
            "ko", "en", "zh", "ja", "hi" -> tag.lowercase(Locale.ROOT)
            else -> "en"
        }
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(normalized))
    }

    fun showLanguagePickerDialog(activity: Activity) {
        val current = currentLangTag()
        val labels = SUPPORTED_LANGUAGES.map { it.nativeLabel }.toTypedArray()
        val checkedIdx = SUPPORTED_LANGUAGES.indexOfFirst { it.tag == current }.coerceAtLeast(0)

        AlertDialog.Builder(activity)
            .setTitle(R.string.lang_dialog_title)
            .setSingleChoiceItems(labels, checkedIdx) { dialog, which ->
                val selected = SUPPORTED_LANGUAGES[which]
                dialog.dismiss()
                if (selected.tag != current) {
                    applyLanguage(selected.tag)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
