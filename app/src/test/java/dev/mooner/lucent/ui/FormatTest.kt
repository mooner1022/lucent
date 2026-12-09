package dev.mooner.lucent.ui

import dev.mooner.lucent.ui.common.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {

    private val now = 1_763_600_000_000L

    @Test fun `지난 때는 기기 언어와 상관없이 한국어로 짧게 적는다`() {
        assertEquals("방금", Format.ago(now - 30_000, now))
        assertEquals("5분 전", Format.ago(now - 5 * 60_000, now))
        assertEquals("3시간 전", Format.ago(now - 3 * 3_600_000, now))
        assertEquals("방금", Format.ago(now + 10_000, now)) // 시계가 어긋나 앞서 있어도
        val old = Format.ago(now - 3 * 86_400_000L, now)
        assertTrue(old, old.matches(Regex("\\d{1,2}월 \\d{1,2}일 .+")))
    }

    @Test fun `걸린 시간은 큰 단위 둘까지만 적는다`() {
        assertEquals("0초", Format.elapsed(0))
        assertEquals("12초", Format.elapsed(12))
        assertEquals("1분 13초", Format.elapsed(73))
        assertEquals("2분 0초", Format.elapsed(120))
        assertEquals("1시간 2분", Format.elapsed(3_725))
        assertEquals("0초", Format.elapsed(-5)) // 시계가 어긋나도 음수를 적지 않는다
    }
}
