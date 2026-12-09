package dev.mooner.lucent.ui.agents

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.mooner.lucent.LucentHub
import dev.mooner.lucent.LucentHub.WorkChange
import dev.mooner.lucent.R
import dev.mooner.lucent.data.RoomLine
import dev.mooner.lucent.data.RoomThread
import dev.mooner.lucent.databinding.ActivityRoomBinding
import dev.mooner.lucent.databinding.ItemFileBinding
import dev.mooner.lucent.databinding.ItemRoomNoticeBinding
import dev.mooner.lucent.databinding.ItemRoomProgressBinding
import dev.mooner.lucent.databinding.ItemRoomSayBinding
import dev.mooner.lucent.net.LinkState
import dev.mooner.lucent.protocol.ErrorCodes
import dev.mooner.lucent.protocol.FileRef
import dev.mooner.lucent.protocol.LucentJson
import dev.mooner.lucent.protocol.Room
import dev.mooner.lucent.protocol.RoomMessage
import dev.mooner.lucent.ui.common.FileActions
import dev.mooner.lucent.ui.common.FileIcons
import dev.mooner.lucent.ui.common.FilePreview
import dev.mooner.lucent.ui.common.Format
import dev.mooner.lucent.ui.common.Markdown
import dev.mooner.lucent.ui.common.Peeks
import dev.mooner.lucent.ui.common.Plain
import dev.mooner.lucent.ui.common.ReplyAskSheet
import dev.mooner.lucent.ui.common.SheetDialog
import dev.mooner.lucent.ui.common.applyPageInsets
import dev.mooner.lucent.ui.common.enableAppEdgeToEdge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 대화방 보기(사양 6.11, 12.9, 결정 0077): 루시아와 다른 에이전트 하나가 일 하나를 두고 나눈 말. **읽기만 한다.** 입력창이
 * 없고, 멈추기와 끼어들기는 관리 화면에서 한다.
 *
 * - **사용자의 대화가 아니다.** 그래서 대화 화면과 모습을 달리한다: 누가 한 말이든 말풍선 없이 바탕에 바로 쓰고(내 말풍선의
 *   자리와 색을 쓰지 않는다) 말마다 위에 말한 이의 얼굴·이름과 종류 표지(맡김, 보고, 질문 등)를 단다. 진행 알림은 작은 한 줄,
 *   데몬 알림은 가운데 작은 줄이다([RoomLine]).
 * - 본문은 대화의 글과 같은 서식으로 그린다(표는 [Markdown.renderBody]가 제 뷰로 그린다). 링크는 누가 한 말이든 누를 때 주소를 보이고 확인을 받는다(사양은 다른
 *   에이전트의 말 `external`에만 요구한다). 커스텀 이모지는 그리지 않는다(사양이 정한 자리가 아니다). 말의 글은 내용이라
 *   손대지 않고, 앱이 한 줄로 줄여 그리는 것(진행·데몬 알림, 목록의 마지막 말)에서만 유니코드 이모지를 지운다([Plain]).
 * - 파일은 그림이어도 파일 줄이다. 받을 수 있는 것(`reachable`)만 받기 단추가 있고 누르면 미리보기 시트가 뜬다.
 * - 방을 열 때, 연결될 때마다, `rooms` 프레임이 올 때마다 마지막 말들을 다시 읽어 말 `id`로 합친다([RoomThread]).
 *   끝을 보고 있었으면 새 말을 따라 내려가고, 위를 읽고 있었으면 그 자리에 둔다. 기기에 두지 않는다.
 * - 대화방에서 본 것은 `seen`과 상관없다(말에 번호가 없고 알림도 없다).
 */
class RoomActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRoomBinding
    private val hub by lazy { LucentHub.get(this) }
    private val faces by lazy { AgentFaces(this, hub) }
    private val markdown by lazy { Markdown(this) }
    private val replyAsk by lazy { ReplyAskSheet(this, hub) }
    private val roomId by lazy { intent.getStringExtra(EXTRA_ID).orEmpty() }

    private var thread: RoomThread.State? = null
    private var error: String? = null
    private var missing = false
    private var loadJob: Job? = null
    /** 읽는 중에 또 읽으라는 말이 왔다. 가는 중인 답은 그 변화보다 앞의 것일 수 있으므로 끝나면 한 번 더 읽는다. */
    private var loadAgain = false
    private var earlierJob: Job? = null

    /** 마지막으로 그린 것. 같은 것을 다시 그리지 않는다(10초마다 오는 프레임에 화면이 깜박이지 않게). */
    private var drawn: Any? = null
    private var renderPosted = false

    private var preview: SheetDialog? = null
    private var pendingSave: FileRef? = null
    private val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val file = pendingSave
        pendingSave = null
        if (uri != null && file != null) saveTo(file, uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableAppEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityRoomBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyPageInsets(binding.root, binding.pageHeader.headerContent, binding.scroll, binding.pageHeaderLine, binding.readOnlyBar)
        binding.pageHeader.pageTitle.apply {
            setText(R.string.room_title_loading)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        binding.pageHeader.back.setOnClickListener { finish() }
        binding.earlier.setOnClickListener { loadEarlier() }
        pendingSave = savedInstanceState?.getString(KEY_PENDING_SAVE)?.let {
            runCatching { LucentJson.decodeFromString(FileRef.serializer(), it) }.getOrNull()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 화면이 앞에 올 때와 연결될 때마다 다시 읽는다(끊겨 있던 동안의 `rooms` 프레임은 오지 않는다).
                var online = false
                launch {
                    hub.link.collect {
                        val now = it is LinkState.Online
                        if (now && !online) load()
                        online = now
                        renderSoon()
                    }
                }
                launch { hub.agents.agents.collect { renderSoon() } }
                launch { hub.agents.faces.collect { renderSoon() } }
                launch { hub.profile.face.collect { renderSoon() } }
                launch { hub.profile.name.collect { renderSoon() } }
                launch { hub.workChanges.collect { if (it == WorkChange.ROOMS) load() } }
                launch { hub.notices.collect { Peeks.show(this@RoomActivity, it) } }
                launch { replyAsk.watch() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingSave?.let { outState.putString(KEY_PENDING_SAVE, LucentJson.encodeToString(FileRef.serializer(), it)) }
    }

    // ------------------------------------------------------------------ 읽기

    /** 마지막 말들을 (다시) 읽어 가진 것과 합친다. */
    private fun load() {
        if (missing) return
        if (loadJob?.isActive == true) {
            loadAgain = true
            return
        }
        loadJob = lifecycleScope.launch {
            do {
                loadAgain = false
                try {
                    val page = hub.room(roomId)
                    thread = thread?.let { RoomThread.refreshed(it, page) } ?: RoomThread.opened(page)
                    error = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LucentHub.CallFailed) {
                    // 없는 방은 다시 읽어도 없다.
                    missing = e.code == ErrorCodes.NOT_FOUND
                    error = if (missing) getString(R.string.room_not_found) else e.message ?: getString(R.string.work_load_failed)
                } catch (e: Exception) {
                    error = e.message ?: getString(R.string.work_load_failed)
                }
                renderSoon()
            } while (loadAgain && !missing)
        }
    }

    /** 가진 첫 말보다 앞의 말을 읽는다. */
    private fun loadEarlier() {
        val state = thread ?: return
        val before = RoomThread.before(state) ?: return
        if (earlierJob?.isActive == true) return
        earlierJob = lifecycleScope.launch {
            binding.earlier.isEnabled = false
            try {
                val page = hub.room(roomId, before)
                // 그사이 새 말이 합쳐졌을 수 있다. 지금 가진 것에 더한다.
                thread = RoomThread.earlier(thread ?: state, page)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@RoomActivity, e.message ?: getString(R.string.work_load_failed), Toast.LENGTH_SHORT).show()
            }
            binding.earlier.isEnabled = true
            renderSoon()
        }
    }

    // ------------------------------------------------------------------ 그리기

    private fun renderSoon() {
        if (renderPosted) return
        renderPosted = true
        binding.root.post {
            renderPosted = false
            render()
        }
    }

    private fun render() {
        val state = thread
        val online = hub.link.value is LinkState.Online
        val status = when {
            state != null -> if (state.messages.isEmpty()) getString(R.string.room_empty) else null
            error != null && (online || missing) -> error
            !online -> getString(R.string.work_offline)
            else -> getString(R.string.work_loading)
        }
        // 그릴 것이 그대로면 손대지 않는다. 얼굴과 이름이 바뀌면(그림을 다 받았다) 다시 그린다.
        val key = listOf(state, status, hub.agents.faces.value, hub.agents.agents.value, hub.profile.face.value, hub.profile.name.value)
        if (key == drawn) return
        val first = drawn == null || (drawn as List<*>)[0] == null
        drawn = key

        binding.status.text = status?.let(Plain::line)
        binding.status.isVisible = status != null
        binding.summary.isVisible = state != null
        binding.readOnlyBar.isVisible = state != null
        binding.earlier.isVisible = state?.earlier == true
        if (state == null) {
            binding.messages.removeAllViews()
            return
        }

        // 끝을 보고 있었으면 새 말을 따라 내려가고, 위를 읽고 있었으면 보던 말이 제자리에 있게 한다(앞의 말이 더해졌을 때).
        val scroll = binding.scroll
        val wasAtBottom = first || !scroll.canScrollVertically(1)
        val oldHeight = binding.content.height
        val oldFirst = (binding.messages.getChildAt(0)?.tag as? Long)
        summarize(state.room)
        binding.messages.removeAllViews()
        for (message in state.messages) addLine(binding.messages, message)
        val grewAbove = oldFirst != null && state.messages.firstOrNull()?.id?.let { it < oldFirst } == true
        scroll.post {
            when {
                wasAtBottom -> scroll.scrollTo(0, binding.content.height)
                grewAbove -> scroll.scrollBy(0, binding.content.height - oldHeight)
            }
        }
    }

    /** 머리말의 제목과 방의 머리(제목 · 종류와 상태 · 숫자 · 까닭). */
    private fun summarize(room: Room) {
        binding.pageHeader.pageTitle.text = getString(R.string.room_title, faces.luciaName(), faces.name(room.agent))
        binding.roomTitle.text = Plain.line(room.title)
        binding.roomMeta.text = WorkTexts.join(Plain.line(room.kindLabel), WorkTexts.roomStatus(this, room), Plain.line(room.rootLabel))
        // 목록의 줄과 같은 상태 표시(도는 방, 실패한 방).
        WorkGlyph.show(binding.roomMeta, WorkGlyph.of(room))
        binding.roomNumbers.text = WorkTexts.join(WorkTexts.roomNumbers(this, room), Format.agoOf(room.updatedAt))
        val note = room.note?.let(Plain::line).orEmpty()
        binding.roomNote.text = note
        binding.roomNote.isVisible = note.isNotEmpty()
        binding.roomNote.setTextColor(getColor(if (room.failed) R.color.danger else R.color.text_2))
    }

    private fun addLine(parent: LinearLayout, message: RoomMessage) {
        val inflater = LayoutInflater.from(this)
        val at = Format.agoOf(message.at)
        val view = when (RoomLine.of(message)) {
            RoomLine.PROGRESS -> ItemRoomProgressBinding.inflate(inflater, parent, false).apply {
                line.text = WorkTexts.join(Plain.line(message.kindLabel), Plain.line(message.body), at)
            }.root
            RoomLine.NOTICE -> ItemRoomNoticeBinding.inflate(inflater, parent, false).apply {
                line.text = WorkTexts.join(Plain.line(message.body), at)
            }.root
            RoomLine.SAY -> ItemRoomSayBinding.inflate(inflater, parent, false).apply {
                faces.bind(face, message.from)
                name.text = faces.name(message.from)
                meta.text = WorkTexts.join(Plain.line(message.kindLabel), at)
                // 표가 든 말은 글과 표로 갈라 blocks에 놓는다(비면 둘 다 숨는다).
                markdown.renderBody(text, blocks, message.body)
                bindFiles(files, message.files)
            }.root
        }
        // 앞의 말이 더해졌는지 알 수 있게 줄마다 말의 id를 적어 둔다.
        view.tag = message.id
        parent.addView(view)
    }

    // ------------------------------------------------------------------ 파일

    /** 그림이어도 파일 줄로 보인다(자주 다시 그리는 줄에 그림 받기를 묶지 않는다). 상자 안의 상자를 만들지 않는다. */
    private fun bindFiles(container: LinearLayout, files: List<FileRef>) {
        container.isVisible = files.isNotEmpty()
        for (file in files) {
            val b = ItemFileBinding.inflate(LayoutInflater.from(this), container, false)
            b.thumb.setImageResource(FileIcons.of(file))
            b.name.text = file.name
            b.meta.text = Format.fileMeta(this, file)
            b.save.isVisible = file.available
            b.root.setOnClickListener { openFile(file) }
            b.save.setOnClickListener { saveFile(file) }
            container.addView(b.root)
        }
    }

    /** 받을 수 없는 파일(에이전트가 만든 것은 보통 그렇다)과 지워진 파일은 받으러 가지 않고 까닭을 알린다. */
    private fun available(file: FileRef): Boolean {
        if (file.available) return true
        Toast.makeText(this, if (file.gone) R.string.file_gone else R.string.file_unreachable, Toast.LENGTH_SHORT).show()
        return false
    }

    private fun openFile(file: FileRef) {
        if (!available(file) || preview?.isShowing == true) return
        preview = FilePreview.show(this, file, ::saveFile)
    }

    private fun saveFile(file: FileRef) {
        if (!available(file)) return
        pendingSave = file
        createDocument.launch(file.name)
    }

    private fun saveTo(file: FileRef, uri: Uri) {
        lifecycleScope.launch {
            Toast.makeText(this@RoomActivity, getString(R.string.file_downloading, file.name), Toast.LENGTH_SHORT).show()
            val local = try {
                FileActions.fetch(this@RoomActivity, file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@RoomActivity, FileActions.describeFailure(this@RoomActivity, e), Toast.LENGTH_SHORT).show()
                return@launch
            }
            runCatching { FileActions.copyTo(this@RoomActivity, local, uri) }
                .onSuccess { Toast.makeText(this@RoomActivity, R.string.file_saved, Toast.LENGTH_SHORT).show() }
                .onFailure { Toast.makeText(this@RoomActivity, R.string.file_failed, Toast.LENGTH_SHORT).show() }
        }
    }

    companion object {
        private const val EXTRA_ID = "room_id"
        private const val KEY_PENDING_SAVE = "pending_save"

        fun start(context: Context, roomId: String) {
            context.startActivity(Intent(context, RoomActivity::class.java).putExtra(EXTRA_ID, roomId))
        }
    }
}
