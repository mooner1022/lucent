package dev.mooner.lucent.ui.common

import android.content.res.ColorStateList
import android.text.method.PasswordTransformationMethod
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import dev.mooner.lucent.R

/**
 * 입력 칸(styles.xml의 `Field*`)에 딸린 작은 일들. 칸은 채운 면이고, 이름은 칸 위에, 고칠 까닭은 칸 아래 한 줄에 놓인다.
 * 처음 연결 화면과 값을 받는 대화상자([FormDialog], [PromptDialog])가 같이 쓴다.
 */
object Fields {

    /** 칸 아래 한 줄([note], `FieldNote`)에 고칠 까닭을 적는다. 까닭이 없으면 줄을 감춘다. */
    fun error(note: TextView, reason: CharSequence?) {
        note.text = reason
        note.isVisible = !reason.isNullOrEmpty()
    }

    /**
     * 가린 글(비밀번호) 칸의 "보이기" 단추를 켠다. 누를 때마다 넣은 글을 보이고 가린다. 보이는 동안에는 단추가 붓꽃색이다.
     * 칸의 종류(가리는 글)를 정한 뒤에 부른다.
     */
    fun concealable(input: EditText, toggle: ImageView) {
        val context = input.context
        var shown = false
        fun apply() {
            val cursor = input.selectionEnd
            input.transformationMethod = if (shown) null else PasswordTransformationMethod.getInstance()
            if (cursor >= 0) input.setSelection(cursor.coerceAtMost(input.length()))
            ImageViewCompat.setImageTintList(
                toggle,
                ColorStateList.valueOf(context.getColor(if (shown) R.color.accent_text else R.color.text_2)),
            )
            toggle.contentDescription = context.getString(if (shown) R.string.field_hide else R.string.field_show)
        }
        toggle.isVisible = true
        toggle.setOnClickListener {
            shown = !shown
            apply()
        }
        apply()
    }
}
