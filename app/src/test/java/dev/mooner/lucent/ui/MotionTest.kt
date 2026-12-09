package dev.mooner.lucent.ui

import androidx.test.core.app.ApplicationProvider
import dev.mooner.lucent.R
import dev.mooner.lucent.ui.common.Motion
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** XML로 적는 전환(`res/anim`)이 쓰는 길이는 [Motion]의 값과 같아야 한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MotionTest {

    @Test
    fun xmlDurationsFollowMotion() {
        val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources
        assertEquals(Motion.QUICK, resources.getInteger(R.integer.motion_quick).toLong())
        assertEquals(Motion.STANDARD, resources.getInteger(R.integer.motion_base).toLong())
    }
}
