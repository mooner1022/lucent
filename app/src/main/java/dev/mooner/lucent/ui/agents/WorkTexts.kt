package dev.mooner.lucent.ui.agents

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.annotation.StringRes
import dev.mooner.lucent.R
import dev.mooner.lucent.data.RoomNumbers
import dev.mooner.lucent.protocol.Agent
import dev.mooner.lucent.protocol.Room
import dev.mooner.lucent.protocol.TaskItem
import dev.mooner.lucent.ui.common.Plain

/**
 * 맡은 일·에이전트·대화방의 줄에 적는 글. 데몬이 준 이름 글(`*_label`)은 그대로 쓰고(이모지만 걷는다), 맡은 일의 종류와
 * 상태는 이름 글이 없어 앱이 푼다(모르는 값은 값 그대로).
 *
 * 목록의 줄은 둘째 줄 한 줄에 모은다(맡은 이·상태·진행). 그 줄의 색은 [WorkGlyph.tone]이 정한다. 여기서 색을 입히는 것은
 * 대화방 화면의 머리에 적는 상태뿐이다(잘 끝나지 못한 것은 붉은 글자).
 */
object WorkTexts {

    private const val DOT = " · "

    /** 빈 것을 빼고 가운뎃점으로 잇는다. 색을 입힌 조각은 색을 지닌 채 이어진다. */
    fun join(vararg parts: CharSequence?): CharSequence {
        val out = SpannableStringBuilder()
        for (part in parts) {
            if (part.isNullOrBlank()) continue
            if (out.isNotEmpty()) out.append(DOT)
            out.append(part)
        }
        return out
    }

    private fun tinted(context: Context, text: String, color: Int): CharSequence =
        SpannableStringBuilder(text).apply { setSpan(ForegroundColorSpan(context.getColor(color)), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }

    // ------------------------------------------------------------------ 맡은 일(6.9)

    fun taskKind(context: Context, task: TaskItem): String = when (task.kind) {
        "goal" -> context.getString(R.string.task_kind_goal)
        "task" -> context.getString(if (task.quiet) R.string.task_kind_quiet else R.string.task_kind_task)
        "followup" -> context.getString(R.string.task_kind_followup)
        else -> Plain.line(task.kind)
    }

    /** 상태의 글. 줄 앞의 아이콘 자리를 읽어 주는 글로도 쓴다. 색은 줄이 정한다([WorkGlyph.tone]). */
    fun taskState(context: Context, task: TaskItem): String = when (task.state) {
        TaskItem.RUNNING -> context.getString(R.string.task_state_running)
        TaskItem.WAITING -> context.getString(R.string.task_state_waiting)
        NowGroups.SCHEDULED -> context.getString(R.string.task_state_scheduled)
        "done" -> context.getString(R.string.task_state_done)
        TaskItem.FAILED -> context.getString(R.string.task_state_failed)
        "cancelled" -> context.getString(R.string.task_state_cancelled)
        else -> Plain.line(task.state)
    }

    /**
     * 맡은 일의 둘째 줄: (맡은 이) · 진행 한 줄. 상태는 묶음의 이름과 줄 앞의 아이콘이 말하므로 적지 않는다.
     * 진행 글이 없으면 종류 · 상태를 적고, 모르는 상태는 아이콘이 없으니 값을 글로 적는다.
     * [assignee]는 다른 에이전트가 맡았을 때 그 이름이다.
     */
    fun taskLine(context: Context, task: TaskItem, assignee: String?): CharSequence {
        val note = taskNote(task)
        return when {
            note.isEmpty() -> join(assignee, taskKind(context, task), taskState(context, task))
            NowGroups.known(task.state) -> join(assignee, note)
            else -> join(assignee, taskState(context, task), note)
        }
    }

    /** 진행 한 줄. 없으면 조용한 작업을 만든 계기. */
    fun taskNote(task: TaskItem): String = Plain.line(task.note ?: task.cause.orEmpty())

    /** "지금"의 한 줄 요약: 몇 가지를 하고 있고 몇 가지가 나를 기다리는지. */
    fun nowSummary(context: Context, summary: NowGroups.Summary): String = when (summary.shape) {
        NowGroups.Shape.BOTH ->
            context.getString(R.string.now_summary_both, NowGroups.count(summary.running), NowGroups.count(summary.waiting))
        NowGroups.Shape.RUNNING -> context.getString(R.string.now_summary_running, NowGroups.count(summary.running))
        NowGroups.Shape.WAITING -> context.getString(R.string.now_summary_waiting, NowGroups.count(summary.waiting))
        NowGroups.Shape.SCHEDULED -> context.getString(R.string.now_summary_scheduled, NowGroups.count(summary.scheduled))
        NowGroups.Shape.NONE -> context.getString(R.string.work_tasks_empty)
    }

    /** 상태별 묶음의 이름. */
    @StringRes
    fun groupTitle(kind: NowGroups.Kind): Int = when (kind) {
        NowGroups.Kind.WAITING -> R.string.work_group_waiting
        NowGroups.Kind.RUNNING -> R.string.work_group_running
        NowGroups.Kind.SCHEDULED -> R.string.work_group_scheduled
        NowGroups.Kind.FINISHED -> R.string.work_group_finished
    }

    // ------------------------------------------------------------------ 에이전트(6.10)

    /** 에이전트의 둘째 줄: 서열 · 상태 · 하는 일 한 줄. 상태는 풀어 읽지 않고 데몬이 준 글 그대로다. */
    fun agentLine(agent: Agent): CharSequence =
        join(Plain.line(agent.rankLabel), Plain.line(agent.statusLabel), Plain.line(agent.oneLine.orEmpty()))

    // ------------------------------------------------------------------ 대화방(6.11)

    /** 대화방 화면의 머리에 적는 상태. 잘 끝나지 못했으면 붉다. */
    fun roomStatus(context: Context, room: Room): CharSequence {
        val label = Plain.line(room.statusLabel)
        return if (room.failed) tinted(context, label, R.color.danger) else label
    }

    /** 방 목록의 둘째 줄: 상대 · 상태 · 차례 · 쓴 돈. 색은 줄이 정한다([WorkGlyph.tone]). */
    fun roomLine(context: Context, room: Room, agent: String): CharSequence =
        join(agent, Plain.line(room.statusLabel), roomNumbers(context, room, budget = false))

    /**
     * 방의 숫자: 차례와 비용. 방 안에서는 머리에 예산까지 적고, 목록에서는 둘째 줄에 쓴 돈만 적는다([budget]이 false.
     * 줄이 길면 뒤가 잘린다).
     */
    fun roomNumbers(context: Context, room: Room, budget: Boolean = true): CharSequence = join(
        if (room.turnLimit > 0) context.getString(R.string.room_turns, room.turns, room.turnLimit) else null,
        if (budget) RoomNumbers.cost(room) else RoomNumbers.spent(room),
    )
}
