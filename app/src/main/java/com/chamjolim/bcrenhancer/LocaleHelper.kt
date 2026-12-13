package com.chamjolim.bcrenhancer

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.core.content.edit
import java.util.Locale

/**
 * 앱 지원 언어 정의.
 * 추후 언어를 추가할 때는 `res/values-<tag>/strings.xml`을 추가하고
 * 이 enum에 항목 한 줄만 등록하면 UI와 Gemini 프롬프트까지 자동으로 대응됩니다.
 */
enum class AppLanguage(
    val prefValue: String,
    val languageTag: String?,
    @StringRes val labelRes: Int
) {
    SYSTEM("SYSTEM", null, R.string.language_system),
    ENGLISH("en", "en", R.string.language_english),
    KOREAN("ko", "ko", R.string.language_korean);

    companion object {
        fun fromPref(value: String?): AppLanguage =
            entries.firstOrNull { it.prefValue == value } ?: SYSTEM
    }
}

object LocaleHelper {
    private const val PREFS_NAME = "BCR_PREFS"
    private const val KEY_APP_LANGUAGE = "APP_LANGUAGE"

    fun getSavedLanguage(context: Context): AppLanguage {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            AppLanguage.fromPref(prefs.getString(KEY_APP_LANGUAGE, null))
        } catch (_: Exception) {
            AppLanguage.SYSTEM
        }
    }

    fun saveLanguage(context: Context, language: AppLanguage) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_APP_LANGUAGE, language.prefValue)
        }
    }

    fun wrapContext(base: Context): Context {
        val selected = getSavedLanguage(base)
        val tag = selected.languageTag ?: return base
        val targetLocale = Locale.forLanguageTag(tag)
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(targetLocale))
        return base.createConfigurationContext(config)
    }

    /**
     * 현재 앱 UI에 실제로 적용된 Locale을 반환합니다.
     * (시스템 언어 모드일 때는 기기 언어, 직접 지정 시 해당 언어)
     */
    fun getActiveLocale(context: Context): Locale {
        val locales = context.resources.configuration.locales
        return if (!locales.isEmpty) locales[0] else Locale.getDefault()
    }

    /**
     * Gemini 프롬프트에서 요약/키워드/라벨 언어를 지정할 때 사용할 영문 언어명 (예: "English", "Korean", "Japanese").
     */
    fun getActiveLanguageNameForPrompt(context: Context): String {
        val locale = getActiveLocale(context)
        return locale.getDisplayLanguage(Locale.ENGLISH).ifBlank { "English" }
    }
}
