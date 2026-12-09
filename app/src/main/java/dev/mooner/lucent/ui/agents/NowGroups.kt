package dev.mooner.lucent.ui.agents

import dev.mooner.lucent.protocol.TaskItem

/**
 * 맡은 일(사양 6.9)을 상태별 묶음으로 가르고 "지금"의 한 줄 요약을 세는 규칙. 화면([WorkPane])과 글([WorkTexts])이 같이 쓴다.
 *
 * 묶음의 차례는 내가 먼저 봐야 하는 것부터다: 기다리는 중(사람 차례) → 하는 중 → 예정 → 끝남. 모르는 상태는 끝난 것으로 다룬다
 * ("지금"에는 끝나지 않은 것만 보이므로, 모르는 상태를 하는 중이라고 말하지 않는다).
 */
object NowGroups {

    const val SCHEDULED = "scheduled"
    private const val DONE = "done"
    private const val CANCELLED = "cancelled"

    enum class Kind { WAITING, RUNNING, SCHEDULED, FINISHED }

    data class Group(val kind: Kind, val tasks: List<TaskItem>)

    fun kindOf(state: String): Kind = when (state) {
        TaskItem.WAITING -> Kind.WAITING
        TaskItem.RUNNING -> Kind.RUNNING
        SCHEDULED -> Kind.SCHEDULED
        else -> Kind.FINISHED
    }

    /** 앱이 뜻을 아는 상태인가. 모르는 상태는 아이콘으로 말할 수 없어 값을 글로 적는다. */
    fun known(state: String): Boolean =
        state == TaskItem.WAITING || state == TaskItem.RUNNING || state == SCHEDULED ||
            state == DONE || state == TaskItem.FAILED || state == CANCELLED

    /**
     * 상태별 묶음. 빈 묶음은 빼고, 묶음 안의 차례는 데몬이 준 그대로다(최근에 바뀐 것부터).
     * [finished]가 아니면 끝난 것을 뺀다("지금").
     */
    fun of(tasks: List<TaskItem>, finished: Boolean): List<Group> {
        val byKind = tasks.groupBy { kindOf(it.state) }
        return Kind.entries
            .filter { finished || it != Kind.FINISHED }
            .mapNotNull { kind -> byKind[kind]?.let { Group(kind, it) } }
    }

    // ------------------------------------------------------------------ 한 줄 요약

    /** 요약 문장의 꼴. 하는 것과 기다리는 것을 먼저 말하고, 둘 다 없을 때만 예정을 말한다. */
    enum class Shape { BOTH, RUNNING, WAITING, SCHEDULED, NONE }

    data class Summary(val shape: Shape, val running: Int, val waiting: Int, val scheduled: Int)

    fun summary(tasks: List<TaskItem>): Summary {
        val running = tasks.count { it.state == TaskItem.RUNNING }
        val waiting = tasks.count { it.state == TaskItem.WAITING }
        val scheduled = tasks.count { it.state == SCHEDULED }
        val shape = when {
            running > 0 && waiting > 0 -> Shape.BOTH
            running > 0 -> Shape.RUNNING
            waiting > 0 -> Shape.WAITING
            scheduled > 0 -> Shape.SCHEDULED
            else -> Shape.NONE
        }
        return Summary(shape, running, waiting, scheduled)
    }

    private val WORDS = listOf("한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉", "열")

    /**
     * 수를 말로: 한 가지, 두 가지, … 열 가지. 그 위는 숫자로 적는다(11가지). 늘 "가지"로 끝나므로 뒤에 붙는 조사(를·는·가)가
     * 수에 따라 바뀌지 않는다.
     */
    fun count(n: Int): String = if (n in 1..WORDS.size) "${WORDS[n - 1]} 가지" else "${n}가지"
}
