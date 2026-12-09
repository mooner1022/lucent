package dev.mooner.lucent.ui.main

import android.content.Context
import android.transition.TransitionManager
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import dev.mooner.lucent.R
import dev.mooner.lucent.ui.common.Dots
import dev.mooner.lucent.ui.common.Haptics
import dev.mooner.lucent.ui.common.Motion

/**
 * 길: 뜬 바(docs/design.md 6장). 한 부품이 세 모양으로 쓰인다.
 *
 * - [Shape.BAR] 아래 가운데에 가로로 뜬 바. 아이콘이 먼저이고 이름은 고른 칸에만 붙는다.
 * - [Shape.RAIL] 넓은 화면의 왼쪽 세로 바. 아이콘 아래에 이름이 늘 있다. 맨 위에 "지금"을 둘 수 있다([setLead]).
 * - [Shape.SECTIONS] 바 위 자리의 갈래 바. 작고, 고른 칸은 붓꽃색이 아니라 잉크의 면이다(두 바가 색으로 다투지 않게).
 *
 * 칸을 고르면 가벼운 햅틱을 주고 [onSelect]를 부른다. 고른 칸을 다시 눌러도 부른다(맨 위로 올리는 데 쓴다).
 */
class NavBar @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {

    enum class Shape { BAR, RAIL, SECTIONS }

    data class Item(val id: String, @DrawableRes val icon: Int, @StringRes val label: Int)

    var shape: Shape = Shape.BAR
        set(value) {
            if (field == value) return
            field = value
            rebuild()
        }

    /** 칸을 눌렀다. 이미 고른 칸이면 `again`이 true다. */
    var onSelect: ((id: String, again: Boolean) -> Unit)? = null

    var selected: String? = null
        private set

    private var items: List<Item> = emptyList()
    private val cells = LinkedHashMap<String, Cell>()
    private val dots = HashSet<String>()
    private var lead: Lead? = null
    private var leadCell: Cell? = null

    private class Cell(val root: FrameLayout, val row: LinearLayout, val icon: ImageView, val label: TextView, val dot: View)
    private class Lead(val icon: Int, val label: Int, val onClick: () -> Boolean, var on: Boolean = false, var dot: Int? = null, var shown: Boolean = true)

    init {
        setBackgroundResource(R.drawable.bg_bar)
        elevation = resources.getDimension(R.dimen.elevation_bar)
        clipToPadding = false
        val pad = px(R.dimen.space_xs)
        setPadding(pad, pad, pad, pad)
    }

    /** 바의 칸들. 데몬에 없는 기능의 자리는 넣지 않는다. */
    fun setItems(items: List<Item>) {
        if (this.items == items) return
        this.items = items
        rebuild()
    }

    /** 고른 칸을 바꾼다. [animate]이면 고른 칸이 넓어지며 이름이 나온다. */
    fun select(id: String, animate: Boolean = true) {
        if (selected == id) return
        selected = id
        if (animate && isLaidOut && Motion.enabled(context)) TransitionManager.beginDelayedTransition(this, Motion.reflow())
        cells.forEach { (key, cell) -> mark(cell, key == id) }
    }

    /** 칸의 점: 그 자리에 내가 정할 것이 있다(호박색). 그 자리에 가 있는 동안에는 감춘다. */
    fun setDot(id: String, show: Boolean) {
        if (show) dots.add(id) else dots.remove(id)
        cells[id]?.let { it.dot.isVisible = show && selected != id }
    }

    /**
     * 세로 바의 맨 위에 놓는 "지금"([Shape.RAIL]에서만 보인다). 자리가 아니라 옆 판을 여닫는 단추라서 고른 표시는
     * 잉크의 면이다. [onClick]은 누름으로 무언가가 정해졌는지를 돌려준다: 판을 펴고 접었으면 참이고(손끝에 답한다),
     * 시트를 열기만 했으면 거짓이다.
     */
    fun setLead(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Boolean) {
        lead = Lead(icon, label, onClick)
        rebuild()
    }

    /** "지금"을 보일지. 맡은 일을 모르는 데몬이면 감춘다. */
    fun setLeadShown(shown: Boolean) {
        val lead = lead ?: return
        if (lead.shown == shown) return
        lead.shown = shown
        leadCell?.root?.isVisible = shown
    }

    /** "지금"의 상태: 옆 판이 열려 있는지([on])와 점의 색([dot], 없으면 null). */
    fun showLead(on: Boolean, dot: Int?) {
        val lead = lead ?: return
        lead.on = on
        lead.dot = dot
        leadCell?.let { cell ->
            cell.root.isSelected = on
            cell.dot.isVisible = dot != null
            if (dot != null) Dots.tint(cell.dot, dot)
        }
    }

    private fun rebuild() {
        removeAllViews()
        cells.clear()
        leadCell = null
        orientation = if (shape == Shape.RAIL) VERTICAL else HORIZONTAL
        val gap = px(R.dimen.space_xs)
        if (shape == Shape.RAIL) lead?.let { lead ->
            val cell = cell(lead.icon, lead.label, ink = true)
            cell.root.setOnClickListener { if (lead.onClick()) Haptics.tick(it) }
            cell.label.isVisible = true
            addView(cell.root, LayoutParams(px(R.dimen.rail_item_width), px(R.dimen.rail_item_height)).apply { bottomMargin = px(R.dimen.space_m) })
            cell.root.isVisible = lead.shown
            leadCell = cell
            showLead(lead.on, lead.dot)
        }
        items.forEachIndexed { index, item ->
            val cell = cell(item.icon, item.label, ink = shape == Shape.SECTIONS)
            cell.root.setOnClickListener {
                val again = selected == item.id
                if (!again) Haptics.tick(it)
                onSelect?.invoke(item.id, again)
            }
            val params = when (shape) {
                Shape.RAIL -> LayoutParams(px(R.dimen.rail_item_width), px(R.dimen.rail_item_height)).apply { if (index > 0) topMargin = gap }
                Shape.BAR -> LayoutParams(LayoutParams.WRAP_CONTENT, px(R.dimen.bar_item_height)).apply { if (index > 0) marginStart = gap }
                Shape.SECTIONS -> LayoutParams(LayoutParams.WRAP_CONTENT, px(R.dimen.section_item_height)).apply { if (index > 0) marginStart = gap }
            }
            addView(cell.root, params)
            cells[item.id] = cell
            mark(cell, item.id == selected)
            cell.dot.isVisible = item.id in dots && item.id != selected
        }
    }

    private fun cell(@DrawableRes icon: Int, @StringRes label: Int, ink: Boolean): Cell {
        val rail = shape == Shape.RAIL
        val small = shape == Shape.SECTIONS
        val root = FrameLayout(context).apply {
            setBackgroundResource(if (ink) R.drawable.bg_bar_item_ink else R.drawable.bg_bar_item)
            contentDescription = context.getString(label)
            isClickable = true
            isFocusable = true
            minimumWidth = px(if (small) R.dimen.section_item_min_width else R.dimen.bar_item_min_width)
            ViewCompat.setTooltipText(this, context.getString(label))
        }
        val tint = ContextCompat.getColorStateList(context, if (ink) R.color.bar_item_ink else R.color.bar_item)
        val image = ImageView(context).apply {
            setImageResource(icon)
            imageTintList = tint
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val text = TextView(context).apply {
            TextViewCompat.setTextAppearance(this, if (rail) R.style.Text_Caption else R.style.Text_Label)
            typeface = resources.getFont(if (rail) R.font.wantedsans_medium else R.font.wantedsans_bold)
            if (rail) setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.rail_label))
            setTextColor(tint)
            setText(label)
            maxLines = 1
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val iconSize = px(if (small) R.dimen.icon_m else R.dimen.bar_icon)
        val row = LinearLayout(context).apply {
            orientation = if (rail) VERTICAL else HORIZONTAL
            gravity = Gravity.CENTER
            val side = if (rail) 0 else px(if (small) R.dimen.space_m else R.dimen.space_l)
            setPadding(side, 0, side, 0)
            addView(image, LayoutParams(iconSize, iconSize))
            addView(text, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                if (rail) topMargin = px(R.dimen.space_xs) / 2 else marginStart = px(R.dimen.space_s)
            })
        }
        root.addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        val badge = px(R.dimen.badge)
        val dot = View(context).apply {
            setBackgroundResource(R.drawable.bg_badge_raised)
            isVisible = false
        }
        root.addView(dot, FrameLayout.LayoutParams(badge, badge, Gravity.TOP or Gravity.END).apply {
            topMargin = px(R.dimen.space_s)
            marginEnd = px(if (rail) R.dimen.space_m else R.dimen.space_s)
        })
        return Cell(root, row, image, text, dot)
    }

    /** 고른 칸: 면이 깔리고, 가로 바에서는 이름이 나온다. 점은 그 자리에 가 있으면 감춘다. */
    private fun mark(cell: Cell, on: Boolean) {
        cell.root.isSelected = on
        if (shape != Shape.RAIL) cell.label.isVisible = on
        val id = cells.entries.firstOrNull { it.value === cell }?.key
        if (id != null) cell.dot.isVisible = id in dots && !on
    }

    private fun px(id: Int) = resources.getDimensionPixelSize(id)
}
