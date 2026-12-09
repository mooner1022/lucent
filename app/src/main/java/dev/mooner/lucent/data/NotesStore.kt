package dev.mooner.lucent.data

import android.util.Log
import dev.mooner.lucent.protocol.LucentJson
import dev.mooner.lucent.protocol.NoteList
import dev.mooner.lucent.protocol.NotePut
import dev.mooner.lucent.protocol.NoteRemoved
import dev.mooner.lucent.protocol.Notes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 메모(스티커 메모)의 기기 쪽 사본(사양 6.8, 12.7, 결정 0066). 데몬도 같은 메모를 가지며, 여기서 둘을 맞춘다. 맞추는 규칙은
 * [NoteBook]에 있고, 여기는 부르고 적어 두는 일만 한다.
 *
 * - 화면은 [notes]를 보고, [write]·[remove]로 바꾼다. 바꾼 것은 바로 보이고 파일에 적히며, 잠깐([settleMs]) 모았다가 올린다.
 *   연결이 없으면 다음에 연결될 때 올린다.
 * - **고치는 중인 메모는 올리지도 덮지도 않는다**([editing]). 다 고치면(시트를 닫으면) 그때 올린다.
 * - 읽는 때: 연결할 때([connected])와 `notes` 프레임이 아는 판보다 큰 판을 알릴 때([changed]). 마지막으로 읽은 판 뒤의 것만 읽는다.
 * - 메모를 맡지 않는 데몬이면([available]이 false) 아무것도 부르지 않는다. 메모의 자리도 보이지 않는다.
 * - 메모의 글은 사용자의 내용이다. 로그에 남기지 않는다.
 */
class NotesStore(
    private val file: File,
    private val scope: CoroutineScope,
    private val remote: Remote,
    private val settleMs: Long = SETTLE_MS,
    private val newId: () -> String = { Notes.newId() },
) {
    /** 데몬을 부르는 길. 닿지 못했거나 잠깐의 오류면 아무 예외나 던진다(다음에 다시 한다). */
    interface Remote {
        suspend fun list(since: Long?): NoteList

        /** 데몬이 받지 않으면(`bad_params`) [Refused]를 던진다. */
        suspend fun put(id: String, text: String, color: String, base: String?): NotePut

        suspend fun remove(id: String): NoteRemoved
    }

    /** 데몬이 이 메모를 받지 않았다. 다시 올려도 같으므로 고칠 때까지 두어 둔다. */
    class Refused : Exception()

    private val book = MutableStateFlow(NoteBook())

    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    /** 보일 메모들. 가장 최근에 바뀐 것이 앞이다. */
    val notes: StateFlow<List<Note>> = _notes.asStateFlow()

    private val _available = MutableStateFlow(false)
    /** 지금의 데몬이 메모를 맡는가. */
    val available: StateFlow<Boolean> = _available.asStateFlow()

    /** 지금 고치는 중인 메모. */
    @Volatile private var editing: String? = null

    /** 연결한 뒤 아직 읽지 못했다. */
    @Volatile private var fresh = false

    /** `notes` 프레임이 알린 가장 큰 판. */
    @Volatile private var announced = 0L

    private val wake = Channel<Unit>(Channel.CONFLATED)
    /** 파일에 적는 차례. 늘 가장 새 것을 적는다. */
    private val saves = Channel<Unit>(Channel.CONFLATED).also { queue ->
        scope.launch(Dispatchers.IO) {
            for (signal in queue) {
                runCatching {
                    val part = File(file.path + ".part")
                    part.writeText(LucentJson.encodeToString(NoteBook.serializer(), book.value))
                    if (!part.renameTo(file)) part.delete()
                }
            }
        }
    }

    private var settle: Job? = null
    private val restore: Job

    init {
        restore = scope.launch(Dispatchers.IO) {
            val saved = runCatching { LucentJson.decodeFromString(NoteBook.serializer(), file.readText()) }.getOrNull() ?: return@launch
            // 읽는 사이 화면이 무엇을 바꿨을 리는 없지만, 그랬다면 그쪽을 남긴다.
            if (book.compareAndSet(NoteBook(), saved.copy(entries = saved.entries.filter { Notes.usableId(it.id) }))) publish()
        }
        scope.launch {
            restore.join()
            for (signal in wake) {
                try {
                    pass()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "메모를 맞추지 못함: ${e::class.simpleName}")
                }
            }
        }
    }

    // ------------------------------------------------------------------ 화면이 부르는 것

    /** 새 메모에 쓸 id. 글을 쓰고 [write]를 불러야 메모가 생긴다. */
    fun freshId(): String = newId()

    /** 메모를 더 붙일 수 있는가(40장까지). */
    val full: Boolean get() = book.value.liveCount >= Notes.MAX_NOTES

    /**
     * 고치기 시작했다([id])·다 고쳤다(null). 고치는 동안에는 그 메모를 올리지도, 데몬의 것으로 덮지도 않는다. 다 고치면 그사이
     * 온 것을 받고 바로 올린다.
     */
    fun editing(id: String?) {
        val before = editing
        if (before == id) return
        editing = id
        if (before != null) {
            change { it.released(before) }
            wake.trySend(Unit)
        }
    }

    /** 쓰거나 고친다. 없던 [id]면 새 메모다. 글이 비면 메모를 뗀다(빈 메모는 둘 수 없다). */
    fun write(id: String, text: String, color: String) {
        if (!Notes.usableId(id)) return
        if (text.isBlank()) return remove(id)
        change { it.written(id, Notes.clip(text), Notes.color(color)) }
        soon()
    }

    fun remove(id: String) {
        change { it.removed(id) }
        soon()
    }

    // ------------------------------------------------------------------ 허브가 부르는 것

    /** 연결됐다(`welcome`). [available]은 이 데몬이 메모를 맡는가다. */
    fun connected(available: Boolean) {
        _available.value = available
        if (!available) return
        fresh = true
        change { it.retried() }
        wake.trySend(Unit)
    }

    /** `notes` 프레임: 메모의 판이 [rev]가 됐다. 아는 판보다 클 때만 다시 읽는다(내가 올린 것이면 이미 안다). */
    fun changed(rev: Long) {
        // 판을 읽을 수 없는 알림(0 이하)이면 무엇이 바뀌었는지 모르므로 목록을 다시 읽는다.
        if (rev <= 0) fresh = true else if (rev > announced) announced = rev
        wake.trySend(Unit)
    }

    /** 연결을 해제했거나 다른 데몬으로 바꿨다: 기기의 메모를 지운다. */
    suspend fun clear() {
        restore.join()
        settle?.cancel()
        editing = null
        fresh = false
        announced = 0
        _available.value = false
        book.value = NoteBook()
        publish()
        withContext(Dispatchers.IO) { file.delete() }
    }

    // ------------------------------------------------------------------ 맞추기

    /** 한 번 맞춘다: 읽을 것이 있으면 읽고, 올릴 것을 올린다. */
    private suspend fun pass() {
        if (!_available.value) return
        if (fresh || announced > book.value.rev) {
            val since = book.value.rev.takeIf { it > 0 }
            var list = remote.list(since)
            // 판이 거꾸로 갔다(데몬의 메모가 새로 만들어졌다): 전부 다시 읽어 맞춘다.
            val full = since == null || list.rev < since
            if (since != null && full) list = remote.list(null)
            change { it.merged(list, full, editing) }
            fresh = false
            if (announced < list.rev) announced = list.rev
        }
        // 충돌을 풀면 새로 올릴 것이 생긴다. 몇 번 더 돈다.
        repeat(UPLOAD_ROUNDS) {
            val pending = book.value.uploads(editing)
            if (pending.isEmpty()) return
            for (entry in pending) {
                try {
                    if (entry.gone) {
                        val done = remote.remove(entry.id)
                        change { it.removeDone(entry.id, done.rev) }
                    } else {
                        val done = remote.put(entry.id, entry.text, entry.color, entry.base)
                        change { it.putDone(entry, done, newId) }
                    }
                } catch (e: Refused) {
                    change { it.refused(entry.id) }
                }
            }
        }
    }

    /** 기기에서 바꾼 것은 잠깐 모았다가 올린다. */
    private fun soon() {
        settle?.cancel()
        settle = scope.launch {
            delay(settleMs)
            wake.trySend(Unit)
        }
    }

    private fun change(step: (NoteBook) -> NoteBook) {
        val before = book.value
        book.update(step)
        if (book.value !== before) publish()
    }

    /** 화면에 알리고 파일에 적는다. */
    private fun publish() {
        _notes.value = book.value.shown()
        saves.trySend(Unit)
    }

    companion object {
        private const val TAG = "NotesStore"
        const val FILE = "notes.json"
        private const val SETTLE_MS = 1_000L
        private const val UPLOAD_ROUNDS = 3
    }
}
