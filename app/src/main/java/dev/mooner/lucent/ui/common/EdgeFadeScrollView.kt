package dev.mooner.lucent.ui.common

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.widget.ScrollView
import dev.mooner.lucent.R
import kotlin.math.max

/**
 * 위아래 끝에서 내용이 스러지는 본문(설정·연결·맡은 일·대화방 화면, docs/design.md 6장).
 *
 * 본문은 머리말 뒤까지 이어지고 위 여백이 머리말의 높이다. 머리말이 종이색이라 그 아랫선이 눈에 보이지 않으므로, 굴러 들어가는
 * 줄이 거기서 뚝 끊기지 않고 옅어지게 한다. 아래 끝(내비게이션 막대 위)도 같다. 더 굴릴 것이 없는 쪽은 스러지지 않는다.
 * 대화 목록의 [EdgeFadeRecyclerView]와 같은 붓([EdgeFade])을 쓴다.
 */
class EdgeFadeScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ScrollView(context, attrs) {

    private val fade = resources.getDimensionPixelSize(R.dimen.edge_fade)
    private val edges = EdgeFade()

    /** 맨 위에 있으면 0, 머리말 밑으로 들어간 만큼 짙어진다. */
    private fun topStrength(): Float = (scrollY.toFloat() / fade).coerceIn(0f, 1f)

    /** 끝까지 내렸으면 0, 아래로 남은 만큼 짙어진다. */
    private fun bottomStrength(): Float {
        val child = getChildAt(0) ?: return 0f
        val furthest = max(0, child.bottom + paddingBottom - height)
        return ((furthest - scrollY).toFloat() / fade).coerceIn(0f, 1f)
    }

    /** 그리는 자리는 굴린 만큼 밀려 있다: 보이는 위 끝이 `scrollY`다. */
    override fun dispatchDraw(canvas: Canvas) {
        val topLength = fade * topStrength()
        val bottomLength = fade * bottomStrength()
        if (topLength < 1f && bottomLength < 1f) return super.dispatchDraw(canvas)

        val top = scrollY.toFloat()
        val saved = canvas.saveLayer(0f, top, width.toFloat(), top + height, null)
        super.dispatchDraw(canvas)
        if (topLength >= 1f) edges.top(canvas, top + paddingTop, topLength, width.toFloat())
        if (bottomLength >= 1f) edges.bottom(canvas, top + height, bottomLength, width.toFloat())
        canvas.restoreToCount(saved)
    }
}
