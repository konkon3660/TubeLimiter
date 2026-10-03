package com.tubelimiter.app.locale

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 저장된 태그나 시스템이 돌려준 앱별 언어가 설정 화면의 어느 칩으로 읽히는지. 여기서 어긋나면
 * 언어는 바뀌었는데 화면엔 다른 칩이 켜져 있거나, 기기 설정에서 고른 언어가 "기기 언어"로 보인다.
 */
class AppLanguageTest {

    @Test
    fun `no tag means following the device`() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("  "))
    }

    @Test
    fun `own tags read back as themselves`() {
        AppLanguage.entries.filter { it.tag != null }.forEach {
            assertEquals(it, AppLanguage.fromTag(it.tag))
        }
    }

    @Test
    fun `region is ignored`() {
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en_GB"))
        assertEquals(AppLanguage.KOREAN, AppLanguage.fromTag("ko-KR"))
        assertEquals(AppLanguage.KOREAN, AppLanguage.fromTag("KO"))
    }

    @Test
    fun `a language with no resources falls back to the device`() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("ja"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("fr-FR"))
    }
}
