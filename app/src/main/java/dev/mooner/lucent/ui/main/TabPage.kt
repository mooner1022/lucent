package dev.mooner.lucent.ui.main

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import dev.mooner.lucent.R
import dev.mooner.lucent.databinding.ViewTabPageBinding
import dev.mooner.lucent.ui.common.Motion

/**
 * 자리(맡은 일 · 메모 · 설정)의 공통 틀(`view_tab_page`, docs/design.md 6장). 자리는 [body]에 제 내용을, [slot]에 제 도구
 * 하나를 넣기만 하면 된다. 나머지는 여기서 정한다:
 *
 * - 큰 제목 위에 여유를 두고, 그 곁에 옅은 꽃을 놓는다(가만히 있고, 내용과 함께 굴러 올라간다).
 * - 내용이 올라가면 작은 제목이 든 띠가 위에 나타난다.
 * - 목록은 아래에 뜬 바 밑으로 지나간다. 마지막 줄이 바(와 바 위 자리)에 가리지 않게 아래를 비운다.
 */
class TabPage(inflater: LayoutInflater, title: CharSequence) {

    private val binding = ViewTabPageBinding.inflate(inflater)
    private val res = binding.root.resources
    private val headSpace = res.getDimensionPixelSize(R.dimen.tab_head_space)
    private val gap = res.getDimensionPixelSize(R.dimen.space_l)
    private val blossomRim = res.getDimensionPixelSize(R.dimen.space_s)
    private var barShown = false

    val root: View get() = binding.root

    /** 구르는 곳. 맨 아래에 닿았는지 볼 때 쓴다. */
    val scroll: ScrollView get() = binding.scroll

    /** 제목 아래의 내용 자리. */
    val body: LinearLayout get() = binding.body

    /** 바 위 자리: 그 화면의 도구 하나. 자식을 넣으면 그만큼 목록의 아래를 비운다. */
    val slot: FrameLayout get() = binding.slot

    /** 큰 제목(과 위에 나타나는 띠의 작은 제목). 갈래를 옮기면 그 이름으로 바꾼다. */
    var title: CharSequence
        get() = binding.title.text
        set(value) {
            binding.title.text = value
            binding.barTitle.text = value
        }

    /** 제목 곁의 작은 수(메모가 몇 장인지). null이면 숨긴다. */
    var count: CharSequence?
        get() = binding.count.text.takeIf { binding.count.isVisible }
        set(value) {
            binding.count.isVisible = value != null
            binding.count.text = value
        }

    private var top = 0
    private var bottom = 0

    init {
        this.title = title
        // 자리마다 같은 id의 뷰를 쓴다. 화면이 다시 만들어질 때 한 자리의 스크롤 위치가 다른 자리에 되살아나지 않게 한다.
        binding.scroll.isSaveEnabled = false
        // 꽃은 오른쪽 가장자리에 조금 걸친다. 위로는 상태 표시줄 바로 아래에서 시작한다(applyInsets).
        binding.blossom.translationX = res.getDimension(R.dimen.gutter)
        binding.scroll.setOnScrollChangeListener { _, _, y, _, _ -> showBar(y > headSpace / 2) }
        binding.slot.addOnLayoutChangeListener { _, _, t, _, b, _, oldT, _, oldB -> if (b - t != oldB - oldT) pad() }
    }

    /** 틀이 알려 준 여백에 맞춘다(TabPane.applyInsets를 그대로 넘기면 된다). */
    fun applyInsets(top: Int, bottom: Int, side: Int) {
        this.top = top
        this.bottom = bottom
        binding.titleRow.updatePadding(top = top + headSpace)
        // 꽃이 상태 표시줄의 시계·아이콘과 겹치지 않게 그 아래로 내린다. 그림 가장자리의 빈 테(blossomRim)만큼만 올려서
        // 잎의 끝이 막대 바로 아래에 온다. 자리의 높이는 제목 줄이 정한다(꽃은 자리를 밀지 않고 옮겨 그린다).
        binding.blossom.translationY = (top - blossomRim).toFloat()
        binding.head.updatePadding(left = side, right = side)
        binding.body.updatePadding(left = side, right = side)
        binding.barTitle.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = top }
        binding.barTitle.updatePadding(left = res.getDimensionPixelSize(R.dimen.gutter) + side)
        binding.slot.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = bottom }
        pad()
    }

    /** 맨 위로 돌아간다(갈래를 옮겼을 때). */
    fun toTop() = binding.scroll.scrollTo(0, 0)

    private fun pad() {
        val tool = if (binding.slot.childCount > 0 && binding.slot.isVisible) binding.slot.height else 0
        binding.scroll.updatePadding(bottom = bottom + tool + gap)
    }

    private fun showBar(show: Boolean) {
        if (show == barShown) return
        barShown = show
        binding.bar.animate().alpha(if (show) 1f else 0f).setDuration(Motion.QUICK).start()
    }
}
