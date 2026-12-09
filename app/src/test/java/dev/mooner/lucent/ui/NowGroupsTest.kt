package dev.mooner.lucent.ui

import dev.mooner.lucent.protocol.TaskItem
import dev.mooner.lucent.ui.agents.NowGroups
import dev.mooner.lucent.ui.agents.NowGroups.Kind
import dev.mooner.lucent.ui.agents.NowGroups.Shape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NowGroupsTest {

    private fun task(id: String, state: String) = TaskItem(id = id, state = state)

    /** 데몬이 주는 차례: 끝나지 않은 것이 먼저, 그 안에서 최근에 바뀐 것부터. */
    private val tasks = listOf(
        task("a", "running"),
        task("b", "waiting"),
        task("c", "running"),
        task("d", "scheduled"),
        task("e", "done"),
        task("f", "failed"),
        task("g", "cancelled"),
        task("h", "paused"),
    )

    @Test fun `묶음은 기다리는 중, 하는 중, 예정, 끝남의 차례다`() {
        val groups = NowGroups.of(tasks, finished = true)
        assertEquals(listOf(Kind.WAITING, Kind.RUNNING, Kind.SCHEDULED, Kind.FINISHED), groups.map { it.kind })
        assertEquals(listOf("b"), groups[0].tasks.map { it.id })
        assertEquals(listOf("a", "c"), groups[1].tasks.map { it.id })
        assertEquals(listOf("d"), groups[2].tasks.map { it.id })
    }

    @Test fun `끝남에는 끝난 것과 모르는 상태가 받은 차례대로 들어간다`() {
        val finished = NowGroups.of(tasks, finished = true).last()
        assertEquals(listOf("e", "f", "g", "h"), finished.tasks.map { it.id })
    }

    @Test fun `지금에는 끝난 것과 모르는 상태가 없다`() {
        val groups = NowGroups.of(tasks, finished = false)
        assertEquals(listOf(Kind.WAITING, Kind.RUNNING, Kind.SCHEDULED), groups.map { it.kind })
        assertTrue(NowGroups.of(listOf(task("e", "done"), task("h", "paused")), finished = false).isEmpty())
    }

    @Test fun `빈 묶음은 빠진다`() {
        val groups = NowGroups.of(listOf(task("a", "running"), task("e", "done")), finished = true)
        assertEquals(listOf(Kind.RUNNING, Kind.FINISHED), groups.map { it.kind })
        assertTrue(NowGroups.of(emptyList(), finished = true).isEmpty())
    }

    @Test fun `아는 상태와 모르는 상태를 가른다`() {
        for (state in listOf("running", "waiting", "scheduled", "done", "failed", "cancelled")) assertTrue(state, NowGroups.known(state))
        assertFalse(NowGroups.known("paused"))
        assertFalse(NowGroups.known(""))
        assertEquals(Kind.FINISHED, NowGroups.kindOf("paused"))
    }

    @Test fun `요약은 하는 것과 기다리는 것을 먼저 말한다`() {
        val both = NowGroups.summary(tasks)
        assertEquals(Shape.BOTH, both.shape)
        assertEquals(2, both.running)
        assertEquals(1, both.waiting)
        assertEquals(1, both.scheduled)
        assertEquals(Shape.RUNNING, NowGroups.summary(listOf(task("a", "running"), task("d", "scheduled"))).shape)
        assertEquals(Shape.WAITING, NowGroups.summary(listOf(task("b", "waiting"), task("e", "done"))).shape)
    }

    @Test fun `하는 것도 기다리는 것도 없으면 예정을, 그것도 없으면 없다고 말한다`() {
        assertEquals(Shape.SCHEDULED, NowGroups.summary(listOf(task("d", "scheduled"), task("e", "done"))).shape)
        assertEquals(Shape.NONE, NowGroups.summary(listOf(task("e", "done"), task("h", "paused"))).shape)
        assertEquals(Shape.NONE, NowGroups.summary(emptyList()).shape)
    }

    @Test fun `수는 열까지 말로, 그 위는 숫자로 적는다`() {
        assertEquals("한 가지", NowGroups.count(1))
        assertEquals("두 가지", NowGroups.count(2))
        assertEquals("열 가지", NowGroups.count(10))
        assertEquals("11가지", NowGroups.count(11))
        assertEquals("30가지", NowGroups.count(30))
    }
}
