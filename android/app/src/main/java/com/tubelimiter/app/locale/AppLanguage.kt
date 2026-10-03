package com.tubelimiter.app.locale

/**
 * 앱 화면 언어. 기기 언어와 따로 고를 수 있게 둔다 — 기기는 영어인데 앱은 한국어로 쓰고 싶은
 * 경우처럼. 서버에 올리지 않는 이 기기만의 표시 설정이다(통계 기간 선택과 같은 부류).
 *
 * 고를 수 있는 언어는 리소스가 있는 것뿐이다: 기본 `values`가 한국어, `values-en`이 영어.
 * 언어를 늘리려면 `values-xx`, 여기 항목, `res/xml/locales_config.xml` 셋을 같이 늘린다.
 */
enum class AppLanguage(val tag: String?) {
    /** 기기 언어를 따른다 — 고른 적이 없을 때의 상태. */
    SYSTEM(null),
    KOREAN("ko"),
    ENGLISH("en"),
    ;

    companion object {
        /**
         * 저장된 태그(또는 시스템이 돌려준 앱별 언어)를 항목으로 되돌린다. 지역은 버리고 언어로만
         * 맞춘다 — 기기 설정에서 고르면 `en-US`처럼 지역이 붙어 올 수 있다. 목록에 없는 언어는
         * 이 앱에 그 리소스가 없으니 [SYSTEM]으로 본다.
         */
        fun fromTag(tag: String?): AppLanguage {
            val language = tag?.substringBefore('-')?.substringBefore('_')?.trim()?.lowercase()
            if (language.isNullOrEmpty()) return SYSTEM
            return entries.firstOrNull { it.tag == language } ?: SYSTEM
        }
    }
}
