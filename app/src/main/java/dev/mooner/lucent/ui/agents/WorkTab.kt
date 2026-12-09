package dev.mooner.lucent.ui.agents

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.mooner.lucent.LucentHub
import dev.mooner.lucent.R
import dev.mooner.lucent.protocol.Welcome
import dev.mooner.lucent.protocol.Work
import dev.mooner.lucent.ui.common.Motion
import dev.mooner.lucent.ui.main.NavBar
import dev.mooner.lucent.ui.main.TabPage
import dev.mooner.lucent.ui.main.TabPane
import kotlinx.coroutines.launch

/**
 * 맡은 일 자리(docs/design.md 6장 "길", 사양 6.9~6.11, 12.9). 갈래 셋(맡은 일 · 에이전트 · 대화방)을 바 위 자리의 작은 바로
 * 옮겨 다니고, 큰 제목이 지금 갈래의 이름을 말한다. 목록을 읽고 그리는 일은 [WorkPane] 하나가 갈래를 바꿔 가며 한다.
 * **보기만 한다.**
 *
 * 갈래는 데몬이 할 수 있는 것만 보인다: 모두 [Work.available]이어야 하고, 맡은 일은 `tasks.list`가 더 있어야 한다([Work.tasks]).
 * 고른 갈래가 없어지면 남은 것의 첫째로 간다. 이 자리가 앞에 있는 동안에만 읽는다.
 */
class WorkTab(private val activity: AppCompatActivity, private val hub: LucentHub) : TabPane {

    private val page = TabPage(activity.layoutInflater, activity.getString(R.string.work_tasks))
    private val nav = NavBar(activity).apply {
        shape = NavBar.Shape.SECTIONS
        contentDescription = activity.getString(R.string.work_sections)
    }

    /** 지금 고른 갈래. */
    private var part = WorkPane.Part.TASKS

    /** 데몬이 할 수 있는 갈래들. */
    private var offered: List<WorkPane.Part> = emptyList()

    private val pane = WorkPane(activity, hub, page.scroll, page.body, part, active = false)

    override val view: View get() = page.root

    init {
        nav.onSelect = { id, again -> if (again) page.toTop() else select(WorkPane.Part.valueOf(id), animate = true) }
        offer(hub.welcome.value)
        // 데몬이 할 수 있는 것이 바뀌면(다른 데몬에 붙었다) 갈래를 맞춘다. 읽는 일은 없다.
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) { hub.welcome.collect { offer(it) } }
        }
    }

    override fun onShown() {
        pane.active = true
    }

    override fun onHidden() {
        pane.active = false
    }

    override fun applyInsets(top: Int, bottom: Int, side: Int) = page.applyInsets(top, bottom, side)

    /**
     * 이 자리를 [part] 갈래로 맞춘다("지금"의 "맡은 일에서 모두 보기"). 틀이 이 자리로 옮기기 전에 부른다.
     * [WorkPane.Part.NOW]는 갈래가 아니므로 맡은 일로 간다. 데몬에 없는 갈래면 그대로 둔다.
     */
    fun show(part: WorkPane.Part) {
        val target = if (part == WorkPane.Part.NOW) WorkPane.Part.TASKS else part
        if (target in offered) select(target, animate = false)
        page.toTop()
    }

    /** 갈래 바를 데몬에 맞춘다. 갈래가 하나도 없으면(이 기능이 없는 데몬) 바를 치우고, 목록 자리에 그 말이 보인다. */
    private fun offer(welcome: Welcome?) {
        offered = buildList {
            if (Work.tasks(welcome)) add(WorkPane.Part.TASKS)
            if (Work.available(welcome)) {
                add(WorkPane.Part.AGENTS)
                add(WorkPane.Part.ROOMS)
            }
        }
        nav.setItems(offered.map { NavBar.Item(it.name, icon(it), title(it)) })
        // 바를 감추지 않고 떼어 낸다: 틀은 바 위 자리가 비었을 때 목록의 아래 여백을 줄인다.
        if (offered.isEmpty()) {
            if (nav.parent != null) page.slot.removeView(nav)
        } else if (nav.parent == null) {
            page.slot.addView(nav, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        // 고른 갈래가 없어졌으면 남은 것의 첫째로 간다. 하나도 없으면 그대로 둔다(다시 생기면 그 갈래다).
        val target = if (part in offered) part else offered.firstOrNull() ?: part
        select(target, animate = false)
    }

    /** 갈래를 옮긴다: 목록과 큰 제목을 바꾸고 맨 위로 간다. [animate]면 새 목록이 옅은 데서 드러난다. */
    private fun select(target: WorkPane.Part, animate: Boolean) {
        if (target in offered) nav.select(target.name, animate)
        if (target == part) return
        part = target
        pane.part = target
        page.title = activity.getString(title(target))
        page.toTop()
        if (animate) Motion.fadeIn(page.body)
    }

    private fun icon(part: WorkPane.Part): Int = when (part) {
        WorkPane.Part.AGENTS -> R.drawable.ic_users
        WorkPane.Part.ROOMS -> R.drawable.ic_rooms
        else -> R.drawable.ic_list
    }

    @StringRes
    private fun title(part: WorkPane.Part): Int = when (part) {
        WorkPane.Part.AGENTS -> R.string.work_agents
        WorkPane.Part.ROOMS -> R.string.work_rooms
        else -> R.string.work_tasks
    }
}
