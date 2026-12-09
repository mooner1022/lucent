package dev.mooner.lucent.ui.notes

import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.mooner.lucent.LucentHub
import dev.mooner.lucent.R
import dev.mooner.lucent.data.Face
import dev.mooner.lucent.data.Note
import dev.mooner.lucent.databinding.ItemMemoBinding
import dev.mooner.lucent.databinding.ViewNoteAddBinding
import dev.mooner.lucent.databinding.ViewNotesBinding
import dev.mooner.lucent.protocol.Notes
import dev.mooner.lucent.ui.common.Haptics
import dev.mooner.lucent.ui.common.Markdown
import dev.mooner.lucent.ui.common.Peeks
import dev.mooner.lucent.ui.main.TabPage
import dev.mooner.lucent.ui.main.TabPane
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 메모의 자리(사양 6.8, 12.7): 붙여 둔 스티커 메모를 종이처럼 쌓아 보인다. 데몬과 맞추는 일은 `hub.notes`([NotesStore])가
 * 하고, 여기는 그 목록을 그리고 종이를 눌렀을 때 고치는 시트([NoteSheet])를 연다.
 *
 * - 종이는 두 줄(자리가 `wide_min_width`보다 넓으면 세 줄)로 쌓는다. 목록의 차례(가장 최근에 바뀐 것이 앞)대로, 다음 종이를
 *   그때 가장 짧은 줄에 놓는다. 그래서 새로 바뀐 것이 어느 줄에서든 위에 온다. 많아야 40장이라 한꺼번에 그린다.
 * - 종이의 글은 마크다운으로 그린다([Markdown.renderOn]: 굵게, 목록, 코드, 링크. 표는 가르지 않는다). 고치는 시트에서는
 *   쓴 글 그대로다.
 * - 종이의 색은 메모의 내용이다(`note_*`). 루시아가 붙인 메모에만 얼굴과 "Lucia가 붙임"이 붙는다. 때는 적지 않는다
 *   (앱은 `updated_at`의 뜻을 읽지 않는다).
 * - 바 위 자리의 도구는 "새 메모" 하나다. 40장이 찼으면 잠잠한 면으로 바뀌고, 누르면 안내만 한다.
 * - 보이는 동안에만 목록을 지켜본다([onShown]~[onHidden]). 뒤로 가기는 쓰지 않는다(시트는 창이라 스스로 닫힌다).
 */
class NotesPane(private val activity: AppCompatActivity, private val hub: LucentHub) : TabPane {

    private val page = TabPage(activity.layoutInflater, activity.getString(R.string.notes_title))
    private val board = ViewNotesBinding.inflate(activity.layoutInflater, page.body, true)
    private val add = ViewNoteAddBinding.inflate(activity.layoutInflater, page.slot, true)
    private val sheet = NoteSheet(activity, hub)

    /** 종이의 글은 마크다운으로 그린다(커스텀 이모지는 그리지 않는다: 메모는 대화가 아니다). */
    private val markdown = Markdown(activity, paper = true)

    private val gap = activity.resources.getDimensionPixelSize(R.dimen.note_gap)
    private val wideMin = activity.resources.getDimensionPixelSize(R.dimen.wide_min_width)

    /** 지금 쌓아 둔 모습. 같은 것을 다시 쌓지 않는다. */
    private var drawn: Drawn? = null
    private var watching: Job? = null
    private var renderPosted = false
    private var addFull: Boolean? = null

    /** 쌓은 모습을 정하는 것 모두: 메모들, 줄 수와 폭, 루시아의 얼굴과 이름. */
    private data class Drawn(val notes: List<Note>, val lanes: Int, val width: Int, val face: Face?, val name: String)

    override val view: View get() = page.root

    init {
        add.root.setOnClickListener(::addNote)
        // 폭이 바뀌면(화면 돌리기, 창 나누기, 옆 여백) 줄 수와 종이의 폭이 달라지고, 높이가 바뀌면 빈 화면의 글이 놓일 자리가
        // 달라진다. 배치 도중이므로 여기서 바로 고치지 않고 다음 차례에 한다.
        board.root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) renderSoon()
        }
        val resized = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) renderSoon()
        }
        page.scroll.addOnLayoutChangeListener(resized)
        page.slot.addOnLayoutChangeListener(resized)
    }

    override fun onShown() {
        if (watching != null) return
        watching = activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { hub.notes.notes.collect { render() } }
                // 루시아가 붙인 메모의 얼굴과 이름.
                launch { hub.profile.face.collect { render() } }
                launch { hub.profile.name.collect { render() } }
            }
        }
    }

    override fun onHidden() {
        watching?.cancel()
        watching = null
    }

    override fun applyInsets(top: Int, bottom: Int, side: Int) {
        page.applyInsets(top, bottom, side)
        renderSoon()
    }

    // ------------------------------------------------------------------ 그리기

    private fun renderSoon() {
        if (renderPosted) return
        renderPosted = true
        page.root.post {
            renderPosted = false
            if (watching != null) render()
        }
    }

    private fun render() {
        val notes = hub.notes.notes.value
        page.count = notes.size.takeIf { it > 0 }?.toString()
        showAdd(full = hub.notes.full)
        board.empty.isVisible = notes.isEmpty()
        if (notes.isEmpty()) {
            drawn = null
            board.lanes.removeAllViews()
            centerEmpty()
            return
        }

        val width = board.root.width - board.root.paddingLeft - board.root.paddingRight
        // 아직 놓이지 않았다. 폭이 정해지면 다시 온다.
        if (width <= 0) return
        val count = if (page.root.width >= wideMin) LANES_WIDE else LANES
        val name = NoteLook.luciaName(activity, hub)
        val next = Drawn(notes, count, width, hub.profile.face.value, name)
        if (next == drawn) return
        drawn = next

        board.lanes.removeAllViews()
        val lanes = List(count) { index ->
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = gap
                }
                board.lanes.addView(this)
            }
        }
        // 종이의 높이는 줄의 폭에서 재어 안다(글의 줄 수가 폭에 달렸다).
        val laneWidth = View.MeasureSpec.makeMeasureSpec((width - gap * (count - 1)) / count, View.MeasureSpec.EXACTLY)
        val anyHeight = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val heights = IntArray(count)
        for (note in notes) {
            // 가장 짧은 줄에 놓는다. 같으면 앞 줄이다.
            var lane = 0
            for (index in 1 until count) if (heights[index] < heights[lane]) lane = index
            val card = card(note, lanes[lane], name)
            card.measure(laneWidth, anyHeight)
            heights[lane] += card.measuredHeight + gap
            lanes[lane].addView(card)
        }
    }

    private fun card(note: Note, lane: ViewGroup, lucia: String): View {
        val card = ItemMemoBinding.inflate(activity.layoutInflater, lane, false)
        card.root.backgroundTintList = NoteLook.tint(activity, note.color)
        val shown = markdown.renderOn(card.text, note.text)
        card.by.isVisible = note.byLucia
        val by = if (note.byLucia) NoteLook.by(activity, lucia, R.string.notes_by, R.string.notes_by_final) else null
        if (by != null) {
            NoteLook.face(card.face, hub)
            card.byText.text = by
        }
        // 읽어 주는 프로그램에는 글의 앞머리(와 누가 붙였는지)만 알린다. 전부는 열어서 읽는다.
        val start = shown.toString().trim().replace(BREAKS, " ").take(DESCRIPTION_LENGTH)
        card.root.contentDescription = listOfNotNull(start, by).joinToString()
        card.root.setOnClickListener {
            // 누르는 사이 바뀌었을 수 있으므로 지금의 메모로 연다. 그사이 떼어졌으면 열 것이 없다.
            hub.notes.notes.value.firstOrNull { it.id == note.id }?.let(sheet::open)
        }
        return card.root
    }

    /**
     * "새 메모"의 모습. 더 붙일 수 없으면 붓꽃색 대신 잠잠한 면과 글이다. 종이 위에 떠 있으므로 비치게 하지 않는다.
     */
    private fun showAdd(full: Boolean) {
        if (addFull == full) return
        addFull = full
        val face = ContextCompat.getColor(activity, if (full) R.color.fill_3 else R.color.accent)
        val ink = ColorStateList.valueOf(ContextCompat.getColor(activity, if (full) R.color.text_3 else R.color.on_accent))
        add.root.backgroundTintList = ColorStateList.valueOf(face)
        add.icon.imageTintList = ink
        add.label.setTextColor(ink)
    }

    /** 빈 화면의 한 줄을 제목 아래에 남은 자리의 가운데에 둔다(아래에 뜬 바와 "새 메모"가 가리는 만큼은 뺀다). */
    private fun centerEmpty() {
        val room = (page.scroll.height - page.scroll.paddingBottom - page.body.top).coerceAtLeast(0)
        if (board.empty.minimumHeight != room) board.empty.minimumHeight = room
    }

    // ------------------------------------------------------------------ 새 메모

    private fun addNote(button: View) {
        if (hub.notes.full) {
            Haptics.reject(button)
            Peeks.show(activity, activity.getString(R.string.notes_full, Notes.MAX_NOTES))
            return
        }
        sheet.open(null)
    }

    private companion object {
        const val LANES = 2
        const val LANES_WIDE = 3

        const val DESCRIPTION_LENGTH = 80
        val BREAKS = Regex("\\s*\\n\\s*")
    }
}
