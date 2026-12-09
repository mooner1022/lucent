package dev.mooner.lucent.data

import dev.mooner.lucent.protocol.Party
import dev.mooner.lucent.protocol.Room
import dev.mooner.lucent.protocol.RoomList
import dev.mooner.lucent.protocol.RoomMessage
import dev.mooner.lucent.protocol.RoomPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 대화방 목록과 방의 말을 쪽·프레임마다 `id`로 합치는 규칙(사양 6.11, 12.9). */
class RoomsTest {

    private fun room(id: String, status: String = "running") = Room(id = id, status = status)
    private fun say(id: Long, kind: String = "message", from: String = "agent") = RoomMessage(id = id, kind = kind, from = Party(kind = from))
    private fun page(room: Room, more: Boolean, vararg ids: Long) = RoomPage(room, ids.map { say(it) }, more)
    private fun ids(state: RoomLists.State) = state.rooms.map { it.id }
    private fun ids(state: RoomThread.State) = state.messages.map { it.id }

    // ------------------------------------------------------------------ 목록

    @Test fun `첫 쪽과 다음 쪽을 잇는다`() {
        val first = RoomLists.first(RoomList(listOf(room("a"), room("b")), next = "n1"))
        assertEquals(listOf("a", "b"), ids(first))
        assertEquals("n1", first.next)
        val second = RoomLists.appended(first, RoomList(listOf(room("c"), room("d")), next = null))
        assertEquals(listOf("a", "b", "c", "d"), ids(second))
        assertNull(second.next)
        assertEquals(2, second.pages)
    }

    @Test fun `쪽을 넘기는 사이 앞으로 온 방은 한 번만 보인다`() {
        val first = RoomLists.first(RoomList(listOf(room("a"), room("b")), next = "n1"))
        // b에 말이 더해져 다음 쪽에도 실려 왔다. 제자리에서 새 값으로 바뀐다.
        val second = RoomLists.appended(first, RoomList(listOf(room("b", status = "done"), room("c")), next = "n2"))
        assertEquals(listOf("a", "b", "c"), ids(second))
        assertEquals("done", second.rooms[1].status)
    }

    @Test fun `첫 쪽만 가졌으면 다시 읽은 것으로 바꾼다`() {
        val first = RoomLists.first(RoomList(listOf(room("a"), room("b")), next = "n1"))
        val again = RoomLists.refreshed(first, RoomList(listOf(room("c"), room("a")), next = "n9"))
        assertEquals(listOf("c", "a"), ids(again))
        assertEquals("n9", again.next)
        assertEquals(1, again.pages)
    }

    @Test fun `뒤 쪽까지 받았으면 첫 쪽을 다시 읽어도 뒤 쪽이 남는다`() {
        var state = RoomLists.first(RoomList(listOf(room("a"), room("b")), next = "n1"))
        state = RoomLists.appended(state, RoomList(listOf(room("c"), room("d")), next = "n2"))
        // 새 방 e가 생기고 d에 말이 더해져 앞으로 왔다.
        val again = RoomLists.refreshed(state, RoomList(listOf(room("e"), room("d", status = "done")), next = "x"))
        assertEquals(listOf("e", "d", "a", "b", "c"), ids(again))
        assertEquals("done", again.rooms[1].status)
        // 다음 쪽의 자리는 받던 데서 이어 간다.
        assertEquals("n2", again.next)
        assertEquals(2, again.pages)
    }

    // ------------------------------------------------------------------ 방의 말

    @Test fun `연 방은 오래된 것부터 놓인다`() {
        val state = RoomThread.opened(RoomPage(room("r"), listOf(say(5), say(3), say(4), say(4)), more = true))
        assertEquals(listOf(3L, 4L, 5L), ids(state))
        assertTrue(state.earlier)
        assertEquals(3L, RoomThread.before(state))
    }

    @Test fun `다시 읽은 마지막 말들을 id로 합친다`() {
        val state = RoomThread.opened(page(room("r"), false, 1, 2, 3))
        val again = RoomThread.refreshed(state, page(room("r", status = "done"), false, 1, 2, 3, 4, 5))
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), ids(again))
        assertEquals("done", again.room.status)
        assertFalse(again.earlier)
    }

    @Test fun `더 앞이 있는지는 가진 가장 오래된 말이 든 쪽의 답만 믿는다`() {
        // 51~100을 받고(더 앞이 있다) 1~50까지 올려 읽었다.
        var state = RoomThread.opened(page(room("r"), true, 51, 52, 53))
        state = RoomThread.earlier(state, page(room("r"), false, 1, 2, 50))
        assertFalse(state.earlier)
        assertEquals(listOf(1L, 2L, 50L, 51L, 52L, 53L), ids(state))
        // 다시 읽은 마지막 쪽은 52부터라 "더 앞이 있다"고 하지만, 그 앞은 이미 가지고 있다.
        val again = RoomThread.refreshed(state, page(room("r"), true, 52, 53, 54))
        assertFalse(again.earlier)
        assertEquals(listOf(1L, 2L, 50L, 51L, 52L, 53L, 54L), ids(again))
    }

    @Test fun `올려 읽지 않았으면 다시 읽은 쪽의 답을 따른다`() {
        val state = RoomThread.opened(page(room("r"), true, 51, 52, 53))
        assertTrue(RoomThread.refreshed(state, page(room("r"), true, 51, 52, 53, 54)).earlier)
        assertTrue(RoomThread.refreshed(state, page(room("r"), true, 52, 53, 54)).earlier)
    }

    @Test fun `가진 것과 이어지지 않으면 새 쪽에서 다시 시작한다`() {
        val state = RoomThread.opened(page(room("r"), false, 1, 2, 3))
        val again = RoomThread.refreshed(state, page(room("r"), true, 60, 61, 62))
        assertEquals(listOf(60L, 61L, 62L), ids(again))
        assertTrue(again.earlier)
    }

    @Test fun `말이 없는 방과 빈 답`() {
        val empty = RoomThread.opened(page(room("r"), false))
        assertNull(RoomThread.before(empty))
        assertEquals(listOf(7L), ids(RoomThread.refreshed(empty, page(room("r"), false, 7))))
        val held = RoomThread.opened(page(room("r"), true, 1, 2))
        val again = RoomThread.refreshed(held, page(room("r", status = "done"), false))
        assertEquals(listOf(1L, 2L), ids(again))
        assertEquals("done", again.room.status)
        assertTrue(again.earlier)
    }

    // ------------------------------------------------------------------ 줄과 숫자

    @Test fun `진행과 데몬 알림만 작은 줄이고 모르는 종류는 보통의 말이다`() {
        assertEquals(RoomLine.PROGRESS, RoomLine.of(say(1, "progress")))
        assertEquals(RoomLine.NOTICE, RoomLine.of(say(1, "notice", from = "daemon")))
        assertEquals(RoomLine.NOTICE, RoomLine.of(say(1, "later", from = "daemon")))
        for (kind in listOf("instruction", "request", "message", "question", "report", "advice", "user", "hologram")) {
            assertEquals(kind, RoomLine.SAY, RoomLine.of(say(1, kind)))
        }
    }

    @Test fun `비용과 예산`() {
        assertEquals("$0.42 / $3.00", RoomNumbers.cost(Room(costUsd = 0.42, budgetUsd = 3.0)))
        assertEquals("$0.00 / $3.00", RoomNumbers.cost(Room(budgetUsd = 3.0)))
        assertEquals("$1.50", RoomNumbers.cost(Room(costUsd = 1.5)))
        assertEquals("$12.35 / $20.00", RoomNumbers.cost(Room(costUsd = 12.346, budgetUsd = 20.0)))
        // 목록의 줄에는 쓴 돈만 적는다.
        assertEquals("$0.42", RoomNumbers.spent(Room(costUsd = 0.42, budgetUsd = 3.0)))
    }
}
