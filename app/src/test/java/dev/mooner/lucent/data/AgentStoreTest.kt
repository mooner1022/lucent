package dev.mooner.lucent.data

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import dev.mooner.lucent.net.ApiException
import dev.mooner.lucent.protocol.Agent
import dev.mooner.lucent.protocol.AgentAvatar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/** 에이전트 목록과 그림의 기기 쪽 사본(사양 6.10, 8.12, 12.9). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgentStoreTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val dir = File(app.filesDir, AgentStore.DIR)
    private lateinit var scope: CoroutineScope

    /** 서버에 있는 그림(경로 → 내용). 없는 경로는 404다. */
    private val served = HashMap<String, ByteArray>()
    private val asked = CopyOnWriteArrayList<String>()
    /** 다음 몇 번은 서버에 닿지 못한다. */
    private var unreachable = 0

    private val a = "a_" + "a".repeat(24)
    private val b = "a_" + "b".repeat(24)
    private val l = "a_" + "c".repeat(24)

    @Before fun setUp() {
        dir.deleteRecursively()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        served[path("scout", a)] = "IMG-a".toByteArray()
        served[path("scout", b)] = "IMG-b".toByteArray()
        served[path("sage", a)] = "IMG-a".toByteArray()
        served[path("sage", b)] = "IMG-b".toByteArray()
    }

    @After fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun path(agent: String, picture: String) = "/v1/agents/$agent/avatar/$picture"

    private suspend fun download(path: String, dest: File, maxBytes: Long) {
        asked += path
        if (unreachable > 0) {
            unreachable--
            throw IOException("닿지 못함")
        }
        val data = served[path] ?: throw ApiException(404, "not_found", "없는 그림")
        if (data.size > maxBytes) throw IOException("그림이 너무 커요")
        dest.parentFile?.mkdirs()
        dest.writeBytes(data)
    }

    /** 시험용 읽개: "IMG"로 시작하는 파일만 그림이다. */
    private fun decode(file: File, side: Int): Bitmap? =
        if (file.isFile && file.readBytes().decodeToString().startsWith("IMG")) Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888) else null

    private fun store() = AgentStore(app, scope, ::download, side = 4, decode = ::decode, retryMs = listOf(1L, 1L))

    private val lucia = Agent(id = "lucia", name = "Lucia", main = true, avatar = AgentAvatar(l, "/v1/profile/avatar/$l"))
    private fun agent(id: String, picture: String?, url: String? = null) =
        Agent(id = id, name = id, avatar = picture?.let { AgentAvatar(it, url ?: path(id, it)) })

    private fun AgentStore.awaitFaces(vararg ids: String) {
        runBlocking { withTimeout(5_000) { faces.first { it.keys == ids.toSet() } } }
    }

    private fun settle() = Thread.sleep(200)

    private fun pictures() = dir.list().orEmpty().filter { it.startsWith("a_") }.sorted()

    @Test fun `다른 에이전트의 그림만 받아 id를 이름으로 둔다 - 루시아의 그림은 받지 않는다`() = runBlocking<Unit> {
        val store = store()
        store.apply(listOf(lucia, agent("scout", a), agent("sage", null)))
        store.awaitFaces("scout")
        assertEquals(listOf("lucia", "scout", "sage"), store.agents.value.map { it.id })
        assertEquals(listOf(path("scout", a)), asked.toList())
        assertEquals(listOf(a), pictures())

        // 같은 id는 다시 받지 않는다.
        store.apply(listOf(lucia, agent("scout", a), agent("sage", null)))
        settle()
        assertEquals(1, asked.size)
    }

    @Test fun `같은 그림을 쓰는 에이전트는 한 번만 받는다`() = runBlocking<Unit> {
        val store = store()
        store.apply(listOf(lucia, agent("scout", a), agent("sage", a)))
        store.awaitFaces("scout", "sage")
        assertEquals(1, asked.size)
        assertEquals(listOf(a), pictures())
    }

    @Test fun `그림이 바뀌면 새것을 받을 때까지 보이던 것을 두고, 없앴다고 들으면 바로 지운다`() = runBlocking<Unit> {
        val store = store()
        store.apply(listOf(lucia, agent("scout", a)))
        store.awaitFaces("scout")
        val before = store.faces.value["scout"]

        // 새 그림을 받지 못하는 동안(없는 경로)에는 보이던 것이 남는다.
        served.remove(path("scout", b))
        store.apply(listOf(lucia, agent("scout", b)))
        settle()
        assertTrue(store.faces.value["scout"] === before)
        assertEquals(listOf(a), pictures())

        served[path("scout", b)] = "IMG-b".toByteArray()
        store.apply(listOf(lucia, agent("scout", b)))
        runBlocking { withTimeout(5_000) { store.faces.first { it["scout"] != null && it["scout"] !== before } } }
        assertEquals(listOf(b), pictures())

        store.apply(listOf(lucia, agent("scout", null)))
        assertTrue(store.faces.value.isEmpty())
        assertTrue(pictures().isEmpty())
    }

    @Test fun `지운 에이전트의 그림은 남긴다`() = runBlocking<Unit> {
        val store = store()
        store.apply(listOf(lucia, agent("scout", a), agent("sage", b)))
        store.awaitFaces("scout", "sage")

        store.apply(listOf(lucia, agent("sage", b)))
        assertEquals(listOf("lucia", "sage"), store.agents.value.map { it.id })
        assertEquals(setOf("scout", "sage"), store.faces.value.keys)
        assertEquals(listOf(a, b), pictures())
    }

    @Test fun `꼴이 틀린 경로와 id는 받지 않는다`() = runBlocking<Unit> {
        val store = store()
        store.apply(
            listOf(
                lucia,
                agent("scout", a, url = "https://example.com/v1/agents/scout/avatar/$a"),
                agent("sage", a, url = "/v1/agents/../../admin"),
                agent("Bad Id", a),
                agent("owl", "../../x"),
            ),
        )
        settle()
        assertTrue(asked.isEmpty())
        assertTrue(store.faces.value.isEmpty())
        // 꼴이 틀린 id의 에이전트는 목록에도 두지 않는다.
        assertEquals(listOf("lucia", "scout", "sage", "owl"), store.agents.value.map { it.id })
    }

    @Test fun `서버에 닿지 못하면 다시 해 보고, 그림이 아니면 두지 않는다`() = runBlocking<Unit> {
        unreachable = 1
        val store = store()
        store.apply(listOf(lucia, agent("scout", a)))
        store.awaitFaces("scout")
        assertEquals(2, asked.size)

        served[path("sage", b)] = "그림이 아님".toByteArray()
        store.apply(listOf(lucia, agent("scout", a), agent("sage", b)))
        settle()
        assertEquals(setOf("scout"), store.faces.value.keys)
        assertEquals(listOf(a), pictures())
    }

    @Test fun `앱을 다시 켜면 서버에 묻지 않고 받아 둔 목록과 그림을 보인다`() = runBlocking<Unit> {
        store().apply {
            apply(listOf(lucia, agent("scout", a), agent("sage", null)))
            awaitFaces("scout")
        }
        asked.clear()

        val offline = store()
        offline.awaitFaces("scout")
        assertEquals(listOf("lucia", "scout", "sage"), offline.agents.value.map { it.id })
        assertTrue(asked.isEmpty())

        offline.apply(listOf(lucia, agent("scout", a), agent("sage", null)))
        settle()
        assertTrue(asked.isEmpty())
    }

    @Test fun `연결을 해제하면 목록과 그림을 지운다`() = runBlocking<Unit> {
        val store = store()
        store.apply(listOf(lucia, agent("scout", a)))
        store.awaitFaces("scout")
        store.clear()
        assertTrue(store.agents.value.isEmpty())
        assertTrue(store.faces.value.isEmpty())
        assertFalse(dir.exists())
    }
}
