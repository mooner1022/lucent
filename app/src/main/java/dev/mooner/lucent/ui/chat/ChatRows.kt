package dev.mooner.lucent.ui.chat

import dev.mooner.lucent.data.Kind
import dev.mooner.lucent.data.Sender
import dev.mooner.lucent.data.StoredItem
import dev.mooner.lucent.ui.common.Plain
import java.time.Instant
import java.time.ZoneId

/** 화면에 그리는 한 줄. 저장된 [StoredItem]에 날짜 구분선, 묶음 표시, "쓰는 중" 표시를 더한 것이다. */
sealed interface Row {
    val key: String

    /** 날짜가 바뀌는 곳의 구분선. */
    data class Day(val epochDay: Long) : Row {
        override val key get() = "day:$epochDay"
    }

    /**
     * 말(루시아의 글·파일, 내가 보낸 말). [head]는 묶음의 첫 줄에만, [time]은 묶음의 마지막 줄에만 켠다.
     * 루시아의 말은 말풍선 없이 폭을 다 쓰고, 묶음의 첫 줄 위에 머리 줄(얼굴 · 이름 · 시각)이 놓인다. 내 말은 말풍선이고
     * 묶음의 마지막 줄 아래에 시각이 놓인다. 스티커가 붙은 말([StoredItem.sticker])은 글 아래에 그림 한 장이 놓인다.
     * [actions]는 대화의 맨 끝에 놓인 루시아의 글이라는 뜻이다. 그 아래에 할 일(복사, 글 고르기)이 보인다.
     */
    data class Message(
        val item: StoredItem,
        val head: Boolean,
        val time: Boolean,
        val actions: Boolean = false,
    ) : Row {
        override val key get() = "item:${item.id}"
    }

    /**
     * 진행 안내. 잇달아 온 안내는 한 줄로 합친다: 마지막 것만 보이고 앞의 것은 눌러서 펼친다.
     * 줄의 열쇠는 묶음의 첫 안내다(안내가 더 붙어도 같은 줄로 남는다). 지나간 일의 기록이다. 지금 하는 중이라는 표시는
     * [Working]이 한다.
     */
    data class Note(val items: List<StoredItem>) : Row {
        override val key get() = "item:${items.first().id}"
        val latest: StoredItem get() = items.last()
    }

    /** [forms]는 데몬이 입력창이 있는 버튼(`form`)을 쓰는가다. 아니면 그 버튼을 그리지 않는다(`Forms.buttons`). */
    data class CardRow(val item: StoredItem, val pressing: Boolean, val forms: Boolean = false) : Row {
        override val key get() = "item:${item.id}"
    }

    /**
     * 루시아가 지금 답을 쓰거나 일하는 중이다. 대화의 맨 끝에 한 줄로 놓인다. [since]는 그 일이 시작된 때(얼마나 지났는지
     * 보인다, 모르면 null), [writing]은 답을 쓰는 중(`typing`)인가다. 아니면 진행 안내만 온 것이다(일하는 중).
     */
    data class Working(val since: Long?, val writing: Boolean) : Row {
        override val key get() = "working"
    }
}

private const val GROUP_GAP_MS = 3 * 60_000L

/**
 * 저장된 줄을 화면의 줄로 바꾼다.
 *
 * - 같은 쪽의 말이 3분 안에 이어지면 한 묶음이다. 루시아의 머리 줄은 묶음의 첫 줄, 내 말의 시각은 마지막 줄에만 보인다.
 * - `note`와 카드는 묶음을 끊는다. 잇달아 온 `note`는 한 줄로 합친다.
 * - [typing]이거나 [working]이면(루시아가 답을 쓰거나 일하는 중) 맨 끝에 "지금 하는 중" 한 줄을 붙인다. [busySince]는
 *   그 일이 시작된 때다.
 * - 루시아가 가만히 있고 대화의 맨 끝이 루시아의 글이면 그 줄에 할 일(복사, 글 고르기)을 단다.
 * - 스티커만 있는 줄(루시아의 `sticker` 프레임)도 말이다. 바로 앞의 글과 한 묶음으로 이어진다.
 * - 다른 기기에서 한 내 말은 이 기기에서 한 말과 묶이지 않는다. 묶음의 첫 줄에 그 기기가 적힌다([deviceOf]).
 */
fun buildRows(
    items: List<StoredItem>,
    typing: Boolean,
    pressing: Set<String>,
    zone: ZoneId = ZoneId.systemDefault(),
    ownConversation: String? = null,
    working: Boolean = false,
    forms: Boolean = false,
    busySince: Long? = null,
): List<Row> {
    val rows = ArrayList<Row>(items.size + 4)
    var lastDay: Long? = null

    fun isLuciaMessage(i: StoredItem) = i.sender != Sender.USER && (i.kind == Kind.TEXT || i.kind == Kind.FILES)
    fun sameGroup(a: StoredItem, b: StoredItem): Boolean = when {
        a.sender == Sender.USER && b.sender == Sender.USER ->
            a.kind != Kind.CARD && b.kind != Kind.CARD && b.at - a.at <= GROUP_GAP_MS &&
                deviceOf(a, ownConversation) == deviceOf(b, ownConversation)
        isLuciaMessage(a) && isLuciaMessage(b) ->
            b.at - a.at <= GROUP_GAP_MS && sourceOf(a, ownConversation) == sourceOf(b, ownConversation)
        else -> false
    }

    items.forEachIndexed { index, item ->
        val day = Instant.ofEpochMilli(item.at).atZone(zone).toLocalDate().toEpochDay()
        if (day != lastDay) {
            rows += Row.Day(day)
            lastDay = day
        }
        val prev = items.getOrNull(index - 1)
        val next = items.getOrNull(index + 1)
        val nextSameDay = next != null &&
            Instant.ofEpochMilli(next.at).atZone(zone).toLocalDate().toEpochDay() == day
        val startsGroup = prev == null || lastRowWasDay(rows) || !sameGroup(prev, item)
        val endsGroup = next == null || !nextSameDay || !sameGroup(item, next)

        when {
            item.kind == Kind.NOTE -> {
                val last = rows.lastOrNull()
                if (last is Row.Note) rows[rows.lastIndex] = last.copy(items = last.items + item)
                else rows += Row.Note(listOf(item))
            }
            item.kind == Kind.CARD -> rows += Row.CardRow(item, item.ref != null && item.ref in pressing, forms)
            else -> rows += Row.Message(item, head = startsGroup, time = endsGroup)
        }
    }
    if (typing || working) {
        rows += Row.Working(busySince, writing = typing)
    } else {
        // 맨 끝이 루시아의 글이면 그 말로 할 수 있는 일을 바로 아래에 둔다(앞의 말은 길게 눌러서 한다).
        val last = rows.lastOrNull() as? Row.Message
        if (last != null && isLuciaMessage(last.item) && last.item.body.isNotBlank()) rows[rows.lastIndex] = last.copy(actions = true)
    }
    return rows
}

private fun lastRowWasDay(rows: List<Row>) = rows.lastOrNull() is Row.Day

/** 앱 모두의 대화(브리핑·알림, 사양 11.1). 이 앱의 대화와 같이 본다. */
const val ALL_APPS_CONVERSATION = "app:*"

/**
 * 루시아(또는 데몬)의 말이 이 앱의 타임라인 밖에서 왔을 때의 출처. 이 앱의 말이면 null.
 *
 * 앱 대화는 기기가 여럿이어도 하나다(결정 0067): 다른 기기에서 한 말의 답도 같은 타임라인이므로 출처를 달지 않는다
 * (물음 쪽에 그 기기가 적힌다, [deviceOf]). 앱 모두의 대화(`app:*`)도 이 앱의 것이다.
 */
enum class Source { DISCORD, DAEMON }

fun sourceOf(item: StoredItem, ownConversation: String?): Source? {
    if (item.sender == Sender.DAEMON) return Source.DAEMON
    val conv = item.conversation ?: return null
    if (conv == ownConversation || conv.startsWith("app:")) return null
    return Source.DISCORD
}

/** 내 말을 한 곳이 이 기기가 아닐 때: 그 앱의 이름(`sent.from.name`), 이름을 모르는 다른 기기, Discord. */
sealed interface Device {
    data class Named(val name: String) : Device
    data object Other : Device
    data object Discord : Device
}

/** 내 말이 이 기기가 아닌 곳에서 한 것이면 그곳. 이 기기에서 했거나 알 수 없으면 null. */
fun deviceOf(item: StoredItem, ownConversation: String?): Device? {
    if (item.sender != Sender.USER) return null
    val named = item.device?.let(Plain::line)?.takeIf { it.isNotBlank() }?.let { Device.Named(it) }
    val conv = item.conversation ?: return named
    if (conv == ownConversation || conv == ALL_APPS_CONVERSATION) return null
    if (!conv.startsWith("app:")) return Device.Discord
    // 이 앱의 대화를 아직 모르면(연결 전) 이름이 있는 것만 적는다.
    return named ?: Device.Other.takeIf { ownConversation != null }
}
