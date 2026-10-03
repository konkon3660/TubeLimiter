package com.tubelimiter.app.locale

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.core.content.edit

/**
 * API 33 미만에서 고른 언어를 담아두는 곳. DataStore가 아닌 건 [AppLocales.wrap]이
 * attachBaseContext 안에서, 즉 화면이 뜨기 전에 동기로 읽어야 해서다.
 */
private const val PREFS_NAME = "app_language"
private const val KEY_TAG = "tag"

/** [AppLanguage]를 실제 Context에 적용하는 쪽. */
object AppLocales {

    /**
     * API 33+는 시스템의 앱별 언어(LocaleManager)가 저장도 적용도 맡는다 — 액티비티·서비스·알림
     * 전부에 들어가고, 기기 설정 > 앱 > 언어에서 바꾼 값과도 같은 값이다. 그 아래는 앱이 직접
     * 저장하고 각 컴포넌트의 Context에 입힌다([wrap]).
     */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
    val systemHandlesLanguage: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun current(context: Context): AppLanguage =
        if (systemHandlesLanguage) {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            AppLanguage.fromTag(if (locales.isEmpty) null else locales[0].toLanguageTag())
        } else {
            AppLanguage.fromTag(prefs(context).getString(KEY_TAG, null))
        }

    /**
     * 언어를 바꾸고, 실제로 바뀌었으면 true. API 33+는 시스템이 액티비티를 새 언어로 다시
     * 만들고 떠 있는 서비스에도 새 설정을 보낸다. 그 아래는 저장한 뒤 [activity]를 직접 다시
     * 만든다 — 이미 떠 있는 서비스는 붙을 때 입은 언어를 계속 쓰므로, 다시 띄우는 건 부른 쪽 몫이다.
     */
    fun set(activity: Activity, language: AppLanguage): Boolean {
        if (language == current(activity)) return false
        if (systemHandlesLanguage) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                language.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
        } else {
            // 다시 만들어진 화면의 attachBaseContext가 곧바로 읽으므로 비동기 apply가 아니라 commit.
            // 태그가 null(기기 언어)이면 putString이 키를 지운다.
            prefs(activity).edit(commit = true) { putString(KEY_TAG, language.tag) }
            activity.recreate()
        }
        return true
    }

    /**
     * 액티비티·서비스의 attachBaseContext에서 부른다. API 33+이거나 언어를 고른 적이 없으면
     * [base]를 그대로 돌려준다.
     */
    fun wrap(base: Context): Context {
        if (systemHandlesLanguage) return base
        val tag = prefs(base).getString(KEY_TAG, null) ?: return base
        // 바꿀 값만 담은 Configuration이다 — 글꼴 크기·화면 방향 같은 나머지는 base 것을 그대로 쓴다.
        val override = Configuration().apply { setLocales(LocaleList.forLanguageTags(tag)) }
        return base.createConfigurationContext(override)
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
