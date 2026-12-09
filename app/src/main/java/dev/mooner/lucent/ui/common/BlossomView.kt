package dev.mooner.lucent.ui.common

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.graphics.withRotation
import dev.mooner.lucent.R
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 다섯 잎 꽃(`ic_blossom`과 같은 모양). 루시아가 답을 쓰거나 일하는 중임을 보이는, 대화 끝 "지금 하는 중" 줄의 표시다.
 * 잎이 한 장씩 차례로 밝아졌다 옅어지며 꽃을 한 바퀴 돈다(자리와 크기는 그대로다). 화면에서 오래 이어지는 움직임은 이것 하나다.
 * 화면에 보이는 동안에만 돌고, 움직임 줄이기가 켜져 있으면 다 밝은 꽃으로 가만히 있다. 크기는 놓는 쪽이 정한다(정하지 않으면 icon_m).
 */
class BlossomView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /**
     * 꽃잎 다섯 장(`ic_petal`). 한 장을 꽃의 가운데를 축으로 72°씩 돌려 그린다. 장마다 따로 둔다: 벡터 그림의 진하기는 화면을
     * 그릴 때 한꺼번에 반영되는 기기가 있어(Android 10 전), 한 장을 진하기만 바꿔 여러 번 그리면 모두 같아진다.
     */
    private val petals = List(COUNT) {
        AppCompatResources.getDrawable(context, R.drawable.ic_petal)!!.mutate().also { d ->
            DrawableCompat.setTint(d, context.getColor(R.color.accent))
        }
    }
    private var t = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = CYCLE_MS
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedFraction; invalidate() }
    }
    private val animates = Motion.enabled(context)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = resources.getDimensionPixelSize(R.dimen.icon_m)
        setMeasuredDimension(resolveSize(size, widthMeasureSpec), resolveSize(size, heightMeasureSpec))
    }

    /** 꽃의 그림판(24 × 24) 안에서 맨 위 잎이 놓이는 자리에 꽃잎 그림을 맞춘다. */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val unit = min(w, h) / VIEWPORT
        val left = (w - unit * VIEWPORT) / 2f
        val top = (h - unit * VIEWPORT) / 2f
        for (petal in petals) {
            petal.setBounds(
                (left + PETAL_LEFT * unit).roundToInt(),
                (top + PETAL_TOP * unit).roundToInt(),
                (left + PETAL_RIGHT * unit).roundToInt(),
                (top + PETAL_BOTTOM * unit).roundToInt(),
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        petals.forEachIndexed { i, petal ->
            val glow = if (animates) glow((t - i * STAGGER + 1f) % 1f) else 1f
            petal.alpha = (255 * glow).roundToInt()
            canvas.withRotation(i * TURN, cx, cy) { petal.draw(this) }
        }
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    /** 화면에 보이는 동안에만 돈다(앱이 뒤로 가면 멈춘다). */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible && animates) {
            if (!animator.isStarted) animator.start()
        } else {
            animator.cancel()
        }
    }

    private companion object {
        const val COUNT = 5
        const val TURN = 360f / COUNT
        const val CYCLE_MS = 1500L
        /** 장마다 늦게 시작하는 몫(150ms / 1500ms). */
        const val STAGGER = 150f / 1500f
        /** 옅을 때의 진하기. 밝을 때는 다 칠한다. */
        const val DIM = 0.22f
        /** 돌림의 이 몫까지 밝아지고([RISE]), 이 몫까지 다시 옅어진 뒤([REST]) 나머지 동안은 옅은 채로 쉰다. */
        const val RISE = 0.2f
        const val REST = 0.6f

        /** 꽃의 그림판과, 그 안에서 `ic_petal`의 그림판이 차지하는 자리(ic_petal.xml의 옮김 값과 같다). */
        const val VIEWPORT = 24f
        const val PETAL_LEFT = 8.25f
        const val PETAL_TOP = 2.625f
        const val PETAL_RIGHT = 15.75f
        const val PETAL_BOTTOM = 11.375f

        fun glow(phase: Float): Float = when {
            phase < RISE -> DIM + (1f - DIM) * Motion.move.getInterpolation(phase / RISE)
            phase < REST -> 1f - (1f - DIM) * Motion.move.getInterpolation((phase - RISE) / (REST - RISE))
            else -> DIM
        }
    }
}
