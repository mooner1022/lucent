package dev.mooner.lucent.data

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import dev.mooner.lucent.R
import dev.mooner.lucent.net.ApiException
import dev.mooner.lucent.protocol.Agent
import dev.mooner.lucent.protocol.AgentAvatar
import dev.mooner.lucent.protocol.Avatar
import dev.mooner.lucent.protocol.LucentJson
import dev.mooner.lucent.protocol.Work
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * 에이전트 목록(`agents.list`, 사양 6.10)과 그 그림의 기기 쪽 사본(12.9, 결정 0077).
 *
 * - 목록은 연결할 때와 `agents` 프레임마다 허브가 읽어 넘긴다([apply]). 파일 하나에 적어 두어, 연결하지 못해도 마지막
 *   목록을 보인다.
 * - 그림은 `avatar.id`를 이름으로 한 파일 하나로 둔다(`files/agents/<id>`). `id`가 내용 해시라 같은 `id`는 다시 받지 않는다.
 *   받을 때는 토큰이 든 머리가 필요해서 이미지 라이브러리에 주소를 넘기지 않고 직접 받는다. `id`와 경로는
 *   [AgentAvatar.usable]로 확인한 뒤에만 파일 이름과 주소에 넣는다.
 * - **루시아의 그림은 여기서 받지 않는다.** 목록 맨 앞의 루시아(`main`)는 프로필 그림과 같은 파일이고, 받기와 보관은
 *   [ProfileStore] 한 곳이다. 화면은 루시아의 얼굴을 `hub.profile.face`에서 본다.
 * - 새 그림을 다 받을 때까지는 보이던 그림을 그대로 보인다. 그림을 없앴다고 들으면(`avatar: null`) 바로 기본 모습이다.
 * - **지운 에이전트의 그림은 남긴다.** 목록에서는 빠지지만 지난 대화방·맡은 일에는 이름이 남고, 그 그림은 미리 받아 둔
 *   것만 쓸 수 있기 때문이다(8.12). 너무 쌓이면 지운 지 오래된 것부터 버린다.
 * - 화면은 [agents]와 [faces]만 본다.
 */
class AgentStore(
    context: Context,
    private val scope: CoroutineScope,
    /** 그림을 받아 파일에 쓴다([dev.mooner.lucent.net.GatewayApi.agentAvatar]). 서버가 답한 오류는 [ApiException], 닿지 못했으면 [IOException]이다. */
    private val download: suspend (path: String, dest: File, maxBytes: Long) -> Unit,
    /** 화면에 쓰는 크기(px): 줄의 아바타. */
    private val side: Int = context.resources.getDimensionPixelSize(R.dimen.avatar_list),
    /** 원본을 한 변이 주어진 크기인 정사각형으로 읽는다. 그림이 아니면 null이다. */
    private val decode: (File, Int) -> Bitmap? = { file, px -> ProfileStore.decodeSquare(file, px) },
    private val retryMs: List<Long> = RETRY_MS,
) {

    /** 적어 두는 것: 마지막 목록과, 에이전트마다 지금 보이는 그림의 id(지운 에이전트의 것도 남는다). */
    @Serializable
    private data class Saved(val agents: List<Agent> = emptyList(), val faces: Map<String, String> = emptyMap())

    private val dir = File(context.filesDir, DIR)
    private val savedFile = File(dir, "agents.json")

    private val _agents = MutableStateFlow<List<Agent>>(emptyList())
    /** 마지막으로 받은 목록. 맨 앞은 루시아다. */
    val agents: StateFlow<List<Agent>> = _agents.asStateFlow()

    private val _faces = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    /** 에이전트 id → 그 그림. 없는 id는 기본 모습(이름의 첫 글자)으로 그린다. 루시아는 여기 없다. */
    val faces: StateFlow<Map<String, Bitmap>> = _faces.asStateFlow()

    private val lock = Mutex()
    private var restored = false
    /** 에이전트 id → 지금 보이는 그림의 id. 차례는 넣은 순서다(오래된 것이 앞). */
    private var shown: Map<String, String> = emptyMap()
    private var fetching: Job? = null
    private val serial = AtomicInteger()

    init {
        scope.launch(Dispatchers.IO) { lock.withLock { restore() } }
    }

    /** 적어 둔 목록과 그림을 올린다. 받다 만 조각은 지운다. */
    private fun restore() {
        if (restored) return
        restored = true
        dir.listFiles { f -> f.name.endsWith(PART) }?.forEach { it.delete() }
        val saved = runCatching { LucentJson.decodeFromString(Saved.serializer(), savedFile.readText()) }.getOrNull() ?: return
        _agents.value = saved.agents.filter { Work.usableId(it.id) }
        val bitmaps = LinkedHashMap<String, Bitmap>()
        val kept = LinkedHashMap<String, String>()
        for ((agent, picture) in saved.faces) {
            if (!Work.usableId(agent) || !Avatar(id = picture).usable) continue
            val bitmap = decode(File(dir, picture), side) ?: continue
            kept[agent] = picture
            bitmaps[agent] = bitmap
        }
        shown = kept
        _faces.value = bitmaps
    }

    /** 데몬이 준 지금의 목록(`agents.list`). */
    suspend fun apply(list: List<Agent>) = withContext(Dispatchers.IO) {
        lock.withLock {
            restore()
            val clean = list.filter { Work.usableId(it.id) }.distinctBy { it.id }
            _agents.value = clean
            val others = clean.filter { !it.main }
            // 그림을 없앤 에이전트는 바로 기본 모습으로 돌아간다. 목록에서 빠진(지운) 에이전트의 그림은 남긴다.
            val bare = others.filter { it.avatar?.takeIf(AgentAvatar::usable) == null }.map { it.id }.toSet()
            forget(shown.keys.filter { it in bare || it == Work.MAIN })
            // 지운 에이전트의 그림이 너무 쌓였으면 오래된 것부터 버린다.
            val live = others.mapTo(HashSet()) { it.id }
            val gone = shown.keys.filter { it !in live }
            forget(gone.take((shown.size - MAX_FACES).coerceIn(0, gone.size)))
            save()

            val wanted = others.mapNotNull { agent -> agent.avatar?.takeIf { it.usable && shown[agent.id] != it.id }?.let { agent.id to it } }
            fetching?.cancel()
            fetching = if (wanted.isEmpty()) null else scope.launch(Dispatchers.IO) { fetchAll(wanted) }
        }
    }

    private fun forget(agents: Collection<String>) {
        if (agents.isEmpty()) return
        shown = shown - agents.toSet()
        _faces.value = _faces.value - agents.toSet()
    }

    /** 목록과 보이는 그림을 적고, 더는 쓰지 않는 그림 파일을 지운다. */
    private fun save() {
        runCatching {
            dir.mkdirs()
            savedFile.writeText(LucentJson.encodeToString(Saved.serializer(), Saved(_agents.value, shown)))
        }
        val used = shown.values.toSet()
        dir.listFiles { f -> f != savedFile && f.name !in used && !f.name.endsWith(PART) }?.forEach { it.delete() }
    }

    /** 서버에 닿지 못한 것만 몇 번 다시 해 본다. 그래도 안 되면 다음 `welcome`이나 `agents` 프레임에서 다시 받는다. */
    private suspend fun fetchAll(wanted: List<Pair<String, AgentAvatar>>) {
        var left = wanted
        var attempt = 0
        while (left.isNotEmpty()) {
            left = left.filter { (agent, avatar) -> !fetch(agent, avatar) }
            if (left.isEmpty()) return
            delay(retryMs.getOrNull(attempt++) ?: return)
        }
    }

    /** 그림 하나를 받아 보인다. 다시 해 볼 일(서버에 닿지 못함)이면 false다. */
    private suspend fun fetch(agent: String, avatar: AgentAvatar): Boolean {
        val target = File(dir, avatar.id)
        val part = File(dir, "${avatar.id}.${serial.incrementAndGet()}$PART")
        try {
            // 같은 그림을 이미 가지고 있으면(다른 에이전트와 같은 그림) 다시 받지 않는다.
            var bitmap = if (target.isFile) decode(target, side) else null
            val have = bitmap != null
            if (bitmap == null) {
                dir.mkdirs()
                download(avatar.url, part, Avatar.MAX_BYTES)
                // 그릴 수 없는 파일을 내용 해시 이름으로 두면 다시 받을 길이 없다. 두기 전에 읽어 본다.
                bitmap = decode(part, side)
                if (bitmap == null) {
                    Log.w(TAG, "에이전트 그림을 읽을 수 없음")
                    return true
                }
            }
            lock.withLock {
                // 받는 사이 목록이 바뀌어 이 그림을 바라지 않게 됐으면 버린다.
                if (_agents.value.firstOrNull { it.id == agent }?.avatar?.id != avatar.id) return true
                if (!have && !part.renameTo(target)) return true
                shown = shown - agent + (agent to avatar.id)
                _faces.value = _faces.value + (agent to bitmap)
                save()
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            // 그사이 바뀐 그림(404)이다. 보이던 것을 그대로 둔다.
            Log.w(TAG, "에이전트 그림을 받지 못함: ${e.code}")
            return true
        } catch (e: IOException) {
            return false
        } catch (e: Exception) {
            Log.w(TAG, "에이전트 그림을 받지 못함", e)
            return true
        } finally {
            part.delete()
        }
    }

    /** 연결 해제, 다른 클라이언트로 바꿈: 목록과 그림을 지운다. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        lock.withLock {
            restored = true
            fetching?.cancel()
            fetching = null
            shown = emptyMap()
            _agents.value = emptyList()
            _faces.value = emptyMap()
            dir.deleteRecursively()
        }
    }

    companion object {
        private const val TAG = "AgentStore"
        const val DIR = "agents"
        private const val PART = ".part"
        private val RETRY_MS = listOf(3_000L, 15_000L, 60_000L)
        /** 그림을 두는 에이전트의 수. 지금 있는 에이전트는 12명까지이고(14장), 나머지는 지운 에이전트의 몫이다. */
        const val MAX_FACES = 40
    }
}
