package dev.mooner.lucent.ui.agents

import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.widget.TextViewCompat
import dev.mooner.lucent.R
import dev.mooner.lucent.protocol.Agent
import dev.mooner.lucent.protocol.Room
import dev.mooner.lucent.protocol.TaskItem

/**
 * 맡은 일·에이전트·대화방의 상태를 한눈에 가르는 표시(docs/design.md 8장). 상태를 아이콘과 색으로 말하는 곳은 여기 하나다.
 *
 * - **줄 앞의 아이콘 자리**([tile]): 맡은 일의 줄에서 얼굴 대신 놓인다(기다리는 중, 예정, 끝난 것). 하는 중인 일과 모르는
 *   상태에는 없다(그 자리에 맡은 이의 얼굴이 놓인다).
 * - **둘째 줄의 글 색**([tone]): 나를 기다리는 것과 손봐야 하는 것은 호박색, 잘 끝나지 못한 것은 붉은색, 그 밖은 둘째 잉크.
 * - **글 앞의 작은 표시**([of], 대화방 화면의 머리): 글을 대신하지 않고, 훑을 때 눈에 먼저 걸리게 할 뿐이다.
 *
 * 모르는 상태에는 표시가 없다(글만 보인다).
 */
object WorkGlyph {

    class Look(@DrawableRes val icon: Int, @ColorRes val color: Int = R.color.text_3)

    /** 줄 앞의 아이콘 자리. [attn]이면 자리의 면도 호박빛이다(나를 기다린다). */
    class Tile(@DrawableRes val icon: Int, @ColorRes val color: Int = R.color.text_2, val attn: Boolean = false)

    /** 맡은 일의 줄 앞자리. null이면 얼굴을 놓는다(하는 중, 모르는 상태). */
    fun tile(task: TaskItem): Tile? = when (task.state) {
        TaskItem.WAITING -> Tile(R.drawable.ic_warning, R.color.attn, attn = true)
        NowGroups.SCHEDULED -> Tile(R.drawable.ic_clock)
        "done" -> Tile(R.drawable.ic_check, R.color.ok)
        TaskItem.FAILED -> Tile(R.drawable.ic_warning, R.color.danger)
        "cancelled" -> Tile(R.drawable.ic_close)
        else -> null
    }

    /** 맡은 일의 둘째 줄의 글 색. */
    @ColorRes
    fun tone(task: TaskItem): Int = when (task.state) {
        TaskItem.WAITING -> R.color.attn
        TaskItem.FAILED -> R.color.danger
        else -> R.color.text_2
    }

    /** 대화방 줄의 둘째 줄: 잘 끝나지 못한 방만 붉다. */
    @ColorRes
    fun tone(room: Room): Int = if (room.failed) R.color.danger else R.color.text_2

    /** 에이전트 줄의 둘째 줄: 손봐야 하는 상태만 호박색이다. */
    @ColorRes
    fun tone(agent: Agent): Int = if (agent.status == ATTENTION) R.color.attn else R.color.text_2

    /** 방의 상태는 문자열이라 다 알 수 없다. 데몬이 따로 알려 주는 둘(도는 중인가, 잘 끝나지 못했는가)만 가른다. */
    fun of(room: Room): Look? = when {
        room.failed -> Look(R.drawable.ic_warning, R.color.danger)
        room.open -> Look(R.drawable.ic_play, R.color.accent_text)
        else -> null
    }

    /** [view]의 글 앞에 표시를 놓는다. [look]이 없으면 치운다. */
    fun show(view: TextView, look: Look?) {
        if (look == null) {
            view.setCompoundDrawablesRelative(null, null, null, null)
            return
        }
        val size = view.resources.getDimensionPixelSize(R.dimen.status_glyph)
        val drawable = AppCompatResources.getDrawable(view.context, look.icon)?.mutate()?.apply { setBounds(0, 0, size, size) }
        view.setCompoundDrawablesRelative(drawable, null, null, null)
        TextViewCompat.setCompoundDrawableTintList(view, ColorStateList.valueOf(view.context.getColor(look.color)))
    }

    /**
     * 줄 앞의 아이콘 자리([frame])와 그 안의 아이콘([icon])을 [tile]대로 그린다. [ground]는 그 줄이 놓인 면에 맞는 자리의
     * 바탕이다(묶음의 색에 따라 다르다). 나를 기다리는 자리는 어디서나 호박빛이다.
     */
    fun show(frame: View, icon: ImageView, tile: Tile, @DrawableRes ground: Int) {
        frame.setBackgroundResource(if (tile.attn) R.drawable.bg_glyph_attn else ground)
        icon.setImageResource(tile.icon)
        icon.imageTintList = ColorStateList.valueOf(icon.context.getColor(tile.color))
    }

    private const val ATTENTION = "attention"
}
