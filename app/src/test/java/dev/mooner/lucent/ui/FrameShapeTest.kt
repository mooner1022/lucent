package dev.mooner.lucent.ui

import dev.mooner.lucent.ui.main.FrameShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameShapeTest {

    private fun of(width: Int) = FrameShape.of(width, railFrom = 680, dockFrom = 840)

    @Test
    fun `좁으면 아래의 바다`() {
        assertEquals(FrameShape.BAR, of(360))
        assertEquals(FrameShape.BAR, of(679))
        assertFalse(of(679).rail)
    }

    @Test
    fun `펼친 폴더블의 폭에서는 세로 바만 서고 판은 나란히 두지 않는다`() {
        assertEquals(FrameShape.RAIL, of(680))
        assertEquals(FrameShape.RAIL, of(768))
        assertEquals(FrameShape.RAIL, of(839))
        assertTrue(of(768).rail)
    }

    @Test
    fun `아주 넓으면 판을 대화 옆에 둔다`() {
        assertEquals(FrameShape.DOCK, of(840))
        assertEquals(FrameShape.DOCK, of(1280))
        assertTrue(of(840).rail)
    }
}
