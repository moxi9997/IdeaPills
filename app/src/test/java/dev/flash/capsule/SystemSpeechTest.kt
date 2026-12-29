package dev.flash.capsule

import org.junit.Assert.*
import org.junit.Test

class SystemSpeechTest {
    @Test fun acceptsMandarinTags() {
        listOf("zh-CN", "zh_cn", "zh-Hans-CN", "cmn-Hans-CN", "zh").forEach {
            assertTrue(SpeechPolicy.mandarin(listOf("en-US", it)))
        }
    }
    @Test fun requiresReportedSupport() {
        assertFalse(SpeechPolicy.mandarin(emptyList()))
        assertFalse(SpeechPolicy.mandarin(listOf("yue-HK", "en-US", "zh-HK")))
    }
    @Test fun rejectsIgnoredFile() {
        assertFalse(SpeechPolicy.accept(4096,44,"其他来源"))
        assertFalse(SpeechPolicy.accept(4096,4095,"不完整"))
    }
    @Test fun rejectsEmptyAudioOrText() {
        assertFalse(SpeechPolicy.accept(44,44,"其他来源"))
        assertFalse(SpeechPolicy.accept(4096,4096,"  "))
    }
    @Test fun acceptsCompleteResult() {
        assertTrue(SpeechPolicy.accept(4096,4096,"记得买牛奶"))
    }
}
