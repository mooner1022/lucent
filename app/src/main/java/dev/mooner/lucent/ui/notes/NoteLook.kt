package dev.mooner.lucent.ui.notes

import android.content.Context
import android.content.res.ColorStateList
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.RelativeCornerSize
import com.google.android.material.shape.ShapeAppearanceModel
import dev.mooner.lucent.LucentHub
import dev.mooner.lucent.R
import dev.mooner.lucent.protocol.Notes

/**
 * 메모의 모습을 정하는 한 곳(붙여 둔 종이 [NotesPane]과 고치는 시트 [NoteSheet]가 같이 쓴다): 종이의 색과 그 이름,
 * 루시아가 붙인 메모에 놓는 얼굴과 꼬리 글.
 */
internal object NoteLook {

    /** 종이의 색. 색은 메모의 내용이라 다섯 가지가 밝은 테마·어두운 테마에 따로 있다. 모르는 색은 데몬과 같이 노랑이다. */
    @ColorRes
    fun paper(color: String): Int = when (Notes.color(color)) {
        "pink" -> R.color.note_pink
        "blue" -> R.color.note_blue
        "green" -> R.color.note_green
        "white" -> R.color.note_white
        else -> R.color.note_yellow
    }

    /** 색의 이름(읽어 주는 프로그램에 알린다). */
    @StringRes
    fun colorName(color: String): Int = when (Notes.color(color)) {
        "pink" -> R.string.notes_color_pink
        "blue" -> R.string.notes_color_blue
        "green" -> R.string.notes_color_green
        "white" -> R.string.notes_color_white
        else -> R.string.notes_color_yellow
    }

    fun tint(context: Context, color: String): ColorStateList =
        ColorStateList.valueOf(ContextCompat.getColor(context, paper(color)))

    /** 루시아의 보이는 이름(결정 0064). 없으면 앱의 기본 이름이다. */
    fun luciaName(context: Context, hub: LucentHub): String =
        hub.profile.name.value ?: context.getString(R.string.assistant_name)

    /**
     * 작은 얼굴 자리에 루시아의 얼굴을 놓는다: 루시아가 정한 프로필 그림, 없으면 앱의 기본 모습(`hub.profile.face`).
     * 얼굴 자리는 변의 30%를 깎는다(다른 이미지의 `radius_image`로 깎으면 이 크기에서는 원이 된다).
     */
    fun face(view: ShapeableImageView, hub: LucentHub) {
        view.shapeAppearanceModel = ShapeAppearanceModel.builder().setAllCornerSizes(RelativeCornerSize(FACE_CORNER)).build()
        val own = hub.profile.face.value
        if (own != null) view.setImageBitmap(own.small) else view.setImageResource(R.drawable.ic_avatar_placeholder)
    }

    /**
     * "Lucia가 붙임"처럼 이름 뒤에 조사가 붙는 글. 이름은 사용자가 정하므로 끝소리에 따라 고른다: 받침으로 끝나면 [closed]
     * ("…이 붙임"), 아니면 [open]("…가 붙임")이다. 한글로 끝나지 않는 이름은 [open]으로 둔다.
     */
    fun by(context: Context, name: String, @StringRes open: Int, @StringRes closed: Int): String =
        context.getString(if (endsClosed(name)) closed else open, name)

    private fun endsClosed(name: String): Boolean {
        val last = name.lastOrNull { !it.isWhitespace() } ?: return false
        return last in HANGUL_FIRST..HANGUL_LAST && (last - HANGUL_FIRST) % HANGUL_FINALS != 0
    }

    private const val FACE_CORNER = 0.3f

    /** 한글 음절의 범위와, 한 가운뎃소리에 딸린 끝소리의 수(0번째가 받침 없음). */
    private const val HANGUL_FIRST = '가'
    private const val HANGUL_LAST = '힣'
    private const val HANGUL_FINALS = 28
}
