package dev.mooner.lucent.ui.notes

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.text.InputFilter
import android.text.Spanned
import android.view.View
import android.view.WindowManager
import android.widget.RadioButton
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.mooner.lucent.LucentHub
import dev.mooner.lucent.R
import dev.mooner.lucent.data.Note
import dev.mooner.lucent.databinding.ItemNoteSwatchBinding
import dev.mooner.lucent.databinding.SheetNoteBinding
import dev.mooner.lucent.protocol.Notes
import dev.mooner.lucent.ui.common.FaceViewer
import dev.mooner.lucent.ui.common.Haptics
import dev.mooner.lucent.ui.common.Motion
import dev.mooner.lucent.ui.common.SheetDialog

/**
 * 메모를 쓰고 고치는 시트. 누른 종이가 그대로 올라온 것이라 시트의 면이 메모의 색이고, 색을 바꾸면 면이 따라 바뀐다.
 * 손잡이 → (루시아가 붙인 메모면) 얼굴과 한 줄 → 글 → 색 다섯 칸과 글자 수 → 떼기 / 다 됐어요.
 *
 * 맞추는 규칙(사양 12.7)이 여기의 차례를 정한다: **고치는 중인 메모는 올리지도 덮지도 않는다.**
 * - 열 때 고치기 시작했다고 알린다(`hub.notes.editing(id)`). 글자마다 적지 않는다.
 * - 닫히면(단추, 뒤로 가기, 끌어내림, 바깥 누름, 화면이 사라짐) 바뀐 것을 한 번 적고(`write`), 그다음에 다 고쳤다고 알린다
 *   (`editing(null)`). 이 차례여야 고친 글이 그사이 데몬에서 온 것에 덮이지 않고 충돌로 풀린다.
 * - 글을 다 지우고 닫으면 메모를 뗀다(빈 메모는 둘 수 없다). 새 메모를 빈 채로 닫으면 아무것도 생기지 않는다.
 * - 열어 둔 채 앱이 뒤로 가면(ON_STOP) 그때까지의 글을 적어 둔다. 고치는 중인 채이므로 올라가지는 않고, 프로세스가 죽어도
 *   글이 남는다.
 * - "떼기"는 적지 않고 뗀다.
 *
 * 메모의 글은 사용자의 내용이다. 비밀은 아니므로 창을 가리지 않지만, 로그에는 남기지 않는다.
 */
class NoteSheet(private val activity: AppCompatActivity, private val hub: LucentHub) {

    private var session: Session? = null

    /** 시트가 열려 있는가. */
    val isOpen: Boolean get() = session != null

    /**
     * [note]를 고친다. null이면 새 메모를 쓴다(노랑. 글 칸에 초점을 주고 자판을 올린다). 이미 열려 있으면 아무 일도 없다.
     * 40장이 찼는지는 부르는 쪽이 먼저 본다(`hub.notes.full`).
     */
    fun open(note: Note?) {
        if (session != null || activity.isFinishing || activity.isDestroyed) return
        val next = Session(note)
        session = next
        next.show()
    }

    /** 한 번 열린 시트. */
    private inner class Session(private val note: Note?) {
        private val id = note?.id ?: hub.notes.freshId()
        private val binding = SheetNoteBinding.inflate(activity.layoutInflater)
        private val sheet = SheetDialog(activity)
        private val swatches = LinkedHashMap<String, View>()

        private var color = Notes.color(note?.color ?: Notes.DEFAULT_COLOR)

        /** 기기에 적혀 있는 이 메모의 글과 색. 아직 없는 메모(쓰기 전의 새 메모)면 null이다. */
        private var kept: Pair<String, String>? = note?.let { it.text to color }
        private var removed = false
        private var tinting: ValueAnimator? = null

        private val stopper = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) keep(closing = false) }

        fun show() {
            sheet.setContentView(binding.root)
            hub.notes.editing(id)
            activity.lifecycle.addObserver(stopper)
            sheet.closeWith(activity) { closed() }

            if (note?.byLucia == true) showAuthor()
            binding.text.filters = arrayOf<InputFilter>(TextLimit)
            binding.text.setText(note?.text.orEmpty())
            binding.text.doAfterTextChanged { count() }
            count()

            for (name in Notes.COLORS) addSwatch(name)
            paint(animate = false)

            binding.remove.isVisible = note != null
            binding.remove.setOnClickListener {
                if (removed) return@setOnClickListener
                removed = true
                Haptics.confirm(it)
                hub.notes.remove(id)
                hub.notes.editing(null)
                sheet.dismiss()
            }
            binding.done.setOnClickListener { sheet.dismiss() }

            // 새 메모는 바로 쓴다. 있던 메모는 읽으려고 연 것일 수 있으므로 자판을 억지로 올리지 않는다.
            if (note == null) {
                sheet.window?.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                )
                sheet.setOnShowListener {
                    binding.text.requestFocus()
                    sheet.window?.let { window ->
                        WindowCompat.getInsetsController(window, binding.text).show(WindowInsetsCompat.Type.ime())
                    }
                }
            }
            sheet.show()
        }

        /** 루시아가 붙인 메모: 얼굴과 "Lucia가 붙인 메모". 얼굴이 보이는 자리이므로 누르면 프로필 그림을 크게 본다. */
        private fun showAuthor() {
            val name = NoteLook.luciaName(activity, hub)
            val line = NoteLook.by(activity, name, R.string.notes_sheet_by, R.string.notes_sheet_by_final)
            NoteLook.face(binding.byFace, hub)
            binding.byText.text = line
            binding.by.isVisible = true
            binding.by.contentDescription = listOf(line, activity.getString(R.string.face_view)).joinToString()
            binding.by.setOnClickListener { FaceViewer.open(activity, hub.profile.face.value, name) }
        }

        private fun addSwatch(name: String) {
            val cell = ItemNoteSwatchBinding.inflate(activity.layoutInflater, binding.colors, true)
            cell.fill.backgroundTintList = NoteLook.tint(activity, name)
            cell.root.contentDescription = activity.getString(NoteLook.colorName(name))
            ViewCompat.setAccessibilityDelegate(cell.root, Radio)
            cell.root.setOnClickListener {
                if (color == name) return@setOnClickListener
                Haptics.tick(it)
                color = name
                paint(animate = true)
            }
            swatches[name] = cell.root
        }

        /** 고른 색을 칸의 고리와 시트의 면에 옮긴다. 면은 짧게 물든다. */
        private fun paint(animate: Boolean) {
            for ((name, cell) in swatches) cell.isSelected = name == color
            val to = ContextCompat.getColor(activity, NoteLook.paper(color))
            val from = binding.root.backgroundTintList?.defaultColor
            tinting?.cancel()
            tinting = null
            if (!animate || from == null || !Motion.enabled(activity)) {
                binding.root.backgroundTintList = ColorStateList.valueOf(to)
                return
            }
            tinting = ValueAnimator.ofArgb(from, to).apply {
                duration = Motion.QUICK
                interpolator = Motion.move
                addUpdateListener { binding.root.backgroundTintList = ColorStateList.valueOf(it.animatedValue as Int) }
                start()
            }
        }

        private fun count() {
            binding.count.text = activity.getString(R.string.notes_count, Notes.length(binding.text.text.toString()), Notes.MAX_TEXT)
        }

        /**
         * 지금까지의 글과 색을 기기에 적는다(바뀐 것이 있을 때만). 글이 비었으면 [closing]일 때에만 메모를 뗀다: 뒤로 간
         * 것뿐이면 쓰던 중에 잠깐 비운 것일 수 있고, 뗀 메모에는 돌아와서 다시 쓴 글을 적을 수 없다.
         */
        private fun keep(closing: Boolean) {
            if (removed) return
            val text = binding.text.text.toString()
            if (text.isBlank()) {
                if (closing && kept != null) {
                    hub.notes.remove(id)
                    kept = null
                }
                return
            }
            val now = text to color
            if (now == kept) return
            hub.notes.write(id, text, color)
            kept = now
        }

        /** 시트가 닫혔다(어떤 길로든): 적고, 그다음에 다 고쳤다고 알린다. */
        private fun closed() {
            activity.lifecycle.removeObserver(stopper)
            tinting?.cancel()
            keep(closing = true)
            hub.notes.editing(null)
            if (session === this) session = null
        }
    }

    /**
     * 글은 2000자까지다. 데몬과 같이 문자 수로 센다([Notes.length]). `maxLength`는 UTF-16 단위로 세어 짝을 이루는 문자를
     * 둘로 치므로 쓰지 않는다. 넘치게 붙여 넣으면 들어갈 만큼만 받는다.
     */
    private object TextLimit : InputFilter {
        override fun filter(source: CharSequence, start: Int, end: Int, dest: Spanned, dstart: Int, dend: Int): CharSequence? {
            val staying = Notes.length(dest.toString()) - Notes.length(dest.subSequence(dstart, dend).toString())
            val room = (Notes.MAX_TEXT - staying).coerceAtLeast(0)
            if (Character.codePointCount(source, start, end) <= room) return null
            return source.subSequence(start, Character.offsetByCodePoints(source, start, room))
        }
    }

    /** 색 칸은 여럿 가운데 하나만 고르는 것이다. 읽어 주는 프로그램에는 라디오 단추로 알린다. */
    private object Radio : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = RadioButton::class.java.name
            info.isCheckable = true
            info.isChecked = host.isSelected
            info.isSelected = false
        }
    }
}
