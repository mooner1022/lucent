package dev.mooner.lucent.ui.common

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.widget.LinearLayout
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import dev.mooner.lucent.R
import dev.mooner.lucent.databinding.ItemSettingRowBinding

/**
 * 묶음 면([Sections]) 안의 줄(docs/design.md 8장 "줄"). 줄의 모양은 하나다:
 *
 *     아이콘 · 이름 ················ 지금 값 · (화살표 | 스위치)
 *              안내 한 줄(있을 때만)
 *
 * - **아이콘**은 그 줄의 기능을 대표한다. 한 묶음 안에서는 모든 줄에 두거나 모두 두지 않는다(이름의 시작이 어긋나지 않게).
 * - **지금 값**([value])이 줄에서 가장 중요한 정보다. 이름과 같은 줄의 끝에 놓고, 길어서 다 들어가지 않으면 이름 아래로 내린다.
 * - **안내**([note])는 값이 아닌 글이다: 켜면 생기는 일(무엇을 기록하는지, 누가 대신 보내는지)과 지금 해야 할 일(권한이 필요하다)만
 *   적는다. 이름을 풀어 말하는 설명은 적지 않는다.
 * - 누르면 다른 화면·시트가 열리는 줄에만 화살표를 둔다. 바로 일어나는 일(다시 불러오기, 지우기)에는 두지 않는다.
 * - 색은 잉크다. 손봐야 하는 값만 주의의 색(`attn`)으로, 되돌릴 수 없는 일(연결 해제)의 이름과 아이콘만 `danger`로 쓴다.
 * - 줄 사이의 선은 글이 시작하는 곳부터 긋는다(아이콘 밑으로는 지나가지 않는다).
 */
object Rows {

    /**
     * 줄 하나를 더한다. [onClick]이 없으면 눌리지 않는다. [attention]이면 지금 값(값이 없거나 아래로 내려갔으면 안내)을 주의의
     * 색으로 쓴다. [danger]면 이름과 아이콘이 위험의 색이다.
     */
    fun add(
        rows: LinearLayout,
        title: CharSequence,
        @DrawableRes icon: Int? = null,
        value: String = "",
        note: String = "",
        chevron: Boolean = false,
        attention: Boolean = false,
        danger: Boolean = false,
        onClick: (() -> Unit)? = null,
    ): ItemSettingRowBinding {
        val b = inflate(rows, title, icon)
        val trails = place(b, value, note)
        b.rowChevron.isVisible = chevron && onClick != null
        if (onClick != null) b.root.setOnClickListener { onClick() } else still(b)
        if (attention) (if (trails) b.rowValue else b.rowNote).setTextColor(rows.context.getColor(R.color.attn))
        if (danger) ink(b, R.color.danger)
        return b
    }

    /**
     * 스위치 줄. 줄을 눌러도 스위치가 바뀐다. [onRowClick]이 있으면 줄을 누를 때 스위치 대신 그것을 한다(권한 묻기).
     * [enabled]가 아니면 흐리게 두고 누를 수 없다. [attention]이면 안내(지금 해야 할 일)를 주의의 색으로 쓴다.
     */
    fun switch(
        rows: LinearLayout,
        title: CharSequence,
        @DrawableRes icon: Int? = null,
        note: String = "",
        checked: Boolean,
        enabled: Boolean = true,
        onRowClick: (() -> Unit)? = null,
        attention: Boolean = false,
        onChange: (Boolean) -> Unit,
    ): ItemSettingRowBinding {
        val b = inflate(rows, title, icon)
        place(b, "", note)
        b.rowSwitch.isVisible = true
        b.rowSwitch.isChecked = checked
        b.rowSwitch.isEnabled = enabled
        b.rowSwitch.setOnCheckedChangeListener { view, isChecked ->
            // 화면에 놓인 뒤의 바뀜에만 답한다(줄을 지으며 값을 넣을 때는 조용하다).
            if (view.isLaidOut) Haptics.toggle(view, isChecked)
            onChange(isChecked)
        }
        if (attention) b.rowNote.setTextColor(rows.context.getColor(R.color.attn))
        if (enabled) {
            b.root.setOnClickListener { onRowClick?.invoke() ?: b.rowSwitch.toggle() }
        } else {
            still(b)
            ink(b, R.color.text_3)
        }
        return b
    }

    private fun inflate(rows: LinearLayout, title: CharSequence, icon: Int?): ItemSettingRowBinding {
        val res = rows.resources
        // 선은 이 줄의 글이 시작하는 곳부터: 줄의 여백(+ 아이콘과 그 뒤의 사이).
        val textStart = res.getDimensionPixelSize(R.dimen.row_pad) +
            if (icon != null) res.getDimensionPixelSize(R.dimen.row_icon) + res.getDimensionPixelSize(R.dimen.space_m) else 0
        Sections.divider(rows, textStart)
        val b = ItemSettingRowBinding.inflate(LayoutInflater.from(rows.context), rows, true)
        b.rowTitle.text = title
        if (icon != null) {
            b.rowIcon.setImageResource(icon)
            b.rowIcon.isVisible = true
        }
        return b
    }

    /**
     * 지금 값은 줄 끝에, 다 들어가지 않으면 이름 아래에(안내가 있으면 그 앞 줄에) 놓는다. 줄 끝에 놓았으면 true.
     */
    private fun place(b: ItemSettingRowBinding, value: String, note: String): Boolean {
        val trails = value.isNotEmpty() && '\n' !in value &&
            b.rowValue.paint.measureText(value) <= b.root.resources.getDimension(R.dimen.row_value_max)
        b.rowValue.text = if (trails) value else ""
        b.rowValue.isVisible = trails
        val below = listOf(if (trails) "" else value, note).filter { it.isNotEmpty() }.joinToString("\n")
        b.rowNote.text = below
        b.rowNote.isVisible = below.isNotEmpty()
        return trails
    }

    /** 이름과 아이콘의 잉크를 바꾼다(위험한 일, 바꿀 수 없는 줄). */
    private fun ink(b: ItemSettingRowBinding, @ColorRes color: Int) {
        val ink = b.root.context.getColor(color)
        b.rowTitle.setTextColor(ink)
        b.rowIcon.imageTintList = ColorStateList.valueOf(ink)
    }

    private fun still(b: ItemSettingRowBinding) {
        b.root.isClickable = false
        b.root.background = null
    }
}
