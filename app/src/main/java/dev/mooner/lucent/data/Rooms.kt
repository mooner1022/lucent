package dev.mooner.lucent.data

import dev.mooner.lucent.protocol.Room
import dev.mooner.lucent.protocol.RoomList
import dev.mooner.lucent.protocol.RoomMessage
import dev.mooner.lucent.protocol.RoomPage
import java.util.Locale

/**
 * 대화방 목록(`rooms.list`, 사양 6.11)을 쪽마다 받아 쌓는 규칙. 방은 말이 더해질 때마다 앞으로 오므로 쪽을 넘기는 사이에
 * 같은 방이 두 쪽에 보이거나 빠질 수 있다. 그래서 `id`로 합친다.
 */
object RoomLists {

    /** 지금까지 받은 방들. [next]가 null이면 더 받을 쪽이 없다. [pages]는 받은 쪽 수다. */
    data class State(val rooms: List<Room> = emptyList(), val next: String? = null, val pages: Int = 0)

    /** 첫 쪽을 받았다. */
    fun first(page: RoomList): State = State(page.rooms.distinctBy { it.id }, page.next, 1)

    /** 다음 쪽을 이어 붙인다. 이미 가진 방은 제자리에서 새 값으로 바꾼다. */
    fun appended(state: State, page: RoomList): State {
        val fresh = page.rooms.associateBy { it.id }
        val held = state.rooms.map { fresh[it.id] ?: it }
        val heldIds = state.rooms.mapTo(HashSet()) { it.id }
        return State(held + page.rooms.filter { it.id !in heldIds }.distinctBy { it.id }, page.next, state.pages + 1)
    }

    /**
     * `rooms` 프레임이 와서 첫 쪽을 다시 읽었다. 첫 쪽만 가지고 있었으면 그대로 바꾼다. 뒤 쪽까지 받아 둔 것이 있으면 첫 쪽을
     * 맨 위에 두고 나머지는 차례 그대로 남긴다(보던 목록이 10초마다 접히지 않게). 다음 쪽의 자리([State.next])도 그대로다.
     */
    fun refreshed(state: State, page: RoomList): State {
        if (state.pages <= 1) return first(page)
        val top = page.rooms.distinctBy { it.id }
        val topIds = top.mapTo(HashSet()) { it.id }
        return State(top + state.rooms.filter { it.id !in topIds }, state.next, state.pages)
    }
}

/**
 * 대화방 하나의 말(`rooms.get`)을 쌓는 규칙. 뒤의 말만 읽는 인자가 없어서, `rooms` 프레임마다 마지막 말들을 다시 받아
 * 말 `id`로 가진 것과 합친다(12.9).
 */
object RoomThread {

    /** [earlier]면 가진 것보다 앞의 말이 더 있다. */
    data class State(val room: Room, val messages: List<RoomMessage>, val earlier: Boolean)

    /** 방을 열어 마지막 말들을 받았다. */
    fun opened(page: RoomPage): State = State(page.room, sorted(page.messages), page.more)

    /**
     * `before` 없이 다시 읽은 마지막 말들을 합친다. 방의 값(상태·비용·차례)은 늘 새것이다. 더 앞이 있는지([State.earlier])는
     * 가진 가장 오래된 말이 든 쪽의 답만 믿는다. 새 쪽이 가진 것과 이어지지 않으면(그사이 한 쪽보다 많이 쌓였다) 가진 것을
     * 버리고 새 쪽에서 다시 시작한다(가운데가 빈 채로 보이지 않게).
     */
    fun refreshed(state: State, page: RoomPage): State {
        val fresh = sorted(page.messages)
        val oldestHeld = state.messages.firstOrNull()?.id ?: return opened(page)
        val oldestFresh = fresh.firstOrNull()?.id ?: return state.copy(room = page.room)
        if (page.more && oldestFresh > state.messages.last().id) return opened(page)
        return State(page.room, merged(state.messages, fresh), if (oldestFresh <= oldestHeld) page.more else state.earlier)
    }

    /** 가진 첫 말의 `id`를 `before`로 주어 더 앞을 읽었다. */
    fun earlier(state: State, page: RoomPage): State =
        State(page.room, merged(state.messages, page.messages), page.more)

    /** 더 앞을 읽을 때 `before`에 줄 값. */
    fun before(state: State): Long? = state.messages.firstOrNull()?.id

    private fun sorted(messages: List<RoomMessage>) = messages.distinctBy { it.id }.sortedBy { it.id }

    private fun merged(held: List<RoomMessage>, fresh: List<RoomMessage>): List<RoomMessage> {
        val byId = LinkedHashMap<Long, RoomMessage>()
        for (m in held) byId[m.id] = m
        for (m in fresh) byId[m.id] = m
        return byId.values.sortedBy { it.id }
    }
}

/** 대화방의 말을 어떤 줄로 그릴지(12.9). 모르는 종류는 보통의 말이다. */
enum class RoomLine {
    /** 말한 이의 그림·이름과 종류 표지가 붙는 말. */
    SAY,
    /** 한 줄 진행 알림: 작은 한 줄. */
    PROGRESS,
    /** 데몬 알림(시작, 멈춤, 시간·예산 초과): 가운데 작은 줄. */
    NOTICE;

    companion object {
        fun of(message: RoomMessage): RoomLine = when {
            message.kind == "notice" || message.from.isDaemon -> NOTICE
            message.kind == "progress" -> PROGRESS
            else -> SAY
        }
    }
}

/** 대화방의 숫자를 글로 옮기는 규칙. */
object RoomNumbers {

    /** 비용과 예산: `$0.42 / $3.00`. 예산이 없으면 비용만. */
    fun cost(room: Room): String {
        val spent = usd(room.costUsd)
        return if (room.budgetUsd > 0) "$spent / ${usd(room.budgetUsd)}" else spent
    }

    /** 쓴 돈만: `$0.42`. 목록의 줄처럼 자리가 좁은 곳에 쓴다(예산은 방 안에서 본다). */
    fun spent(room: Room): String = usd(room.costUsd)

    private fun usd(value: Double): String = "$" + String.format(Locale.US, "%.2f", value.coerceAtLeast(0.0))
}

/** 에이전트의 이름을 화면에 옮기는 규칙. 앱이 그리는 글이라 프로필 이름과 같이 다듬는다(이모지 없이 한 줄 24자). */
object AgentNames {

    fun clean(raw: String?, fallback: String): String = ProfileStore.cleanName(raw) ?: fallback

    /** 그림이 없는 에이전트의 얼굴 자리에 놓는 한 글자: 이름의 첫 글자(영문은 대문자). */
    fun mark(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.substring(0, trimmed.offsetByCodePoints(0, 1)).uppercase()
    }
}
