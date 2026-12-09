package dev.mooner.lucent.data

import dev.mooner.lucent.protocol.NoteList
import dev.mooner.lucent.protocol.NotePut
import dev.mooner.lucent.protocol.Notes
import dev.mooner.lucent.protocol.WireNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 메모를 데몬과 맞추는 규칙(사양 6.8, 12.7). */
class NoteBookTest {

    private val a = "n-aaaaaa"
    private val b = "n-bbbbbb"
    private val c = "n-cccccc"

    private fun wire(id: String, text: String, at: String, color: String = "yellow", by: String = "user", removed: Boolean = false) =
        WireNote(id, text, color, at, by, removed)

    private fun NoteBook.texts() = shown().map { it.text }
    private fun NoteBook.entry(id: String) = entries.first { it.id == id }

    /** 데몬에서 읽은 메모 둘(a가 먼저 바뀌었고 b가 나중이다). */
    private fun synced() = NoteBook().merged(NoteList(2, listOf(wire(a, "우유", "t1"), wire(b, "달걀", "t2", by = "lucia"))), full = true, editing = null)

    // ------------------------------------------------------------------ 읽기

    @Test fun `처음 읽은 메모는 나중에 바뀐 것이 앞에 온다`() {
        val book = synced()
        assertEquals(2, book.rev)
        assertEquals(listOf("달걀", "우유"), book.texts())
        assertTrue(book.shown().first().byLucia)
        assertEquals("t1", book.entry(a).base)
        assertTrue(book.uploads(null).isEmpty())
    }

    @Test fun `뒤에 바뀐 것만 읽어 합친다 - 고친 글은 앞으로, 뗀 메모는 사라진다`() {
        val book = synced().merged(NoteList(4, listOf(wire(a, "우유 두 팩", "t3", by = "lucia"), wire(b, "달걀", "t4", removed = true))), full = false, editing = null)
        assertEquals(4, book.rev)
        assertEquals(listOf("우유 두 팩"), book.texts())
        assertEquals("t3", book.entry(a).base)
    }

    @Test fun `모르는 메모의 묘비와 꼴이 틀린 id는 버린다 - 모르는 색은 노랑이다`() {
        val book = NoteBook().merged(
            NoteList(3, listOf(wire(a, "지운 것", "t1", removed = true), wire("N-BAD", "x", "t2"), wire("../etc", "x", "t3"), wire(b, "보라", "t4", color = "purple"))),
            full = true, editing = null,
        )
        assertEquals(listOf("보라"), book.texts())
        assertEquals(Notes.DEFAULT_COLOR, book.entry(b).color)
    }

    @Test fun `전부 읽었는데 답에 없는 메모는 버린다 - 아직 올리지 못한 것은 남긴다`() {
        val book = synced().written(c, "새 메모", "blue")
            .merged(NoteList(9, listOf(wire(a, "우유", "t1"))), full = true, editing = null)
        assertEquals(listOf("새 메모", "우유"), book.texts())
    }

    @Test fun `내가 올린 것이 되돌아오면 아무것도 바꾸지 않는다`() {
        val before = synced()
        val after = before.merged(NoteList(2, listOf(wire(a, "우유", "t1"))), full = false, editing = null)
        assertEquals(before, after)
    }

    // ------------------------------------------------------------------ 기기에서 바꾸기

    @Test fun `새 메모는 base 없이 올린다 - 받아들여지면 판이 하나 늘고 더 올릴 것이 없다`() {
        var book = synced().written(c, "세탁소", "pink")
        val up = book.uploads(null).single()
        assertEquals(c, up.id)
        assertNull(up.base)
        book = book.putDone(up, NotePut(false, wire(c, "세탁소", "t3", color = "pink"), rev = 3)) { error("충돌이 아니다") }
        assertEquals(3, book.rev)
        assertEquals("t3", book.entry(c).base)
        assertTrue(book.uploads(null).isEmpty())
    }

    @Test fun `그사이 다른 것도 바뀌었으면 판을 건너뛰지 않는다 - 다시 읽어야 한다`() {
        var book = synced().written(a, "우유 세 팩", "yellow")
        val up = book.uploads(null).single()
        assertEquals("t1", up.base)
        book = book.putDone(up, NotePut(false, wire(a, "우유 세 팩", "t9"), rev = 5)) { error("충돌이 아니다") }
        assertEquals(2, book.rev)
        assertEquals("t9", book.entry(a).base)
    }

    @Test fun `글을 고친 메모는 앞으로 오고 색만 바꾼 메모는 제자리다`() {
        assertEquals(listOf("우유 두 팩", "달걀"), synced().written(a, "우유 두 팩", "yellow").texts())
        val recolored = synced().written(a, "우유", "green")
        assertEquals(listOf("달걀", "우유"), recolored.texts())
        assertTrue(recolored.entry(a).dirty)
        assertFalse(recolored.entry(a).edited)
    }

    @Test fun `바뀐 것이 없으면 올리지 않는다`() {
        assertTrue(synced().written(a, "우유", "yellow").uploads(null).isEmpty())
    }

    @Test fun `마흔 장이 차면 더 만들지 않는다 - 있는 메모는 고칠 수 있다`() {
        var book = NoteBook()
        repeat(Notes.MAX_NOTES) { book = book.written("n-%06d".format(it), "메모 $it", "yellow") }
        assertEquals(Notes.MAX_NOTES, book.liveCount)
        assertEquals(Notes.MAX_NOTES, book.written(c, "하나 더", "yellow").liveCount)
        assertEquals("고침", book.written("n-000003", "고침", "yellow").shown().first().text)
    }

    @Test fun `올린 적 없는 메모를 떼면 그냥 사라지고, 올린 메모는 알릴 때까지 묘비로 남는다`() {
        assertTrue(NoteBook().written(c, "잠깐", "yellow").removed(c).entries.isEmpty())
        var book = synced().removed(a)
        assertEquals(listOf("달걀"), book.texts())
        val up = book.uploads(null).single()
        assertTrue(up.gone)
        book = book.removeDone(a, rev = 3)
        assertEquals(1, book.entries.size)
        assertEquals(3, book.rev)
    }

    @Test fun `올리는 사이 또 고쳤으면 새 base로 한 번 더 올린다`() {
        var book = synced().written(a, "우유 두 팩", "yellow")
        val up = book.uploads(null).single()
        book = book.written(a, "우유 세 팩", "yellow")
        book = book.putDone(up, NotePut(false, wire(a, "우유 두 팩", "t3"), rev = 3)) { error("충돌이 아니다") }
        val again = book.uploads(null).single()
        assertEquals("우유 세 팩", again.text)
        assertEquals("t3", again.base)
    }

    @Test fun `데몬이 받지 않은 메모는 기기에 남고 다시 고치거나 다시 연결할 때까지 올리지 않는다`() {
        val refused = synced().written(c, "마흔한 번째", "yellow").refused(c)
        assertEquals("마흔한 번째", refused.texts().first())
        assertTrue(refused.uploads(null).isEmpty())
        assertEquals(1, refused.retried().uploads(null).size)
        assertEquals(1, refused.written(c, "고쳐 씀", "yellow").uploads(null).size)
    }

    // ------------------------------------------------------------------ 충돌

    @Test fun `충돌 - 글을 고친 것이면 데몬의 메모를 받고 기기의 글은 새 메모로 남긴다`() {
        var book = synced().written(a, "우유 두 팩", "yellow")
        val up = book.uploads(null).single()
        book = book.putDone(up, NotePut(true, wire(a, "우유는 샀어요", "t7", by = "lucia"))) { c }
        assertEquals(listOf("우유 두 팩", "우유는 샀어요", "달걀"), book.texts())
        assertEquals("t7", book.entry(a).base)
        assertFalse(book.entry(a).dirty)
        // 기기의 글은 새 id로 base 없이 올라간다.
        val mine = book.uploads(null).single()
        assertEquals(c, mine.id)
        assertNull(mine.base)
        assertEquals(2, book.rev)
    }

    @Test fun `충돌 - 색만 바꾼 것이면 데몬의 것을 그대로 받는다`() {
        var book = synced().written(a, "우유", "green")
        book = book.putDone(book.uploads(null).single(), NotePut(true, wire(a, "우유는 샀어요", "t7", color = "blue"))) { error("새 메모를 만들지 않는다") }
        assertEquals(listOf("달걀", "우유는 샀어요"), book.texts())
        assertEquals("blue", book.entry(a).color)
        assertTrue(book.uploads(null).isEmpty())
    }

    @Test fun `충돌 - 고친 글이 데몬의 글과 같으면 메모가 둘이 되지 않는다`() {
        var book = synced().written(a, "우유 두 팩", "yellow")
        book = book.putDone(book.uploads(null).single(), NotePut(true, wire(a, "우유 두 팩", "t7"))) { error("새 메모를 만들지 않는다") }
        assertEquals(listOf("우유 두 팩", "달걀"), book.texts())
        assertTrue(book.uploads(null).isEmpty())
    }

    @Test fun `충돌 - 다른 기기가 뗀 메모의 글을 고쳤으면 그 글은 새 메모로 남는다`() {
        var book = synced().written(a, "우유 두 팩", "yellow")
        book = book.putDone(book.uploads(null).single(), NotePut(true, wire(a, "우유", "t7", removed = true))) { c }
        assertEquals(listOf("우유 두 팩", "달걀"), book.texts())
        assertEquals(c, book.uploads(null).single().id)
        assertTrue(book.entries.none { it.id == a })
    }

    @Test fun `올리지 못한 메모는 데몬에서 온 것으로 덮지 않는다 - 올릴 때 충돌로 푼다`() {
        val book = synced().written(a, "우유 두 팩", "yellow")
            .merged(NoteList(3, listOf(wire(a, "우유는 샀어요", "t7"))), full = false, editing = null)
        assertEquals("우유 두 팩", book.entry(a).text)
        assertEquals("t1", book.uploads(null).single().base)
    }

    // ------------------------------------------------------------------ 고치는 중

    @Test fun `고치는 중인 메모는 올리지도 덮지도 않는다 - 다 고치면 그사이 온 것을 받는다`() {
        // 고치는 동안 데몬에서 그 메모가 바뀌었다.
        var book = synced().merged(NoteList(3, listOf(wire(a, "우유는 샀어요", "t7", by = "lucia"))), full = false, editing = a)
        assertEquals("우유", book.entry(a).text)
        assertEquals(3, book.rev)
        // 고친 것이 없이 닫으면 데몬의 것이 보인다.
        assertEquals("우유는 샀어요", book.released(a).entry(a).text)
        // 글을 고치고 닫으면 올릴 때 충돌로 풀린다(기기의 글도 남는다).
        book = book.written(a, "우유 두 팩", "yellow")
        assertTrue(book.uploads(editing = a).isEmpty())
        book = book.released(a)
        val up = book.uploads(null).single()
        assertEquals("t1", up.base)
        book = book.putDone(up, NotePut(true, wire(a, "우유는 샀어요", "t7", by = "lucia"))) { c }
        assertEquals(listOf("우유 두 팩", "우유는 샀어요", "달걀"), book.texts())
    }

    @Test fun `고치는 중에 다른 기기가 뗀 메모 - 고친 것이 없으면 닫을 때 사라진다`() {
        val book = synced().merged(NoteList(3, listOf(wire(a, "우유", "t7", removed = true))), full = false, editing = a)
        assertEquals(listOf("달걀", "우유"), book.texts())
        assertEquals(listOf("달걀"), book.released(a).texts())
    }

    // ------------------------------------------------------------------ 값의 꼴

    @Test fun `id와 글의 꼴`() {
        assertTrue(Notes.usableId("n-7a89a834b9"))
        assertTrue(Notes.usableId(Notes.newId()))
        for (bad in listOf("n-abc", "n-ABCDEF", "x-abcdef", "n-abcdef/..", "n-" + "a".repeat(17), "")) assertFalse(bad, Notes.usableId(bad))
        assertFalse(Notes.writable("  \n "))
        assertTrue(Notes.writable("가".repeat(Notes.MAX_TEXT)))
        assertFalse(Notes.writable("가".repeat(Notes.MAX_TEXT + 1)))
        // 문자 수로 센다: 짝을 이루는 문자를 가르지 않는다.
        val pair = "🌸"
        assertEquals(Notes.MAX_TEXT, Notes.length(Notes.clip(pair.repeat(Notes.MAX_TEXT + 5))))
        assertEquals(Notes.MAX_TEXT * 2, Notes.clip(pair.repeat(Notes.MAX_TEXT + 5)).length)
    }
}
