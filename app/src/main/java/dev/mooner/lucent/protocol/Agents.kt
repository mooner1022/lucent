package dev.mooner.lucent.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 멀티 에이전트(결정 0077)의 데이터 형식: 에이전트 목록(사양 6.10), 맡은 일(6.9), 대화방과 말(6.11).
 *
 * 루시아가 다른 에이전트에게 일을 맡기거나 묻는다. **사용자와 말하는 것은 루시아뿐이라 앱의 대화는 바뀌지 않고**, 앱은
 * 에이전트 목록과 에이전트끼리의 대화방을 읽기만 한다(12.9). 상태·종류·서열의 값은 풀어 읽지 않고, 화면에는 데몬이 준
 * 이름 글(`*_label`)을 그대로 보인다(값이 늘어도 앱을 고치지 않게).
 */
object Work {
    const val TASKS = "tasks.list"
    const val AGENTS = "agents.list"
    const val ROOMS = "rooms.list"
    const val ROOM = "rooms.get"

    /** 루시아의 에이전트 id(4장). */
    const val MAIN = "lucia"

    /**
     * 에이전트와 대화방을 보일 수 있는 데몬인가(12.9). 표시(`capabilities.agents`)와 메서드 셋이 다 있어야 한다. 없는
     * 데몬에서는 아무것도 바꾸지 않는다(대화 화면의 ⋮에 들머리가 없다).
     */
    fun available(welcome: Welcome?): Boolean =
        welcome != null && welcome.capabilities.agents && listOf(AGENTS, ROOMS, ROOM).all(welcome::canCall)

    /** 맡은 일(6.9)까지 보일 수 있는가. */
    fun tasks(welcome: Welcome?): Boolean = available(welcome) && welcome?.canCall(TASKS) == true

    private val AGENT_ID = Regex("^[a-z0-9-]{2,24}$")

    /** 키와 파일 이름의 마디로 쓸 수 있는 에이전트 id인가(4장: 영문 소문자·숫자·붙임표 2~24자). */
    fun usableId(id: String): Boolean = AGENT_ID.matches(id)
}

/**
 * 에이전트의 그림(6.10). 프로필 그림([Avatar])의 꼴에 받을 경로([url])가 더해진 것이다. [id]는 내용 해시라 캐시의 열쇠다.
 */
@Serializable
data class AgentAvatar(
    val id: String = "",
    val url: String = "",
) {
    /**
     * 받아도 되는 그림인가. [id]는 파일 이름이 되고 [url]은 기준 주소 뒤에 붙으므로, 꼴이 맞을 때만 쓴다: `id`는 프로필
     * 그림과 같은 꼴, `url`은 `/v1/` 아래의 깨끗한 경로(다른 호스트·위로 가는 마디·물음표가 없다). 아니면 그림이 없는 것으로 다룬다.
     */
    val usable: Boolean
        get() {
            if (!Avatar(id = id).usable || !url.startsWith("/v1/")) return false
            val parts = url.removePrefix("/").split('/')
            return parts.all { SEGMENT.matches(it) && it != "." && it != ".." }
        }

    private companion object {
        val SEGMENT = Regex("^[A-Za-z0-9._~-]+$")
    }
}

@Serializable
data class Agent(
    val id: String = "",
    val name: String = "",
    /** 루시아면 true. 늘 맨 앞 하나뿐이다. 그 얼굴과 이름은 프로필(`ProfileStore`)이 쥔다. */
    val main: Boolean = false,
    val rank: String = "",
    @SerialName("rank_label") val rankLabel: String = "",
    @SerialName("one_line") val oneLine: String? = null,
    val status: String = "",
    @SerialName("status_label") val statusLabel: String = "",
    val avatar: AgentAvatar? = null,
)

@Serializable
data class AgentList(val agents: List<Agent> = emptyList())

/** 맡은 일과 대화방에 적힌 에이전트. 지운 에이전트도 이름이 남는다. */
@Serializable
data class AgentRef(val id: String = "", val name: String = "")

/** 맡은 일 하나(6.9): 목표·작업·후속 조치. */
@Serializable
data class TaskItem(
    val id: String = "",
    /** `goal`, `task`, `followup`. */
    val kind: String = "",
    val title: String = "",
    /** `running`, `waiting`(사람을 기다린다), `scheduled`, `done`, `failed`, `cancelled`. */
    val state: String = "",
    val note: String? = null,
    @SerialName("updated_at") val updatedAt: String = "",
    /** 루시아가 스스로 만든 조용한 작업(결정 0078). */
    val quiet: Boolean = false,
    val cause: String? = null,
    /** 맡은 이. 루시아가 하는 일이면 null이다. */
    val agent: AgentRef? = null,
    /** 이어진 대화방의 id. 없으면 null이다. */
    val room: String? = null,
) {
    companion object {
        const val RUNNING = "running"
        const val WAITING = "waiting"
        const val FAILED = "failed"
    }
}

/**
 * 맡은 일의 요약: 하는 중([running])과 사람을 기다리는 것([waiting])의 수. 대화 화면의 머리말이 본다(목록은 맡은 일 화면이 따로 읽는다).
 * 모르는 상태는 세지 않는다.
 */
data class TaskSummary(val running: Int, val waiting: Int) {
    companion object {
        fun of(tasks: List<TaskItem>) = TaskSummary(
            running = tasks.count { it.state == TaskItem.RUNNING },
            waiting = tasks.count { it.state == TaskItem.WAITING },
        )
    }
}

@Serializable
data class TaskList(val tasks: List<TaskItem> = emptyList())

/** 대화방에서 말한 이·받는 이(6.11). [kind]는 `lucia`, `agent`, `user`, `daemon`. */
@Serializable
data class Party(val kind: String = "", val id: String = "", val name: String = "") {
    val isLucia get() = kind == LUCIA
    val isDaemon get() = kind == DAEMON

    companion object {
        const val LUCIA = "lucia"
        const val DAEMON = "daemon"
    }
}

/** 방의 마지막 말 한 줄. */
@Serializable
data class RoomLast(
    val at: String = "",
    val from: Party = Party(),
    val kind: String = "",
    @SerialName("kind_label") val kindLabel: String = "",
    val line: String = "",
)

/** 대화방(6.11): 루시아와 다른 에이전트 하나가 일 하나를 두고 주고받는 자리. 사용자의 대화가 아니다. */
@Serializable
data class Room(
    val id: String = "",
    val agent: AgentRef = AgentRef(),
    val kind: String = "",
    @SerialName("kind_label") val kindLabel: String = "",
    val title: String = "",
    val root: String = "",
    @SerialName("root_label") val rootLabel: String = "",
    val status: String = "",
    @SerialName("status_label") val statusLabel: String = "",
    /** 상태의 까닭 한 줄(실패·만료·멈춤). */
    val note: String? = null,
    val open: Boolean = false,
    @SerialName("cost_usd") val costUsd: Double = 0.0,
    @SerialName("budget_usd") val budgetUsd: Double = 0.0,
    val turns: Int = 0,
    @SerialName("turn_limit") val turnLimit: Int = 0,
    val task: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("closed_at") val closedAt: String? = null,
    val last: RoomLast? = null,
) {
    /** 잘 끝나지 못한 방인가. 까닭([note])을 붉게 보인다. */
    val failed get() = status == "failed" || status == "expired"
}

/** `rooms.list`의 답. [next]는 풀어 읽지 않고 다음 부름의 `before`에 그대로 넣는다. null이면 마지막 쪽이다. */
@Serializable
data class RoomList(val rooms: List<Room> = emptyList(), val next: String? = null)

/** 대화방의 말 하나(6.11). */
@Serializable
data class RoomMessage(
    val id: Long = 0,
    val at: String = "",
    val from: Party = Party(),
    val to: Party? = null,
    val kind: String = "",
    @SerialName("kind_label") val kindLabel: String = "",
    val body: String = "",
    val files: List<FileRef> = emptyList(),
    /** 다른 에이전트가 쓴 말이다. */
    val external: Boolean = false,
)

/** `rooms.get`의 답. [messages]는 오래된 것부터이고, [more]면 더 앞이 있다. */
@Serializable
data class RoomPage(
    val room: Room = Room(),
    val messages: List<RoomMessage> = emptyList(),
    val more: Boolean = false,
)
