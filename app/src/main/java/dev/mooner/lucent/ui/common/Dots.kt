package dev.mooner.lucent.ui.common

import android.graphics.drawable.LayerDrawable
import android.view.View
import androidx.annotation.ColorRes
import dev.mooner.lucent.R

/**
 * 단추와 바의 칸에 찍는 작은 점(`bg_badge`, `bg_badge_raised`: 바탕색 테를 두른 원). 뜻은 색이 말한다: 호박색은 내가 정할
 * 것이 있다, 붓꽃색은 루시아가 하는 중이다. 점은 늘 원이다(docs/design.md 3장).
 */
object Dots {
    /** 점의 안쪽 원을 칠한다. 테는 그 점이 놓인 면의 색 그대로다. */
    fun tint(dot: View, @ColorRes color: Int) {
        val layers = dot.background?.mutate() as? LayerDrawable ?: return
        layers.findDrawableByLayerId(R.id.dot)?.setTint(dot.context.getColor(color))
    }
}
