package dev.mooner.lucent.ui.common

import android.annotation.SuppressLint
import android.text.method.LinkMovementMethod
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import dev.mooner.lucent.R
import java.lang.ref.WeakReference

/**
 * 대화의 글을 그 자리에서 길게 눌러 고르게 한다(시스템의 글 고르기: 누른 낱말이 골라지고 손잡이와 복사·모두 선택이 뜬다).
 * 따로 펼쳐 보이는 화면을 두지 않는다.
 *
 * 고를 수 있는 글 칸은 초점을 받는데, 목록 안에서 그대로 두면 어긋난다. 글을 한 번 누르기만 해도 초점이 입력창에서 글로
 * 옮겨 가 쓰던 글이 더는 들어가지 않는다. 그래서 **초점은 길게 누른 때에만 주고, 고르기가 끝나면 있던 자리로 돌려준다.**
 * 초점을 잃으면 고른 것도 풀린다(시스템이 한다). 시스템은 글 밖을 눌러도 고른 것을 그대로 두므로, 화면이 누름을
 * [touched]로 알려 주면 글 밖을 눌렀을 때 고르기를 끝낸다. 초점을 받은 줄로 목록이 튀지 않게 하는 것은 목록의 몫이다
 * (`ChatActivity`의 `onRequestChildFocus`).
 */
object SelectableText {

    /** [view]의 글을 길게 눌러 고를 수 있게 한다. 줄을 다시 묶을 때마다 불러도 된다. [links]면 글 속의 링크도 눌린다. */
    @SuppressLint("ClickableViewAccessibility") // 누름은 지켜보기만 한다(Hold.onTouch). 누르는 일은 글 칸이 그대로 한다.
    fun on(view: TextView, links: Boolean = false) {
        view.setTextIsSelectable(true)
        // 고를 수 있게 하면 링크를 누르는 길이 빠진다. 링크가 있는 글에는 다시 이어 준다(이어도 고를 수 있다).
        if (links && view.movementMethod !is LinkMovementMethod) view.movementMethod = LinkMovementMethod.getInstance()
        if (!view.isFocused) rest(view)
        if (view.getTag(R.id.selectable_text) != null) return
        val hold = Hold(view)
        view.setTag(R.id.selectable_text, hold)
        view.setOnLongClickListener(hold)
        view.onFocusChangeListener = hold
        view.customSelectionActionModeCallback = hold
        view.setOnTouchListener(hold)
        view.addOnAttachStateChangeListener(hold)
    }

    /**
     * 화면이 누름을 받았다([focused]는 지금 초점을 가진 뷰). 고르는 중인 글의 밖을 누른 것이면 고르기를 끝낸다. 손잡이와
     * 복사 띠는 다른 창이라 여기로 오지 않는다.
     */
    fun touched(focused: View?, event: MotionEvent) {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return
        val hold = focused?.getTag(R.id.selectable_text) as? Hold ?: return
        val at = IntArray(2)
        focused.getLocationOnScreen(at)
        val inside = event.rawX >= at[0] && event.rawX < at[0] + focused.width && event.rawY >= at[1] && event.rawY < at[1] + focused.height
        if (!inside) hold.finish()
    }

    private fun rest(view: View) {
        view.isFocusable = false
        view.isFocusableInTouchMode = false
    }

    private class Hold(private val view: TextView) :
        View.OnLongClickListener, View.OnFocusChangeListener, View.OnAttachStateChangeListener, View.OnTouchListener,
        ActionMode.Callback {

        /** 고르기 전에 초점이 있던 곳(입력창). */
        private var before: WeakReference<View>? = null

        /** 손가락이 이 글 위에 있다. 그동안에는 초점을 옮기지 않는다(옮기면 이어지는 긴 누름이 끊긴다). */
        private var touching = false

        /** 누름을 지켜보기만 한다(가져가지 않는다). 손을 뗐을 때 고른 것이 없으면 고르기가 끝난 것이다. */
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(touched: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> touching = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touching = false
                    settleSoon()
                }
            }
            return false
        }

        private fun settleSoon() {
            view.post { if (!touching && !view.hasSelection()) finish() }
        }

        /** 길게 눌렀다. 초점을 받을 수 있게만 해 두고 누름은 넘긴다: 이어서 글 칸이 스스로 누른 낱말을 고른다. */
        override fun onLongClick(pressed: View): Boolean {
            if (!view.isFocused) before = view.rootView.findFocus()?.let(::WeakReference)
            view.isFocusable = true
            view.isFocusableInTouchMode = true
            return false
        }

        override fun onFocusChange(changed: View, focused: Boolean) {
            if (!focused) rest(view)
        }

        /**
         * 목록은 줄을 화면에 붙이기 전에 글을 채운다. 글 칸은 글이 바뀔 때 고르기를 켤지 다시 셈하는데, 창에 붙어 있지 않으면
         * 꺼 버리고 붙은 뒤에 다시 셈하지 않을 수 있다(그러면 길게 눌러도 고를 수 없는 글이라며 그만둔다). 붙을 때 다시 셈하게 한다.
         */
        override fun onViewAttachedToWindow(attached: View) {
            view.isEnabled = false
            view.isEnabled = true
        }

        override fun onViewDetachedFromWindow(detached: View) = Unit

        override fun onCreateActionMode(mode: ActionMode, menu: Menu) = true

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = true

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = false

        /**
         * 고르기가 끝났다(복사했거나 뒤로 갔다). 초점을 돌려준다. 고르는 중에 같은 글을 다시 누를 때도 여기를 거치는데,
         * 그때는 손을 뗀 뒤에 본다(다른 낱말을 길게 눌러 새로 고르는 중일 수 있다).
         */
        override fun onDestroyActionMode(mode: ActionMode) = settleSoon()

        /** 초점을 있던 자리로 돌려준다(그러면 고른 것도 풀린다). 그사이 다른 곳이 초점을 받았으면 그대로 둔다. */
        fun finish() {
            if (!view.isFocused) return
            val back = before?.get()?.takeIf { it.isAttachedToWindow && it.isShown }
            if (back == null || !back.requestFocus()) view.clearFocus()
        }
    }
}
