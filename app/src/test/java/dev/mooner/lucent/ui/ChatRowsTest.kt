package dev.mooner.lucent.ui

import dev.mooner.lucent.data.Kind
import dev.mooner.lucent.data.Sender
import dev.mooner.lucent.data.StickerRef
import dev.mooner.lucent.data.StoredItem
import dev.mooner.lucent.protocol.Card
import dev.mooner.lucent.ui.chat.Device
import dev.mooner.lucent.ui.chat.Row
import dev.mooner.lucent.ui.chat.Source
import dev.mooner.lucent.ui.chat.buildRows
import dev.mooner.lucent.ui.chat.deviceOf
import dev.mooner.lucent.ui.chat.sourceOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ChatRowsTest {

    private val zone = ZoneId.of("Asia/Seoul")
    private var nextId = 1L

    private fun at(day: Int, hour: Int, minute: Int, second: Int = 0) =
        ZonedDateTime.of(2026, 11, day, hour, minute, second, 0, zone).toInstant().toEpochMilli()

    private fun item(
        at: Long, sender: Sender = Sender.LUCIA, kind: Kind = Kind.TEXT, body: String = "글",
        ref: String? = null, card: Card? = null, conversation: String? = null, device: String? = null,
    ) = StoredItem(
        id = nextId++, key = "k$nextId", at = at, sender = sender, kind = kind, body = body, ref = ref, card = card,
        conversation = conversation, device = device,
    )

    private fun rows(vararg items: StoredItem, typing: Boolean = false, pressing: Set<String> = emptySet()) =
        buildRows(items.toList(), typing, pressing, zone)

    @Test fun `날짜가 바뀌면 구분선이 들어간다`() {
        val r = rows(item(at(19, 23, 59)), item(at(20, 0, 1)))
        assertEquals(listOf("Day", "Message", "Day", "Message"), r.map { it::class.java.simpleName })
    }

    @Test fun `같은 쪽의 말이 3분 안에 이어지면 한 묶음이다 - 아바타는 첫 줄, 시각은 마지막 줄`() {
        val r = rows(item(at(19, 10, 0)), item(at(19, 10, 1)), item(at(19, 10, 2)))
            .filterIsInstance<Row.Message>()
        assertEquals(listOf(true, false, false), r.map { it.head })
        assertEquals(listOf(false, false, true), r.map { it.time })
    }

    @Test fun `3분을 넘기면 묶음이 갈린다`() {
        val r = rows(item(at(19, 10, 0)), item(at(19, 10, 5))).filterIsInstance<Row.Message>()
        assertEquals(listOf(true, true), r.map { it.head })
        assertEquals(listOf(true, true), r.map { it.time })
    }

    @Test fun `내 말과 루시아의 말은 묶이지 않는다`() {
        val r = rows(item(at(19, 10, 0), Sender.USER), item(at(19, 10, 0, 30), Sender.LUCIA)).filterIsInstance<Row.Message>()
        assertTrue(r.all { it.head && it.time })
    }

    @Test fun `진행 안내와 카드는 묶음을 끊는다`() {
        val r = rows(
            item(at(19, 10, 0)),
            item(at(19, 10, 0, 10), kind = Kind.NOTE, body = "찾는 중"),
            item(at(19, 10, 0, 20)),
        )
        val messages = r.filterIsInstance<Row.Message>()
        assertTrue(messages[1].head)
        assertTrue(r.any { it is Row.Note })
    }

    @Test fun `카드는 누르는 중이면 표시한다`() {
        val card = Card(tone = "pending")
        val r = rows(item(at(19, 10, 0), kind = Kind.CARD, ref = "ref-1", card = card), pressing = setOf("ref-1"))
        assertTrue(r.filterIsInstance<Row.CardRow>().single().pressing)
        val idle = rows(item(at(19, 10, 0), kind = Kind.CARD, ref = "ref-1", card = card))
        assertFalse(idle.filterIsInstance<Row.CardRow>().single().pressing)
    }

    @Test fun `쓰는 중이면 맨 끝에 붙는다`() {
        val r = rows(item(at(19, 10, 0)), typing = true)
        assertEquals(Row.Working(since = null, writing = true), r.last())
        assertFalse(rows(item(at(19, 10, 0))).any { it is Row.Working })
    }

    @Test fun `출처 표시 - 앱 대화는 기기가 달라도 하나라 없고, Discord와 데몬은 있다`() {
        val own = "app:cl-1"
        assertNull(sourceOf(item(0, conversation = own), own))
        assertNull(sourceOf(item(0, conversation = null), own))
        assertEquals(Source.DISCORD, sourceOf(item(0, conversation = "discord:dm:123"), own))
        // 다른 기기에서 한 말의 답(결정 0067)과 앱 모두의 대화(브리핑, `app:*`)도 이 앱의 타임라인이다.
        assertNull(sourceOf(item(0, conversation = "app:cl-2"), own))
        assertNull(sourceOf(item(0, conversation = "app:*"), own))
        assertEquals(Source.DAEMON, sourceOf(item(0, sender = Sender.DAEMON), own))
    }

    @Test fun `내 말을 한 곳 - 이 기기가 아니면 그 기기를 적는다`() {
        val own = "app:cl-1"
        fun mine(conversation: String?, device: String? = null) = item(0, sender = Sender.USER, conversation = conversation, device = device)
        assertNull(deviceOf(mine(null), own))
        assertNull(deviceOf(mine(own), own))
        assertNull(deviceOf(mine("app:*"), own))
        assertEquals(Device.Named("데스크톱 앱"), deviceOf(mine("app:cl-2", "데스크톱 앱"), own))
        // 기록에서 읽은 다른 기기의 말에는 이름이 없다.
        assertEquals(Device.Other, deviceOf(mine("app:cl-2"), own))
        assertEquals(Device.Discord, deviceOf(mine("discord:dm:9"), own))
        // 이 앱의 대화를 아직 모르면 이름이 있는 것만 적는다.
        assertNull(deviceOf(mine("app:cl-2"), null))
        // 이름의 이모지는 지운다(앱이 그리는 글).
        assertEquals(Device.Named("노트북"), deviceOf(mine("app:cl-2", "\uD83D\uDCBB 노트북"), own))
        // 루시아의 말에는 없다.
        assertNull(deviceOf(item(0, conversation = "app:cl-2"), own))
    }

    @Test fun `다른 기기에서 한 내 말은 이 기기의 말과 묶이지 않는다`() {
        val own = "app:cl-1"
        val r = buildRows(
            listOf(
                item(at(19, 10, 0), sender = Sender.USER, conversation = null),
                item(at(19, 10, 1), sender = Sender.USER, conversation = "app:cl-2", device = "데스크톱 앱"),
                item(at(19, 10, 2), sender = Sender.USER, conversation = "app:cl-2", device = "데스크톱 앱"),
            ),
            typing = false, pressing = emptySet(), zone = zone, ownConversation = own,
        ).filterIsInstance<Row.Message>()
        assertEquals(listOf(true, true, false), r.map { it.head })
    }

    @Test fun `출처가 다른 말은 같은 묶음이 아니다`() {
        val own = "app:cl-1"
        val r = buildRows(
            listOf(item(at(19, 10, 0), conversation = own), item(at(19, 10, 1), conversation = "discord:dm:1")),
            typing = false, pressing = emptySet(), zone = zone, ownConversation = own,
        ).filterIsInstance<Row.Message>()
        assertTrue(r[1].head)
    }

    @Test fun `잇달아 온 진행 안내는 한 줄로 합친다 - 마지막 것이 보이고 열쇠는 첫 안내다`() {
        val a = item(at(19, 10, 0, 1), kind = Kind.NOTE, body = "일정을 보는 중")
        val b = item(at(19, 10, 0, 2), kind = Kind.NOTE, body = "메일을 보는 중")
        val one = rows(item(at(19, 10, 0)), a).filterIsInstance<Row.Note>().single()
        val two = rows(item(at(19, 10, 0)), a, b).filterIsInstance<Row.Note>().single()
        assertEquals(listOf("일정을 보는 중", "메일을 보는 중"), two.items.map { it.body })
        assertEquals("메일을 보는 중", two.latest.body)
        // 안내가 더 붙어도 같은 줄이다(스크롤 위치와 펼침 상태가 이 열쇠에 걸려 있다).
        assertEquals(one.key, two.key)
    }

    @Test fun `사이에 말이 끼면 진행 안내는 합치지 않는다`() {
        val r = rows(
            item(at(19, 10, 0, 1), kind = Kind.NOTE, body = "찾는 중"),
            item(at(19, 10, 0, 2)),
            item(at(19, 10, 0, 3), kind = Kind.NOTE, body = "쓰는 중"),
        ).filterIsInstance<Row.Note>()
        assertEquals(2, r.size)
    }

    @Test fun `날짜가 바뀌면 진행 안내는 합치지 않는다`() {
        val r = rows(
            item(at(19, 23, 59), kind = Kind.NOTE, body = "어제"),
            item(at(20, 0, 1), kind = Kind.NOTE, body = "오늘"),
        ).filterIsInstance<Row.Note>()
        assertEquals(2, r.size)
    }

    @Test fun `일하는 중이면 맨 끝에 그 줄이 붙고 시작한 때를 싣는다`() {
        val note = item(at(19, 10, 0, 1), kind = Kind.NOTE, body = "찾는 중")
        val since = at(19, 10, 0)
        val busy = buildRows(listOf(note), typing = false, pressing = emptySet(), zone = zone, working = true, busySince = since)
        assertEquals(Row.Working(since, writing = false), busy.last())
        // 쓰는 중이 일하는 중보다 먼저다.
        val writing = buildRows(listOf(note), typing = true, pressing = emptySet(), zone = zone, working = true, busySince = since)
        assertEquals(Row.Working(since, writing = true), writing.last())

        val idle = buildRows(listOf(note), typing = false, pressing = emptySet(), zone = zone, working = false)
        assertTrue(idle.none { it is Row.Working })
    }

    @Test fun `말 아래의 단추 줄은 루시아가 쉬고 있을 때 마지막 글에만 붙는다`() {
        val first = item(at(19, 10, 0), body = "하나")
        val last = item(at(19, 12, 0), body = "둘")
        val idle = rows(first, last).filterIsInstance<Row.Message>()
        assertEquals(listOf(false, true), idle.map { it.actions })

        // 쓰는 중이거나 일하는 중이면 아직 답이 끝나지 않았다.
        assertTrue(rows(first, last, typing = true).filterIsInstance<Row.Message>().none { it.actions })
        val busy = buildRows(listOf(first, last), typing = false, pressing = emptySet(), zone = zone, working = true)
        assertTrue(busy.filterIsInstance<Row.Message>().none { it.actions })

        // 내 말이 마지막이면 붙지 않는다. 글이 없는 줄(스티커만)에도 붙지 않는다.
        assertTrue(rows(first, item(at(19, 13, 0), Sender.USER, body = "셋")).filterIsInstance<Row.Message>().none { it.actions })
        val sticker = item(at(19, 12, 0, 1), body = "").copy(sticker = StickerRef("s_1", "축하"))
        assertTrue(rows(first, sticker).filterIsInstance<Row.Message>().none { it.actions })
    }

    @Test fun `스티커만 있는 줄은 바로 앞의 글과 한 묶음으로 이어진다`() {
        val r = rows(
            item(at(19, 10, 0), body = "정말 축하해요!"),
            item(at(19, 10, 0, 1), body = "").copy(sticker = StickerRef("s_1", "축하")),
            item(at(19, 10, 1), Sender.USER, body = "").copy(sticker = StickerRef("s_2", "꾸벅")),
        ).filterIsInstance<Row.Message>()
        // 아바타는 글에, 시각은 스티커 아래에.
        assertEquals(listOf(true, false, true), r.map { it.head })
        assertEquals(listOf(false, true, true), r.map { it.time })
        assertEquals(listOf(null, "축하", "꾸벅"), r.map { it.item.sticker?.name })
    }
}
