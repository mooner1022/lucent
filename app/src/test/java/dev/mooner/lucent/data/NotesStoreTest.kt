package dev.mooner.lucent.data

import dev.mooner.lucent.protocol.NoteList
import dev.mooner.lucent.protocol.NotePut
import dev.mooner.lucent.protocol.NoteRemoved
import dev.mooner.lucent.protocol.Notes
import dev.mooner.lucent.protocol.WireNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/** 메모의 기기 쪽 사본을 데몬과 맞추는 일(사양 6.8, 12.7). 맞추는 규칙 자체는 [NoteBookTest]가 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotesStoreTest {

    @get:Rule val folder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var file: File
    private val daemon = Daemon()
    private var ids = 0

    /** 사양대로 구는 작은 데몬: 판은 하나씩 늘고, `updated_at`은 고칠 때마다 달라진다. */
    private class Daemon : NotesStore.Remote {
        val notes = LinkedHashMap<String, WireNote>()
        private val changedAt = HashMap<String, Long>()
        var rev = 0L
        var down = false
        /** 부른 것들: `list:since`, `put:id:base`, `remove:id`. */
        val calls = CopyOnWriteArrayList<String>()
        var refuse: (String) -> Boolean = { false }

        @Synchronized fun set(id: String, text: String, by: String = "lucia", color: String = "blue", removed: Boolean = false) {
            rev++
            notes[id] = WireNote(id, text, color, "t$rev", by, removed)
            changedAt[id] = rev
        }

        override suspend fun list(since: Long?): NoteList = synchronized(this) {
            calls += "list:$since"
            if (down) throw IOException("닿지 않음")
            NoteList(rev, notes.values.filter { since == null || changedAt.getValue(it.id) > since })
        }

        override suspend fun put(id: String, text: String, color: String, base: String?): NotePut = synchronized(this) {
            calls += "put:$id:$base"
            if (down) throw IOException("닿지 않음")
            if (refuse(id)) throw NotesStore.Refused()
            val now = notes[id]
            if (now != null && now.updatedAt != base) NotePut(conflict = true, note = now)
            else {
                set(id, text, by = "user", color = color)
                NotePut(conflict = false, note = notes[id], rev = rev)
            }
        }

        override suspend fun remove(id: String): NoteRemoved = synchronized(this) {
            calls += "remove:$id"
            if (down) throw IOException("닿지 않음")
            val now = notes[id]?.takeIf { !it.removed }
            if (now != null) set(id, now.text, by = now.by, color = now.color, removed = true)
            NoteRemoved(ok = true, rev = rev)
        }

        fun live() = notes.values.filter { !it.removed }.map { it.text }.toSet()
        fun puts() = calls.filter { it.startsWith("put:") }
    }

    @Before fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        file = File(folder.root, NotesStore.FILE)
        daemon.set("n-seed01", "우유 사기", by = "user", color = "yellow")
        daemon.set("n-seed02", "치과 예약", by = "lucia")
    }

    @After fun tearDown() = scope.cancel()

    private fun store() = NotesStore(file, scope, daemon, settleMs = 30, newId = { "n-new%03d".format(++ids) })

    private fun await(what: String, check: () -> Boolean) = runBlocking {
        try {
            withTimeout(5_000) { while (!check()) delay(10) }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("기다렸지만 되지 않음: $what")
        }
    }

    private fun NotesStore.texts() = notes.value.map { it.text }

    @Test fun `연결하면 읽고, 그 뒤로는 바뀐 것만 읽는다`() {
        val store = store()
        store.connected(true)
        await("처음 읽기") { store.texts() == listOf("치과 예약", "우유 사기") }
        assertTrue(store.notes.value.first().byLucia)
        assertEquals(listOf("list:null"), daemon.calls.toList())

        daemon.set("n-seed03", "택배 찾기")
        store.changed(daemon.rev)
        await("프레임 뒤 읽기") { store.texts().firstOrNull() == "택배 찾기" }
        assertEquals("list:2", daemon.calls.last())
        // 아는 판을 다시 알리면 읽지 않는다.
        val before = daemon.calls.size
        store.changed(daemon.rev)
        runBlocking { delay(100) }
        assertEquals(before, daemon.calls.size)
    }

    @Test fun `메모를 맡지 않는 데몬이면 아무것도 부르지 않는다`() {
        val store = store()
        store.connected(false)
        store.write(store.freshId(), "혼자 쓴 메모", "pink")
        runBlocking { delay(150) }
        assertTrue(daemon.calls.isEmpty())
        assertFalse(store.available.value)
        assertEquals(listOf("혼자 쓴 메모"), store.texts())
    }

    @Test fun `쓴 것은 바로 보이고 잠깐 뒤에 올라간다 - 내가 올린 것은 다시 읽지 않는다`() {
        val store = store()
        store.connected(true)
        await("처음 읽기") { store.texts().size == 2 }
        val id = store.freshId()
        store.write(id, "새 메모", "green")
        assertEquals("새 메모", store.texts().first())
        await("올리기") { "새 메모" in daemon.live() }
        assertEquals(listOf("put:$id:null"), daemon.puts())
        // 올린 앱도 프레임을 받는다. 판이 이미 아는 것이라 다시 읽지 않는다.
        val before = daemon.calls.size
        store.changed(daemon.rev)
        runBlocking { delay(100) }
        assertEquals(before, daemon.calls.size)

        store.remove(id)
        await("떼기") { "새 메모" !in daemon.live() }
        assertEquals(2, store.texts().size)
    }

    @Test fun `글을 비우면 메모를 뗀다`() {
        val store = store()
        store.connected(true)
        await("처음 읽기") { store.texts().size == 2 }
        store.write("n-seed01", "  ", "yellow")
        assertEquals(listOf("치과 예약"), store.texts())
        await("떼기") { daemon.live() == setOf("치과 예약") }
    }

    @Test fun `고치는 중인 메모는 올리지도 덮지도 않는다 - 다 고치면 올리고, 충돌하면 두 글이 다 남는다`() {
        val store = store()
        store.connected(true)
        await("처음 읽기") { store.texts().size == 2 }

        store.editing("n-seed01")
        store.write("n-seed01", "우유 두 팩 사기", "yellow")
        // 그사이 루시아가 같은 메모를 고쳤다.
        daemon.set("n-seed01", "우유는 샀어요")
        store.changed(daemon.rev)
        runBlocking { delay(200) }
        assertTrue("고치는 중에는 올리지 않는다", daemon.puts().isEmpty())
        assertEquals("우유 두 팩 사기", store.notes.value.first { it.id == "n-seed01" }.text)

        store.editing(null)
        await("충돌을 풀고 올리기") { daemon.live() == setOf("우유는 샀어요", "우유 두 팩 사기", "치과 예약") }
        assertEquals(setOf("우유는 샀어요", "우유 두 팩 사기", "치과 예약"), store.texts().toSet())
        // 낡은 base로 한 번, 새 id로 base 없이 한 번.
        assertEquals(listOf("put:n-seed01:t1", "put:n-new001:null"), daemon.puts())
    }

    @Test fun `닿지 못한 것은 기기에 남았다가 다시 연결될 때 올라간다 - 앱을 다시 켜도 남는다`() {
        val first = store()
        first.connected(true)
        await("처음 읽기") { first.texts().size == 2 }
        daemon.down = true
        val id = first.freshId()
        first.write(id, "끊긴 동안 쓴 메모", "white")
        await("올려 보기") { daemon.puts().isNotEmpty() }
        await("파일에 적기") { file.isFile && "끊긴 동안 쓴 메모" in file.readText() }
        scope.cancel()

        // 앱을 다시 켰다.
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        daemon.down = false
        daemon.calls.clear()
        val second = store()
        await("되살리기") { second.texts().firstOrNull() == "끊긴 동안 쓴 메모" }
        second.connected(true)
        await("다시 올리기") { "끊긴 동안 쓴 메모" in daemon.live() }
        assertEquals("list:2", daemon.calls.first())
    }

    @Test fun `데몬이 받지 않은 메모는 되풀이해 올리지 않는다`() {
        daemon.refuse = { it.startsWith("n-new") }
        val store = store()
        store.connected(true)
        await("처음 읽기") { store.texts().size == 2 }
        store.write(store.freshId(), "마흔한 번째", "yellow")
        await("올려 보기") { daemon.puts().size == 1 }
        store.changed(daemon.rev + 1)
        runBlocking { delay(200) }
        assertEquals(1, daemon.puts().size)
        assertEquals("마흔한 번째", store.texts().first())
    }

    @Test fun `판이 거꾸로 가면 전부 다시 읽어 맞춘다`() {
        val store = store()
        store.connected(true)
        await("처음 읽기") { store.texts().size == 2 }
        // 데몬의 메모가 새로 만들어졌다(다른 데몬, 초기화).
        daemon.notes.clear()
        daemon.rev = 0
        daemon.set("n-other1", "다른 메모")
        store.connected(true)
        await("다시 맞추기") { store.texts() == listOf("다른 메모") }
        assertEquals(listOf("list:2", "list:null"), daemon.calls.takeLast(2))
    }

    @Test fun `연결을 해제하면 기기의 메모를 지운다`() {
        val store = store()
        store.connected(true)
        await("처음 읽기") { store.texts().size == 2 }
        await("파일에 적기") { file.isFile }
        runBlocking { store.clear() }
        assertTrue(store.texts().isEmpty())
        assertFalse(store.available.value)
        assertNull(store.notes.value.firstOrNull())
    }

    @Test fun `쓸 수 없는 id로는 아무것도 하지 않는다`() {
        val store = store()
        store.write("../../etc", "x", "yellow")
        assertTrue(store.texts().isEmpty())
        assertTrue(Notes.usableId(store.freshId()))
    }
}
