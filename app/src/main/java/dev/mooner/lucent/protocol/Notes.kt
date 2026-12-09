package dev.mooner.lucent.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** 메모(사양 6.8, 12.7, 결정 0066)의 메서드 이름과 한도, 값의 꼴. */
object Notes {
    const val LIST = "notes.list"
    const val PUT = "notes.put"
    const val REMOVE = "notes.remove"

    /** 살아 있는 메모는 40장까지다(뗀 것은 세지 않는다). */
    const val MAX_NOTES = 40

    /** 글은 1~2000자다. 문자 수로 센다([length]). */
    const val MAX_TEXT = 2000

    const val DEFAULT_COLOR = "yellow"

    /** 고를 수 있는 색. 차례는 화면의 색 단추 차례다. */
    val COLORS = listOf(DEFAULT_COLOR, "pink", "blue", "green", "white")

    const val BY_LUCIA = "lucia"
    const val BY_USER = "user"

    /** 이 데몬이 메모를 맡는가. `welcome.methods`에 메서드 셋이 다 있을 때만 맞춘다(없으면 메모의 자리도 보이지 않는다). */
    fun available(welcome: Welcome?): Boolean = welcome != null && listOf(LIST, PUT, REMOVE).all(welcome::canCall)

    private val ID = Regex("^n-[a-z0-9]{6,16}$")

    fun usableId(id: String): Boolean = ID.matches(id)

    /** 모르는 색은 데몬과 같이 노랑으로 받는다. */
    fun color(value: String): String = if (value in COLORS) value else DEFAULT_COLOR

    fun length(text: String): Int = text.codePointCount(0, text.length)

    /** 올릴 수 있는 글인가: 공백뿐이 아니고 2000자 안이다. 데몬은 글을 고쳐 쓰지 않으므로 앱도 다듬지 않는다. */
    fun writable(text: String): Boolean = text.isNotBlank() && length(text) <= MAX_TEXT

    /** 2000자를 넘는 뒤를 자른다(붙여 넣은 글). 짝을 이루는 문자를 가르지 않는다. */
    fun clip(text: String): String =
        if (length(text) <= MAX_TEXT) text else text.substring(0, text.offsetByCodePoints(0, MAX_TEXT))

    private const val ID_CHARS = "0123456789abcdefghijklmnopqrstuvwxyz"

    /** 앱이 만드는 메모의 id: `n-` 다음에 영문 소문자·숫자 12자. */
    fun newId(random: Random = Random.Default): String =
        "n-" + String(CharArray(12) { ID_CHARS[random.nextInt(ID_CHARS.length)] })
}

/** 데몬의 메모 한 장(6.8). [updatedAt]은 뜻을 읽지 않고 `base`로 되돌려 보내는 데만 쓴다. */
@Serializable
data class WireNote(
    val id: String = "",
    val text: String = "",
    val color: String = Notes.DEFAULT_COLOR,
    @SerialName("updated_at") val updatedAt: String = "",
    val by: String = Notes.BY_USER,
    val removed: Boolean = false,
)

/** `notes.list`의 답. [rev]는 지금의 판이다. */
@Serializable
data class NoteList(val rev: Long = 0, val notes: List<WireNote> = emptyList())

/** `notes.put`의 답. 충돌은 오류가 아니라 답이다: [conflict]면 [note]는 데몬의 지금 메모이고 [rev]는 없다. */
@Serializable
data class NotePut(val conflict: Boolean = false, val note: WireNote? = null, val rev: Long? = null)

/** `notes.remove`의 답. 모르는 id나 이미 뗀 메모도 `ok`이고, 그때는 판이 그대로다. */
@Serializable
data class NoteRemoved(val ok: Boolean = false, val rev: Long? = null)
