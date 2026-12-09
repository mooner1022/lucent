package dev.mooner.lucent.ui.agents

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnNextLayout
import androidx.core.view.isEmpty
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.shape.ShapeAppearanceModel
import dev.mooner.lucent.LucentHub
import dev.mooner.lucent.LucentHub.WorkChange
import dev.mooner.lucent.R
import dev.mooner.lucent.data.RoomLists
import dev.mooner.lucent.databinding.ItemWorkRowBinding
import dev.mooner.lucent.databinding.ViewWorkGroupBinding
import dev.mooner.lucent.databinding.ViewWorkSummaryBinding
import dev.mooner.lucent.net.LinkState
import dev.mooner.lucent.protocol.Agent
import dev.mooner.lucent.protocol.ErrorCodes
import dev.mooner.lucent.protocol.Room
import dev.mooner.lucent.protocol.TaskItem
import dev.mooner.lucent.protocol.Work
import dev.mooner.lucent.ui.common.Format
import dev.mooner.lucent.ui.common.Plain
import dev.mooner.lucent.ui.common.Rows
import dev.mooner.lucent.ui.common.Sections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 맡은 일·에이전트·대화방의 목록(사양 6.9~6.11, 12.9, 결정 0077). 한 개가 **한 갈래**([part])를 [sections]에 그리고, 읽는 일도
 * 여기서 한다. 맡은 일 자리([WorkTab])의 세 갈래와 "지금"(좁은 화면의 시트 [NowSheet], 넓은 화면의 대화 옆 판)이 같이 쓴다.
 * **보기만 한다.**
 *
 * - [Part.NOW]: 한 줄 요약과, 끝나지 않은 맡은 일의 상태별 묶음(기다리는 중 → 하는 중 → 예정). 끝난 것은 없다.
 * - [Part.TASKS]: 같은 묶음 셋과 끝남. 묶는 규칙은 [NowGroups]다.
 * - [Part.AGENTS], [Part.ROOMS]: 묶음 하나. 갈래의 이름은 자리의 큰 제목이 말하므로 묶음에 이름을 달지 않는다.
 *
 * 읽기:
 * - 에이전트 목록은 허브가 받아 기기에 둔다(`hub.agents`). 연결이 없어도 마지막 목록이 보인다.
 * - 맡은 일(NOW·TASKS)과 대화방(ROOMS)은 그 갈래가 보일 때만 여기서 읽는다: 보이게 될 때([active]), 연결될 때마다, `tasks`·`rooms`
 *   프레임이 올 때마다. 그 프레임은 상자에 남지 않으므로 끊겨 있던 동안 바뀐 것은 다시 연결될 때 읽어야 안다. 기기에 두지 않는다.
 * - 대화방은 쪽으로 온다. 맨 아래에 닿으면 다음 쪽을 읽고, `rooms` 프레임이 오면 첫 쪽을 다시 읽어 `id`로 합친다([RoomLists]).
 *
 * 보이지 않는 동안([active]가 false)에는 허브를 지켜보지도 않는다. 그래서 시트처럼 잠깐 쓰고 버려도 남는 것이 없다.
 */
class WorkPane(
    private val activity: AppCompatActivity,
    private val hub: LucentHub,
    private val scroll: ScrollView,
    private val sections: LinearLayout,
    part: Part,
    private val surface: Surface = Surface.CANVAS,
    active: Boolean = true,
) {
    enum class Part { NOW, TASKS, AGENTS, ROOMS }

    /**
     * 목록이 놓이는 면. 묶음의 면과 그 안의 자리(아이콘 자리, 그림이 없는 얼굴 자리)가 바탕과 갈리도록 색을 고른다.
     *
     * - [CANVAS] 바탕 위(맡은 일 자리): 채운 면의 묶음, 바탕색 자리.
     * - [RAISED] 뜬 면 위(시트): 뜬 면 위의 면, 바탕색 자리.
     * - [PANE] 채운 면 위(넓은 화면의 옆 판): 바탕색 묶음, 채운 면의 자리.
     */
    enum class Surface(@DrawableRes internal val group: Int, @DrawableRes internal val glyph: Int, @DrawableRes internal val mark: Int) {
        CANVAS(R.drawable.bg_group, R.drawable.bg_glyph, R.drawable.bg_tile),
        RAISED(R.drawable.bg_group_raised, R.drawable.bg_glyph, R.drawable.bg_tile),
        PANE(R.drawable.bg_group_canvas, R.drawable.bg_glyph_pane, R.drawable.bg_tile_pane),
    }

    private val faces by lazy { AgentFaces(activity, hub) }
    private val lifecycleScope get() = activity.lifecycleScope
    private fun getString(id: Int): String = activity.getString(id)
    private fun px(id: Int): Int = activity.resources.getDimensionPixelSize(id)

    /** 줄 앞자리의 얼굴 그림: 자리(38dp)의 30%쯤으로 깎는다. 아이콘 자리·글자 자리와 같은 모서리다. */
    private val faceShape by lazy { ShapeAppearanceModel.builder(activity, R.style.ShapeAppearance_Lucent_FaceSmall, 0).build() }

    /** 읽은 맡은 일. 아직 읽지 못했으면 null이다. */
    private var tasks: List<TaskItem>? = null
    private var tasksError: String? = null
    private var tasksJob: Job? = null

    /** 지금까지 받은 대화방들. 아직 읽지 못했으면 null이다. */
    private var rooms: RoomLists.State? = null
    private var roomsError: String? = null
    private var roomsJob: Job? = null
    private var loadingMore = false

    private var renderPosted = false
    private var online = false

    /** 보이는 동안 허브를 지켜보는 일. */
    private var watching: Job? = null

    /** 그리는 갈래. 바꾸면 그 갈래에 필요한 것을 다시 읽고 바로 다시 그린다. */
    var part: Part = part
        set(value) {
            if (field == value) return
            field = value
            if (!active) return
            if (online) reload()
            render()
        }

    /**
     * 목록이 화면에 보이는가. 보이지 않는 동안에는 읽지도 그리지도 않는다(다른 자리에 가 있을 때, 시트가 닫혔을 때, 대화 옆의
     * 판이 접혀 있을 때). 보이게 되면 받아 둔 것을 바로 그리고 다시 읽는다.
     */
    var active: Boolean = active
        set(value) {
            if (field == value) return
            field = value
            if (value) start() else stop()
        }

    /**
     * 맨 아래에 닿으면 대화방의 다음 쪽을 읽는다. 창 안의 무엇이 굴러도 불리므로(대화 목록도) 대화방 갈래가 보일 때만 본다.
     * 스크롤 콜백 안에서 바로 줄을 바꾸지 않고 다음 차례로 미룬다.
     */
    private val onScrolled = ViewTreeObserver.OnScrollChangedListener {
        if (this.active && this.part == Part.ROOMS && atBottom()) scroll.post { loadMoreRooms() }
    }

    init {
        // 구르는 곳의 스크롤 듣개는 틀(TabPage)이 쓰므로 창의 것에 건다. 창에 붙어 있는 동안에만 건다(시트는 열 때마다 창이 새것이다).
        scroll.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = listen(v, true)
            override fun onViewDetachedFromWindow(v: View) = listen(v, false)
        })
        if (scroll.isAttachedToWindow) listen(scroll, true)
        if (active) start()
    }

    private fun listen(view: View, on: Boolean) {
        val observer = view.viewTreeObserver
        if (!observer.isAlive) return
        observer.removeOnScrollChangedListener(onScrolled)
        if (on) observer.addOnScrollChangedListener(onScrolled)
    }

    private fun start() {
        watching?.cancel()
        watching = lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 화면이 앞에 올 때와 연결될 때마다 다시 읽는다(끊겨 있던 동안의 `tasks`·`rooms` 프레임은 오지 않는다).
                online = false
                launch {
                    hub.link.collect {
                        val now = it is LinkState.Online
                        if (now && !online) reload()
                        online = now
                        renderSoon()
                    }
                }
                launch {
                    hub.welcome.collect {
                        // 연결되고 나서야 무엇을 할 수 있는 데몬인지 알게 됐다면 그때 읽는다.
                        if (online && unread()) reload()
                        renderSoon()
                    }
                }
                launch { hub.agents.agents.collect { renderSoon() } }
                launch { hub.agents.faces.collect { renderSoon() } }
                launch { hub.profile.face.collect { renderSoon() } }
                launch { hub.profile.name.collect { renderSoon() } }
                launch {
                    hub.workChanges.collect {
                        when (it) {
                            WorkChange.TASKS -> if (showsTasks()) loadTasks()
                            WorkChange.ROOMS -> if (part == Part.ROOMS) loadRooms()
                        }
                    }
                }
            }
        }
        render()
    }

    private fun stop() {
        watching?.cancel()
        watching = null
        tasksJob?.cancel()
        roomsJob?.cancel()
        loadingMore = false
        online = false
    }

    // ------------------------------------------------------------------ 읽기

    private fun showsTasks(): Boolean = part == Part.NOW || part == Part.TASKS

    /** 이 갈래에 필요한 것을 아직 읽지 못했고 읽는 중도 아닌가. */
    private fun unread(): Boolean = when (part) {
        Part.NOW, Part.TASKS -> tasks == null && tasksJob?.isActive != true
        Part.ROOMS -> rooms == null && roomsJob?.isActive != true
        Part.AGENTS -> false
    }

    /** 지금 갈래에 필요한 것만 읽는다. 에이전트 목록은 허브가 읽는다. */
    private fun reload() {
        when (part) {
            Part.NOW, Part.TASKS -> loadTasks()
            Part.ROOMS -> loadRooms()
            Part.AGENTS -> Unit
        }
    }

    private fun loadTasks() {
        if (!Work.tasks(hub.welcome.value)) return
        tasksJob?.cancel()
        tasksJob = lifecycleScope.launch {
            try {
                tasks = hub.tasks()
                tasksError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tasksError = e.message ?: getString(R.string.work_load_failed)
            }
            renderSoon()
        }
    }

    /** 첫 쪽을 (다시) 읽는다. 뒤 쪽까지 받아 둔 것은 남긴다. */
    private fun loadRooms() {
        if (!Work.available(hub.welcome.value)) return
        roomsJob?.cancel()
        loadingMore = false
        roomsJob = lifecycleScope.launch {
            try {
                val page = hub.rooms()
                rooms = rooms?.let { RoomLists.refreshed(it, page) } ?: RoomLists.first(page)
                roomsError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                roomsError = e.message ?: getString(R.string.work_load_failed)
            }
            renderSoon()
        }
    }

    private fun loadMoreRooms() {
        if (!active || part != Part.ROOMS) return
        val state = rooms ?: return
        val next = state.next ?: return
        if (roomsJob?.isActive == true || hub.link.value !is LinkState.Online) return
        loadingMore = true
        renderSoon()
        roomsJob = lifecycleScope.launch {
            try {
                rooms = RoomLists.appended(state, hub.rooms(next))
                roomsError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: LucentHub.CallFailed) {
                // 자리표가 낡았다(그사이 목록이 크게 바뀌었다): 다음에 첫 쪽부터 다시 읽게 한다.
                if (e.code == ErrorCodes.BAD_PARAMS) rooms = null
                roomsError = e.message ?: getString(R.string.work_load_failed)
            } catch (e: Exception) {
                roomsError = e.message ?: getString(R.string.work_load_failed)
            } finally {
                loadingMore = false
            }
            renderSoon()
        }
    }

    private fun atBottom(): Boolean = !scroll.canScrollVertically(1)

    // ------------------------------------------------------------------ 그리기

    /** 여러 값이 한꺼번에 바뀌어도 한 번만 다시 그린다. */
    private fun renderSoon() {
        if (renderPosted || !active) return
        renderPosted = true
        scroll.post {
            renderPosted = false
            render()
        }
    }

    private fun render() {
        if (!active) return
        sections.removeAllViews()
        val welcome = hub.welcome.value
        val online = hub.link.value is LinkState.Online
        when {
            // 아직 한 번도 연결되지 않아 어떤 데몬인지 모른다.
            welcome == null -> waiting(group(), online, null, ::reload)
            // 이 기능이 없는 데몬이다(화면을 연 뒤에 그런 데몬으로 바뀌었을 수도 있다).
            !Work.available(welcome) -> note(group(), getString(R.string.work_unsupported))
            part == Part.AGENTS -> agentsPart()
            part == Part.ROOMS -> roomsPart(online)
            !Work.tasks(welcome) -> note(group(), getString(R.string.work_tasks_unsupported))
            else -> tasksPart(online)
        }
    }

    /** 맡은 일: "지금"이면 한 줄 요약과 끝나지 않은 묶음들, 맡은 일 갈래면 끝난 묶음까지. */
    private fun tasksPart(online: Boolean) {
        val list = tasks
        if (list == null) {
            waiting(group(), online, tasksError, ::loadTasks)
            return
        }
        val now = part == Part.NOW
        // 맡은 일이 없으면 요약이 그 말을 한다("지금 맡은 일이 없어요").
        if (now) summary(WorkTexts.nowSummary(activity, NowGroups.summary(list)))
        val groups = NowGroups.of(list, finished = !now)
        if (groups.isEmpty() && !now) note(group(), getString(R.string.work_tasks_empty))
        for (bundle in groups) {
            // 끝난 것은 세지 않는다(지난 하루 치일 뿐이라 수가 뜻이 없다).
            val rows = group(WorkTexts.groupTitle(bundle.kind), bundle.tasks.size.takeIf { bundle.kind != NowGroups.Kind.FINISHED })
            // 대화방으로 가는 줄이 섞여 있으면 화살표가 없는 줄도 그 자리를 비워 둔다: 때가 같은 세로줄에 놓인다.
            val mixed = bundle.tasks.any { !it.room.isNullOrEmpty() }
            for (task in bundle.tasks) taskRow(rows, task, keepEnd = mixed)
        }
    }

    private fun agentsPart() {
        val rows = group()
        val list = hub.agents.agents.value
        if (list.isEmpty()) note(rows, getString(R.string.work_agents_empty)) else for (agent in list) agentRow(rows, agent)
    }

    private fun roomsPart(online: Boolean) {
        val rows = group()
        val state = rooms
        when {
            state == null -> waiting(rows, online, roomsError, ::loadRooms)
            state.rooms.isEmpty() -> note(rows, getString(R.string.work_rooms_empty))
            else -> {
                for (room in state.rooms) roomRow(rows, room)
                if (loadingMore) note(rows, getString(R.string.work_more_loading))
            }
        }
        // 받은 것이 화면보다 짧으면 굴릴 것이 없어 다음 쪽을 읽을 기회가 없다. 새 줄의 자리가 잡힌 뒤에 본다
        // (그 전에는 빈 목록의 높이로 재어 늘 "끝"이다). 방금 읽지 못했다면 스스로 다시 읽지 않는다(굴리면 다시 읽는다).
        if (state != null && roomsError == null) scroll.doOnNextLayout { scroll.post { if (atBottom()) loadMoreRooms() } }
    }

    /** 아직 읽지 못한 묶음: 읽는 중, 연결을 기다림, 읽지 못함(누르면 다시 읽는다). */
    private fun waiting(rows: LinearLayout, online: Boolean, error: String?, retry: () -> Unit) {
        when {
            !online -> note(rows, getString(R.string.work_offline))
            error != null -> note(rows, Plain.line(error), getString(R.string.work_retry), retry)
            else -> note(rows, getString(R.string.work_loading))
        }
    }

    // ------------------------------------------------------------------ 묶음

    /**
     * 묶음 하나를 더하고 줄을 넣을 면을 돌려준다. [title]이 있으면 면 위에 묶음의 이름과 수([count], 없으면 이름만)를 적는다.
     * 설정의 묶음([Sections])과 같은 짜임이되, 이름이 없는 묶음과 수가 붙는 이름이 있어 따로 둔다.
     */
    private fun group(@StringRes title: Int? = null, count: Int? = null): LinearLayout {
        val b = ViewWorkGroupBinding.inflate(LayoutInflater.from(activity), sections, false)
        if (title != null) {
            b.groupHead.isVisible = true
            b.groupTitle.setText(title)
            if (count != null) {
                b.groupCount.isVisible = true
                b.groupCount.text = count.toString()
                b.groupTitle.contentDescription = activity.getString(R.string.work_group_count, getString(title), count)
            }
        }
        b.groupRows.setBackgroundResource(surface.group)
        // 줄을 누를 때의 물결이 면의 둥근 모서리 밖으로 나가지 않게 한다.
        b.groupRows.clipToOutline = true
        // 묶음 사이를 띄운다. 맨 앞의 묶음은 제목(이나 시트의 머리) 바로 아래에 붙는다.
        if (!sections.isEmpty()) (b.root.layoutParams as ViewGroup.MarginLayoutParams).topMargin = px(R.dimen.space_xl)
        sections.addView(b.root)
        return b.groupRows
    }

    /** "지금"의 한 줄 요약. 묶음들 위에 놓인다. */
    private fun summary(text: String) {
        ViewWorkSummaryBinding.inflate(LayoutInflater.from(activity), sections, true).root.text = text
    }

    // ------------------------------------------------------------------ 줄

    private fun taskRow(rows: LinearLayout, task: TaskItem, keepEnd: Boolean) {
        val b = row(rows)
        val agent = task.agent
        val tile = WorkGlyph.tile(task)
        when {
            // 기다리는 중·예정·끝난 것: 상태의 아이콘 자리. 읽어 주는 글은 상태의 글이다.
            tile != null -> glyph(b, tile, WorkTexts.taskState(activity, task))
            // 하는 중(과 모르는 상태): 맡은 이의 얼굴. 루시아가 하는 일이면 루시아다.
            agent != null -> faces.bind(b.face, agent)
            else -> faces.bindLucia(b.face)
        }
        b.rowTitle.text = Plain.line(task.title)
        meta(b, WorkTexts.taskLine(activity, task, agent?.let(faces::name)), WorkGlyph.tone(task))
        // 예정된 일은 때가 아직 오지 않았다: 바뀐 때를 적으면 지난 일처럼 읽힌다.
        show(b.rowValue, if (task.state == NowGroups.SCHEDULED) "" else Format.agoOf(task.updatedAt).orEmpty())
        // 다른 에이전트에게 맡긴 작업은 그 대화방으로 간다.
        val room = task.room?.takeIf { it.isNotEmpty() }
        if (room != null) open(b) { RoomActivity.start(activity, room) } else still(b, keepEnd)
    }

    private fun agentRow(rows: LinearLayout, agent: Agent) {
        val b = row(rows)
        faces.bind(b.face, agent.id, agent.name, agent.main)
        b.rowTitle.text = faces.name(agent.id, agent.name, agent.main)
        meta(b, WorkTexts.agentLine(agent), WorkGlyph.tone(agent))
        b.rowValue.isVisible = false
        still(b)
    }

    private fun roomRow(rows: LinearLayout, room: Room) {
        val b = row(rows)
        faces.bind(b.face, room.agent)
        b.rowTitle.text = Plain.line(room.title)
        meta(b, WorkTexts.roomLine(activity, room, faces.name(room.agent)), WorkGlyph.tone(room))
        show(b.rowValue, Format.agoOf(room.updatedAt).orEmpty())
        open(b) { RoomActivity.start(activity, room.id) }
    }

    private fun row(rows: LinearLayout): ItemWorkRowBinding {
        // 줄 사이의 선은 글이 시작하는 곳부터 긋는다(앞자리 밑으로는 지나가지 않는다): 줄의 여백 + 앞자리 + 글과의 사이.
        Sections.divider(rows, px(R.dimen.row_pad) + px(R.dimen.work_lead) + px(R.dimen.space_m))
        val b = ItemWorkRowBinding.inflate(LayoutInflater.from(activity), rows, true)
        b.face.facePicture.shapeAppearanceModel = faceShape
        b.face.faceMark.setBackgroundResource(surface.mark)
        return b
    }

    /** 줄 앞자리에 얼굴 대신 상태의 아이콘 자리를 놓는다. 무엇을 그릴지는 [WorkGlyph]가 정했다. */
    private fun glyph(b: ItemWorkRowBinding, tile: WorkGlyph.Tile, says: String) {
        b.face.root.visibility = View.INVISIBLE
        b.rowGlyph.visibility = View.VISIBLE
        WorkGlyph.show(b.rowGlyph, b.rowGlyphIcon, tile, surface.glyph)
        b.rowGlyphIcon.contentDescription = says
    }

    /** 둘째 줄. 색은 [WorkGlyph.tone]이 정한 것이다. */
    private fun meta(b: ItemWorkRowBinding, text: CharSequence, tone: Int) {
        show(b.rowMeta, text)
        b.rowMeta.setTextColor(activity.getColor(tone))
    }

    private fun show(view: TextView, text: CharSequence) {
        view.text = text
        view.isVisible = text.isNotEmpty()
    }

    private fun open(b: ItemWorkRowBinding, action: () -> Unit) {
        b.rowChevron.isVisible = true
        b.root.setOnClickListener { action() }
    }

    /** 누를 것이 없는 줄. [keepEnd]면 화살표의 자리를 비워 둔다(누를 수 있는 줄과 섞이는 묶음에서). */
    private fun still(b: ItemWorkRowBinding, keepEnd: Boolean = false) {
        b.rowChevron.visibility = if (keepEnd) View.INVISIBLE else View.GONE
        b.root.isClickable = false
        b.root.background = null
    }

    /** 얼굴이 없는 안내 줄(비어 있음, 읽는 중, 읽지 못함). */
    private fun note(rows: LinearLayout, title: String, value: String = "", onClick: (() -> Unit)? = null) {
        val b = Rows.add(rows, title, note = value, onClick = onClick)
        b.rowTitle.setTextColor(activity.getColor(R.color.text_2))
    }
}
