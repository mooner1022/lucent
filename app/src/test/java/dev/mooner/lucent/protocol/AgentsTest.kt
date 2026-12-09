package dev.mooner.lucent.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 멀티 에이전트(결정 0077): 에이전트 목록(사양 6.10), 맡은 일(6.9), 대화방(6.11). 글은 사양서의 예시다. */
class AgentsTest {

    private fun welcome(agents: Boolean, vararg methods: String) =
        Welcome(methods = methods.toList(), capabilities = Capabilities(agents = agents))

    @Test fun `표시와 메서드 셋이 다 있어야 보인다`() {
        assertTrue(Work.available(welcome(true, Work.AGENTS, Work.ROOMS, Work.ROOM, Work.TASKS)))
        assertTrue(Work.available(welcome(true, Work.AGENTS, Work.ROOMS, Work.ROOM)))
        assertFalse(Work.available(welcome(true, Work.AGENTS, Work.ROOMS)))
        // 표시가 없는 예전 데몬: 맡은 일 메서드만 있어도 아무것도 바꾸지 않는다(12.9).
        assertFalse(Work.available(welcome(false, Work.AGENTS, Work.ROOMS, Work.ROOM, Work.TASKS)))
        assertFalse(Work.available(welcome(false, Work.TASKS)))
        assertFalse(Work.available(null))
    }

    @Test fun `맡은 일은 그 메서드가 더 있어야 한다`() {
        assertTrue(Work.tasks(welcome(true, Work.AGENTS, Work.ROOMS, Work.ROOM, Work.TASKS)))
        assertFalse(Work.tasks(welcome(true, Work.AGENTS, Work.ROOMS, Work.ROOM)))
        assertFalse(Work.tasks(welcome(false, Work.TASKS)))
    }

    @Test fun `welcome의 표시를 읽는다`() {
        val with = parseServerFrame(
            """{"type":"welcome","v":2,"client":"cl-1","seq":1,"methods":["agents.list","rooms.get","rooms.list","tasks.list"],
               "capabilities":{"shared_conversation":true,"agents":true}}""",
        ) as ServerFrame.WelcomeFrame
        assertTrue(with.welcome.capabilities.agents)
        assertTrue(Work.tasks(with.welcome))
        val old = parseServerFrame("""{"type":"welcome","v":2,"client":"cl-1","seq":1,"methods":["tasks.list"]}""") as ServerFrame.WelcomeFrame
        assertFalse(old.welcome.capabilities.agents)
    }

    @Test fun `바뀌었다는 프레임은 번호가 없다`() {
        assertEquals(ServerFrame.AgentsChanged, parseServerFrame("""{"type":"agents"}"""))
        assertEquals(ServerFrame.RoomsChanged, parseServerFrame("""{"type":"rooms"}"""))
        assertEquals(ServerFrame.TasksChanged, parseServerFrame("""{"type":"tasks"}"""))
    }

    @Test fun `에이전트 목록`() {
        val list = LucentJson.decodeFromString(
            AgentList.serializer(),
            """{"agents": [
              {"id": "lucia", "name": "Lucia", "main": true, "rank": "main", "rank_label": "주", "one_line": null,
               "status": "on", "status_label": "켜짐",
               "avatar": {"id": "a_cfc0dacd5dcd71abf496c418", "url": "/v1/profile/avatar/a_cfc0dacd5dcd71abf496c418",
                          "mime": "image/png", "width": 800, "height": 800, "size": 579183, "updated_at": "2026-11-20T04:43:07Z"}},
              {"id": "scout", "name": "스카우트", "main": false, "rank": "subordinate", "rank_label": "하위",
               "one_line": "웹에서 값을 찾아 표로 정리한다.", "status": "on", "status_label": "켜짐", "avatar": null, "later": 1}]}""",
        ).agents
        assertEquals(listOf("lucia", "scout"), list.map { it.id })
        assertTrue(list[0].main)
        assertNull(list[0].oneLine)
        assertEquals("a_cfc0dacd5dcd71abf496c418", list[0].avatar?.id)
        assertTrue(list[0].avatar!!.usable)
        assertEquals("하위", list[1].rankLabel)
        assertEquals("켜짐", list[1].statusLabel)
        assertEquals("웹에서 값을 찾아 표로 정리한다.", list[1].oneLine)
        assertNull(list[1].avatar)
    }

    @Test fun `그림은 id와 경로의 꼴이 맞을 때만 받는다`() {
        val id = "a_cfc0dacd5dcd71abf496c418"
        assertTrue(AgentAvatar(id, "/v1/agents/scout/avatar/$id").usable)
        assertTrue(AgentAvatar(id, "/v1/profile/avatar/$id").usable)
        // 다른 호스트로 가거나 기준 주소 밖으로 나가는 경로는 쓰지 않는다(토큰이 든 머리가 붙는다).
        assertFalse(AgentAvatar(id, "https://example.com/v1/agents/scout/avatar/$id").usable)
        assertFalse(AgentAvatar(id, "//example.com/v1/x").usable)
        assertFalse(AgentAvatar(id, "/v1/agents/../../admin").usable)
        assertFalse(AgentAvatar(id, "/v1/agents/scout/avatar/$id?x=1").usable)
        assertFalse(AgentAvatar(id, "/v1/agents//avatar/$id").usable)
        assertFalse(AgentAvatar(id, "/v2/agents/scout/avatar/$id").usable)
        assertFalse(AgentAvatar(id, "/v1/").usable)
        assertFalse(AgentAvatar(id, "").usable)
        assertFalse(AgentAvatar("../x", "/v1/agents/scout/avatar/x").usable)
        assertFalse(AgentAvatar("", "/v1/agents/scout/avatar/x").usable)
    }

    @Test fun `에이전트 id의 꼴`() {
        assertTrue(Work.usableId("scout"))
        assertTrue(Work.usableId("sage-2"))
        assertTrue(Work.usableId("lucia"))
        assertFalse(Work.usableId("a"))
        assertFalse(Work.usableId("Scout"))
        assertFalse(Work.usableId("../x"))
        assertFalse(Work.usableId("a".repeat(25)))
        assertFalse(Work.usableId(""))
    }

    @Test fun `맡은 일 - 맡은 이와 대화방은 없을 수 있다`() {
        val tasks = LucentJson.decodeFromString(
            TaskList.serializer(),
            """{"tasks": [
              {"id": "g-12", "kind": "goal", "title": "분기 보고서 초안", "state": "running",
               "note": "자료 3개 가운데 2개를 읽었어요", "updated_at": "2026-11-22T07:41:00Z", "agent": null, "room": null},
              {"id": "t-5f1c2a9e", "kind": "task", "title": "노트북 세 모델 가격 비교", "state": "running",
               "note": "두 번째 모델의 가격을 찾는 중", "updated_at": "2026-12-04T01:14:31Z", "quiet": false, "cause": null,
               "agent": {"id": "scout", "name": "스카우트"}, "room": "r3f9a0c12"},
              {"id": "f-3", "kind": "followup", "title": "내일 다시 확인", "state": "scheduled", "note": null, "updated_at": "2026-12-04T01:00:00Z"}]}""",
        ).tasks
        assertNull(tasks[0].agent)
        assertNull(tasks[0].room)
        assertEquals(AgentRef("scout", "스카우트"), tasks[1].agent)
        assertEquals("r3f9a0c12", tasks[1].room)
        // 멀티 에이전트를 모르는 데몬은 두 필드가 없다.
        assertNull(tasks[2].agent)
        assertNull(tasks[2].note)
        assertFalse(tasks[2].quiet)
    }

    @Test fun `대화방 목록`() {
        val page = LucentJson.decodeFromString(
            RoomList.serializer(),
            """{"rooms": [
              {"id": "r3f9a0c12", "agent": {"id": "scout", "name": "스카우트"},
               "kind": "assign", "kind_label": "맡긴 일", "title": "노트북 세 모델 가격 비교",
               "root": "human_chat", "root_label": "사람이 대화 중",
               "status": "running", "status_label": "도는 중", "note": null, "open": true,
               "cost_usd": 0.42, "budget_usd": 3.0, "turns": 2, "turn_limit": 12,
               "task": "t-5f1c2a9e", "created_at": "2026-12-04T01:10:00Z", "updated_at": "2026-12-04T01:14:31Z",
               "closed_at": null,
               "last": {"at": "2026-12-04T01:14:31Z", "from": {"kind": "agent", "id": "scout", "name": "스카우트"},
                        "kind": "progress", "kind_label": "진행", "line": "두 번째 모델의 가격을 찾는 중"}},
              {"id": "r00000001", "agent": {"id": "sage", "name": "세이지"}, "kind": "ask", "kind_label": "묻기",
               "title": "검토", "status": "failed", "status_label": "실패", "note": "예산을 넘었습니다", "open": false,
               "cost_usd": 3, "budget_usd": 3, "turns": 12, "turn_limit": 12, "task": null, "last": null}],
             "next": "1~2026-12-04T01:14:31.204Z~r3f9a0c12"}""",
        )
        assertEquals("1~2026-12-04T01:14:31.204Z~r3f9a0c12", page.next)
        val room = page.rooms[0]
        assertEquals("스카우트", room.agent.name)
        assertEquals("맡긴 일", room.kindLabel)
        assertEquals("도는 중", room.statusLabel)
        assertTrue(room.open)
        assertFalse(room.failed)
        assertEquals(0.42, room.costUsd, 0.0001)
        assertEquals(12, room.turnLimit)
        assertEquals("진행", room.last?.kindLabel)
        assertEquals("두 번째 모델의 가격을 찾는 중", room.last?.line)
        val failed = page.rooms[1]
        assertTrue(failed.failed)
        assertEquals("예산을 넘었습니다", failed.note)
        assertNull(failed.task)
        assertNull(failed.last)
        assertNull(LucentJson.decodeFromString(RoomList.serializer(), """{"rooms": [], "next": null}""").next)
    }

    @Test fun `대화방의 말`() {
        val page = LucentJson.decodeFromString(
            RoomPage.serializer(),
            """{"room": {"id": "r3f9a0c12", "agent": {"id": "scout", "name": "스카우트"}, "status": "running"},
             "messages": [
               {"id": 311, "at": "2026-12-04T01:10:00Z",
                "from": {"kind": "lucia", "id": "lucia", "name": "Lucia"},
                "to": {"kind": "agent", "id": "scout", "name": "스카우트"},
                "kind": "instruction", "kind_label": "맡김",
                "body": "노트북 세 모델 가격 비교\n\n아래 세 모델의 최저가를 표로 정리해 줘.",
                "files": [{"id": "f_9c1e0a7b2d4f", "name": "모델.txt", "size": 120, "mime": "text/plain", "kind": "text", "reachable": true},
                          {"id": "f_gone", "name": "f_gone", "gone": true, "reachable": false}],
                "external": false},
               {"id": 314, "at": "2026-12-04T01:14:31Z",
                "from": {"kind": "agent", "id": "scout", "name": "스카우트"},
                "to": {"kind": "lucia", "id": "lucia", "name": "Lucia"},
                "kind": "progress", "kind_label": "진행", "body": "두 번째 모델의 가격을 찾는 중", "files": [], "external": true},
               {"id": 315, "at": "2026-12-04T01:15:00Z", "from": {"kind": "daemon", "id": "daemon", "name": "데몬"}, "to": null,
                "kind": "notice", "kind_label": "데몬 알림", "body": "시간을 넘어 멈췄습니다", "files": [], "external": false}],
             "more": true}""",
        )
        assertTrue(page.more)
        assertEquals(listOf(311L, 314L, 315L), page.messages.map { it.id })
        val first = page.messages[0]
        assertTrue(first.from.isLucia)
        assertEquals("맡김", first.kindLabel)
        assertTrue(first.files[0].available)
        assertFalse(first.files[1].available)
        assertTrue(page.messages[1].external)
        assertNull(page.messages[2].to)
        assertTrue(page.messages[2].from.isDaemon)
    }

    @Test fun `맡은 일의 요약 - 도는 것과 나를 기다리는 것만 센다`() {
        val tasks = listOf("running", "running", "waiting", "scheduled", "done", "failed", "새로운 상태").map { TaskItem(id = it, state = it) }
        assertEquals(TaskSummary(running = 2, waiting = 1), TaskSummary.of(tasks))
        assertEquals(TaskSummary(0, 0), TaskSummary.of(emptyList()))
    }
}
