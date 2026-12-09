package dev.mooner.lucent.ui.common

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.annotation.Px
import androidx.core.view.isEmpty
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import dev.mooner.lucent.R
import dev.mooner.lucent.databinding.ViewSectionBinding

/**
 * 묶음으로 짠 화면의 틀(바탕 → 묶음 이름 → 묶음 면 → 줄, 두 겹): 묶음과, 줄 사이의 가는 선. 설정 화면과 같은 모양이다.
 * 묶음 면은 테두리 없이 채운 면 하나(`bg_group`)이고, 이름은 그 위의 작은 글자다.
 */
object Sections {

    /**
     * 묶음 하나를 [parent]에 더하고, 줄을 넣을 면을 돌려준다. [hint]는 이름 아래의 안내 한 줄이다(결과와 주의만).
     * [parent]의 첫 묶음은 위 여백 없이 시작한다(큰 제목 바로 아래). 묶음 사이의 여백은 둘째부터다.
     */
    fun add(parent: LinearLayout, title: Int, hint: Int? = null): LinearLayout {
        val b = ViewSectionBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        b.sectionTitle.setText(title)
        if (hint != null) {
            b.sectionHint.setText(hint)
            b.sectionHint.isVisible = true
        }
        // 줄을 누를 때의 물결이 면의 둥근 모서리 밖으로 나가지 않게 한다.
        b.sectionRows.clipToOutline = true
        if (parent.isEmpty()) b.root.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
        parent.addView(b.root)
        return b.sectionRows
    }

    /**
     * 줄과 줄 사이의 가는 선. 면을 나누는 대신 선으로 나눈다. 묶음의 첫 줄 앞에는 긋지 않는다.
     *
     * 선은 아래 줄의 글이 시작하는 곳부터 면의 끝까지 긋는다. [inset]은 면의 시작 가장자리에서 그곳까지의 거리이고,
     * 주지 않으면 아이콘이 없는 줄의 글 자리(`row_pad`)다.
     */
    fun divider(rows: LinearLayout, @Px inset: Int? = null) {
        if (rows.isEmpty()) return
        val context = rows.context
        val res = context.resources
        val line = View(context).apply {
            setBackgroundColor(context.getColor(R.color.line))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        rows.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, res.getDimensionPixelSize(R.dimen.stroke)).apply {
            marginStart = inset ?: res.getDimensionPixelSize(R.dimen.row_pad)
        })
    }
}
