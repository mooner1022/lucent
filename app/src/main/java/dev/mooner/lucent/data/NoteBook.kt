package dev.mooner.lucent.data

import dev.mooner.lucent.protocol.NoteList
import dev.mooner.lucent.protocol.NotePut
import dev.mooner.lucent.protocol.Notes
import dev.mooner.lucent.protocol.WireNote
import kotlinx.serialization.Serializable

/** 화면에 보이는 메모 한 장. */
data class Note(val id: String, val text: String, val color: String, val byLucia: Boolean)

/**
 * 기기에 둔 메모 한 장.
 *
 * - [base]: 이 메모에 대해 데몬이 마지막으로 준 `updated_at`. 올린 적이 없으면 null이다.
 * - [dirty]: 기기에서 바꿔 아직 올리지 못했다. [edited]는 그 가운데 글을 고친 것이다(색만 바꾼 것과 충돌을 달리 푼다).
 * - [gone]: 기기에서 뗐고 아직 데몬에 알리지 못했다. 화면에는 보이지 않는다.
 * - [stuck]: 데몬이 받지 않았다(`bad_params`: 40장이 찼다 등). 다시 고치거나 다시 연결할 때까지 올리지 않는다.
 */
@Serializable
data class NoteEntry(
    val id: String,
    val text: String,
    val color: String = Notes.DEFAULT_COLOR,
    val by: String = Notes.BY_USER,
    val base: String? = null,
    val dirty: Boolean = false,
    val edited: Boolean = false,
    val gone: Boolean = false,
    val stuck: Boolean = false,
)

/**
 * 메모의 기기 쪽 사본과, 그것을 데몬과 맞추는 규칙(사양 6.8, 12.7). 값을 바꾸지 않는 순수한 셈이라 그대로 시험한다
 * (부르고 적어 두는 일은 [NotesStore]).
 *
 * - [entries]의 차례가 화면의 차례다: 가장 최근에 바뀐 것이 앞이다. 데몬의 시각은 읽지 않는다.
 * - [rev]는 마지막으로 읽은 판이다. 그 뒤에 바뀐 것만 다시 읽는다.
 * - **고치는 중인 메모는 덮지 않는다.** 그동안 데몬에서 온 것은 [held]에 두었다가 다 고치면 푼다([released]).
 * - **충돌하면 어느 쪽 글도 잃지 않는다.** 데몬의 메모를 받고, 기기에서 글을 고친 것이면 그 글을 새 id의 메모로 남긴다.
 *   색만 바꾼 것이면 데몬의 것을 그대로 받는다.
 */
@Serializable
data class NoteBook(
    val rev: Long = 0,
    val entries: List<NoteEntry> = emptyList(),
    val held: Map<String, WireNote> = emptyMap(),
) {
    /** 화면에 보일 메모들. */
    fun shown(): List<Note> = entries.filter { !it.gone }.map { Note(it.id, it.text, it.color, it.by == Notes.BY_LUCIA) }

    val liveCount: Int get() = entries.count { !it.gone }

    private fun find(id: String) = entries.firstOrNull { it.id == id }

    // ------------------------------------------------------------------ 기기에서 바꾼 것

    /**
     * 기기에서 쓰거나 고쳤다. 없던 id면 새 메모다(40장이 찼으면 만들지 않는다). 바뀐 것이 없으면 그대로다. 글이 비었는지는
     * 부르는 쪽이 본다([NotesStore.write]).
     */
    fun written(id: String, text: String, color: String): NoteBook {
        val now = find(id)
        if (now == null) {
            if (liveCount >= Notes.MAX_NOTES) return this
            return copy(entries = listOf(NoteEntry(id, text, color, dirty = true, edited = true)) + entries)
        }
        if (now.gone || (now.text == text && now.color == color)) return this
        val next = now.copy(text = text, color = color, by = Notes.BY_USER, dirty = true, edited = now.edited || now.text != text, stuck = false)
        // 글을 고친 메모는 앞으로 온다. 색만 바꾼 것은 제자리다.
        return if (now.text != text) copy(entries = listOf(next) + entries.filter { it.id != id }) else replaced(id, next)
    }

    /** 기기에서 뗐다. 올린 적이 없는 메모는 그냥 버리고, 올린 것은 데몬에 알릴 때까지 묘비로 둔다. */
    fun removed(id: String): NoteBook {
        val now = find(id) ?: return this
        val left = if (now.base == null) entries.filter { it.id != id } else entries.map { if (it.id == id) it.copy(gone = true, dirty = true, stuck = false) else it }
        return copy(entries = left, held = held - id)
    }

    // ------------------------------------------------------------------ 데몬에서 읽은 것

    /**
     * `notes.list`의 답을 합친다. [full]이면 전부를 읽은 것이라, 답에 없는 메모(묘비도 지워진 것)는 버린다.
     * [editing]은 지금 고치는 중인 메모다: 덮지 않고 [held]에 둔다.
     */
    fun merged(list: NoteList, full: Boolean, editing: String?): NoteBook {
        var book = this
        for (wire in list.notes) {
            if (!Notes.usableId(wire.id)) continue
            book = if (wire.id == editing) book.copy(held = book.held + (wire.id to wire)) else book.applied(wire)
        }
        if (full) {
            val ids = list.notes.mapTo(HashSet()) { it.id }
            book = book.copy(entries = book.entries.filter { it.id in ids || it.id == editing || it.base == null || it.dirty })
        }
        return book.copy(rev = list.rev)
    }

    /** 데몬의 메모 한 장을 받는다. 기기에서 바꿔 아직 올리지 못한 것은 건드리지 않는다(올릴 때 충돌로 푼다). */
    private fun applied(wire: WireNote): NoteBook {
        val now = find(wire.id)
        return when {
            now == null -> if (wire.removed) this else copy(entries = listOf(entry(wire)) + entries)
            // 내가 올린 것이 되돌아왔다.
            wire.updatedAt == now.base -> this
            // 떼려던 메모가 이미 떼어졌다.
            now.dirty && now.gone && wire.removed -> copy(entries = entries.filter { it.id != wire.id })
            now.dirty -> this
            wire.removed -> copy(entries = entries.filter { it.id != wire.id })
            now.text == wire.text -> replaced(wire.id, entry(wire))
            else -> copy(entries = listOf(entry(wire)) + entries.filter { it.id != wire.id })
        }
    }

    /** 다 고쳤다: 고치는 동안 데몬에서 온 것이 있으면 이제 받는다(글을 고쳤으면 올릴 때 충돌로 풀린다). */
    fun released(id: String): NoteBook {
        val wire = held[id] ?: return this
        return copy(held = held - id).applied(wire)
    }

    // ------------------------------------------------------------------ 올리기

    /** 올릴 것들. 고치는 중인 메모와 데몬이 받지 않은 메모는 뺀다. 뒤에서부터(먼저 바뀐 것부터) 올린다. */
    fun uploads(editing: String?): List<NoteEntry> = entries.filter { it.dirty && !it.stuck && it.id != editing }.reversed()

    /** [sent]를 `notes.put`으로 올린 답. [newId]는 충돌했을 때 기기의 글을 남길 새 메모의 id다. */
    fun putDone(sent: NoteEntry, result: NotePut, newId: () -> String): NoteBook {
        val server = result.note?.takeIf { it.id == sent.id }
        val now = find(sent.id)
        if (!result.conflict) {
            if (server == null) return this
            // 올리는 사이 기기에서 버렸다(올린 적 없던 메모): 데몬에는 생겼으니 떼라고 알린다.
            if (now == null) return copy(entries = entries + entry(server).copy(gone = true, dirty = true)).stepped(result.rev)
            // 올리는 사이 또 바뀌었으면 새 base로 한 번 더 올린다.
            val again = now.gone || now.text != sent.text || now.color != sent.color
            val next = now.copy(base = server.updatedAt, by = if (again) now.by else server.by, dirty = again, edited = again && now.text != sent.text, stuck = false)
            return replaced(sent.id, next).stepped(result.rev)
        }
        if (server == null || now == null) return this
        return when {
            // 떼려던 메모다: 데몬의 지금 것을 base로 다시 뗀다(이미 떼어졌으면 끝이다).
            now.gone -> if (server.removed) copy(entries = entries.filter { it.id != sent.id }) else replaced(sent.id, now.copy(base = server.updatedAt))
            // 기기에서 글을 고쳤고 데몬의 글과 다르다: 데몬의 것을 받고, 기기의 글은 새 메모로 남긴다.
            now.edited && (server.removed || now.text != server.text) -> {
                val mine = NoteEntry(newId(), now.text, now.color, dirty = true, edited = true)
                copy(entries = entries.flatMap { if (it.id == sent.id) listOfNotNull(mine, entry(server).takeIf { !server.removed }) else listOf(it) })
            }
            server.removed -> copy(entries = entries.filter { it.id != sent.id })
            else -> replaced(sent.id, entry(server))
        }
    }

    /** `notes.remove`가 받아들여졌다. */
    fun removeDone(id: String, rev: Long?): NoteBook = copy(entries = entries.filter { it.id != id || !it.gone }).stepped(rev)

    /** 데몬이 받지 않았다(`bad_params`). 기기에는 남기고, 다시 고칠 때까지 올리지 않는다. */
    fun refused(id: String): NoteBook = copy(entries = entries.map { if (it.id == id) it.copy(stuck = true) else it })

    /** 다시 연결했다: 받지 않았던 것도 한 번 더 올려 본다(그사이 자리가 났을 수 있다). */
    fun retried(): NoteBook = if (entries.none { it.stuck }) this else copy(entries = entries.map { it.copy(stuck = false) })

    /** 내 고침이 만든 판이 바로 다음 판이면 그사이 다른 것이 바뀌지 않았다: 다시 읽지 않아도 된다. */
    private fun stepped(made: Long?): NoteBook = if (made != null && made == rev + 1) copy(rev = made) else this

    private fun replaced(id: String, next: NoteEntry) = copy(entries = entries.map { if (it.id == id) next else it })

    private fun entry(wire: WireNote) = NoteEntry(wire.id, wire.text, Notes.color(wire.color), wire.by, base = wire.updatedAt)
}
