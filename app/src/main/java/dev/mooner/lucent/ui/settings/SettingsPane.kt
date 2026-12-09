package dev.mooner.lucent.ui.settings

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.mooner.lucent.BuildConfig
import dev.mooner.lucent.LucentHub
import dev.mooner.lucent.LucentHub.Notice
import dev.mooner.lucent.R
import dev.mooner.lucent.data.Route
import dev.mooner.lucent.net.AddressPolicy
import dev.mooner.lucent.net.LinkState
import dev.mooner.lucent.protocol.PROTOCOL_VERSION
import dev.mooner.lucent.protocol.Welcome
import dev.mooner.lucent.push.PushRegistrar
import dev.mooner.lucent.tools.NotificationWatcher
import dev.mooner.lucent.tools.ToolSpecs
import dev.mooner.lucent.tools.ToolSwitch
import dev.mooner.lucent.ui.common.CommandSheet
import dev.mooner.lucent.ui.common.FileActions
import dev.mooner.lucent.ui.common.Format
import dev.mooner.lucent.ui.common.Peeks
import dev.mooner.lucent.ui.common.Rows
import dev.mooner.lucent.ui.common.Sections
import dev.mooner.lucent.ui.main.TabPage
import dev.mooner.lucent.ui.main.TabPane
import dev.mooner.lucent.ui.setup.SetupActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 설정 자리: 일하는 방식(권한 모드·주 모델), 휴대폰 기능, 알림, 연결, 기록, 앱 정보를 한곳에 모았다. 자주 바꾸는 것이 먼저이고
 * 읽기만 하는 값은 끝이다(docs/design.md 8장 "설정"). 묶음은 채운 면 하나씩이다(바탕 → 면 → 줄, 두 겹. [Sections], [Rows]).
 *
 * 틀(`ChatActivity`) 안에서 산다. 보이는 동안([onShown] ~ [onHidden])에만 읽고 그리며, 값이 바뀌면(연결 상태, 서버가 알려 준
 * 정보) [render]가 묶음을 처음부터 다시 만든다. 허브의 안내(`hub.notices`)와 답장 전의 물음은 틀이 맡는다.
 *
 * 만드는 일은 틀의 `onCreate` 안에서 일어난다(권한을 묻는 길은 화면이 시작되기 전에 등록해야 한다). 여기서는 읽지 않는다.
 */
class SettingsPane(private val activity: AppCompatActivity, private val hub: LucentHub) : TabPane {

    private val page = TabPage(activity.layoutInflater, activity.getString(R.string.settings_title))

    override val view: View get() = page.root

    private var shown = false

    /** 보이는 동안의 읽기(허브의 값 지켜보기, 서버 정보). 가려지면 멈춘다. */
    private var watching: Job? = null

    /** `GET /v1/me`로 새로 읽은 값(번호, 푸시 등록). */
    private var server: Welcome? = null
    private var pushBusy = false

    /** "일하는 방식" 묶음(권한 모드, 주 모델 등): 명령 목록은 허브가 기억한다. 읽지 못했으면 그 이유. */
    private var commandsError: String? = null

    private val notificationPermission =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { render() }

    private val locationPermission =
        activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.none { it }) Peeks.show(activity, getString(R.string.tool_location_denied), Notice.Level.WARNING)
            render()
        }

    init {
        // 시스템 설정(알림 권한, 알림 접근, 위치)에서 바꾸고 돌아오면 다시 본다. 자리가 틀 안에 있어 스스로는 알 수 없다.
        activity.lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && shown) recheck()
        })
    }

    override fun applyInsets(top: Int, bottom: Int, side: Int) = page.applyInsets(top, bottom, side)

    override fun onShown() {
        if (shown) return
        shown = true
        recheck()
        watching = activity.lifecycleScope.launch {
            // 틀이 뒤로 가 있는 동안에도 쉰다.
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 자리가 앞에 올 때마다 명령 목록을 다시 읽는다(지금 값은 다른 곳에서도 바뀐다).
                var loaded = false
                launch {
                    hub.link.collect {
                        if (it is LinkState.Online && !loaded) {
                            loaded = true
                            launch { loadCommands() }
                        }
                        render()
                    }
                }
                launch { hub.welcome.collect { render() } }
                launch { hub.commandTexts.collect { render() } }
                launch { hub.commandList.collect { render() } }
                launch { hub.modelSwitch.collect { render() } }
                launch { loadServer() }
            }
        }
    }

    override fun onHidden() {
        shown = false
        watching?.cancel()
        watching = null
    }

    /** 앞에 올 때마다: 알림 접근을 허용하고 돌아왔으면 알림 읽기를 붙이고, 권한에 따라 달라지는 줄을 다시 그린다. */
    private fun recheck() {
        if (hub.settings.toolNotifications) NotificationWatcher.start(activity)
        render()
    }

    // ------------------------------------------------------------------ 읽기

    private suspend fun loadServer() {
        server = try {
            hub.api.me()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        render()
    }

    private suspend fun loadCommands() {
        val welcome = hub.welcome.value ?: return
        if (!welcome.canCall("commands") || !welcome.canCall("command")) return
        try {
            val commands = hub.commands()
            // 지금 값을 알려 주지 않는 예전 데몬이면 명령마다 물어 답의 글에서 읽는다.
            for (command in commands.filter { it.current == null }) hub.command(command.name, null)
            commandsError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            commandsError = e.message ?: getString(R.string.command_load_failed)
        }
        render()
    }

    // ------------------------------------------------------------------ 그리기

    private fun render() {
        if (!shown) return
        val sections = page.body
        sections.removeAllViews()
        val welcome = hub.welcome.value

        // 자주 바꾸는 것이 먼저, 읽기만 하는 것이 나중이다(design.md 8장 "설정").
        if (welcome?.canCall("command") == true) workSection(sections)
        toolsSection(sections, welcome)
        notificationSection(sections, welcome)
        connectionSection(sections)
        historySection(sections)
        infoSection(sections, welcome)
    }

    /**
     * 일하는 방식: 서버가 알려 준 명령(권한 모드, 주 모델 등)마다 지금 값 한 줄. 누르면 "더하기" 시트와 같은 고르는 시트가
     * 열린다([CommandSheet]). 명령이 늘면 줄도 늘어난다.
     */
    private fun workSection(parent: LinearLayout) {
        val rows = Sections.add(parent, R.string.settings_work)
        val commands = hub.commandList.value
        when {
            commands.isNotEmpty() -> for (command in commands) {
                Rows.add(
                    rows, CommandSheet.title(activity, command), CommandSheet.icon(command),
                    value = CommandSheet.value(activity, hub, command), chevron = true,
                ) { CommandSheet.show(activity, hub, command) { render() } }
            }
            commandsError != null -> Rows.add(rows, getString(R.string.command_load_failed), R.drawable.ic_warning, note = commandsError.orEmpty())
            else -> Rows.add(rows, getString(R.string.mode_loading))
        }
    }

    /**
     * 휴대폰 기능: 루시아에게 내주는 기능의 스위치(사양 7.2). 스위치는 "내줄지"이고, 휴대폰 권한은 따로 줄의 글로 알린다
     * (스위치를 켜면 권한을 묻는다). 루시아가 실제로 부르려면 관리 페이지에서 범위도 켜야 한다.
     */
    private fun toolsSection(parent: LinearLayout, welcome: Welcome?) {
        val rows = Sections.add(parent, R.string.settings_tools, R.string.settings_tools_hint)
        val settings = hub.settings
        if (welcome != null && !welcome.hasScope(ToolSpecs.SCOPE)) {
            Rows.add(
                rows, getString(R.string.tools_scope_missing), R.drawable.ic_warning,
                note = getString(R.string.tools_scope_missing_value), attention = true,
            )
        }
        val offered = hub.tools.offeredNames()
        if (hub.link.value is LinkState.Online && welcome != null && offered.isNotEmpty() && offered == hub.sentToolNames && welcome.tools.isEmpty()) {
            Rows.add(
                rows, getString(R.string.tools_unsupported), R.drawable.ic_warning,
                note = getString(R.string.tools_unsupported_value), attention = true,
            )
        }

        val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = fine || granted(Manifest.permission.ACCESS_COARSE_LOCATION)
        // 이름이 다 말하는 줄에는 안내를 두지 않는다. 해야 할 일(권한)과 마지막으로 쓴 때만 적는다.
        val locationNote = when {
            !settings.toolLocation -> ""
            !coarse -> getString(R.string.tool_location_need)
            !fine -> getString(R.string.tool_location_coarse)
            else -> used(null, ToolSwitch.LOCATION)
        }
        toolRow(
            rows, R.string.tool_location, R.drawable.ic_location, locationNote, settings.toolLocation,
            attention = settings.toolLocation && !coarse,
            onRowClick = if (settings.toolLocation && !fine) ({ askLocation() }) else null,
        ) { on ->
            settings.toolLocation = on
            hub.toolsChanged()
            if (on && !coarse) askLocation()
        }

        val allowed = NotificationWatcher.isAllowed(activity)
        // 다른 앱의 알림을 기록한다는 것은 켜기 전에 알아야 하는 일이라 늘 적는다.
        val noticesNote = when {
            !settings.toolNotifications -> getString(R.string.tool_notifications_hint)
            !allowed -> getString(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) R.string.tool_notifications_need_restricted else R.string.tool_notifications_need,
            )
            else -> used(R.string.tool_notifications_hint, ToolSwitch.NOTIFICATIONS)
        }
        toolRow(
            rows, R.string.tool_notifications, R.drawable.ic_clock, noticesNote, settings.toolNotifications,
            attention = settings.toolNotifications && !allowed,
            onRowClick = if (settings.toolNotifications && !allowed) ({ openListenerSettings() }) else null,
        ) { on ->
            settings.toolNotifications = on
            if (on) {
                if (NotificationWatcher.isAllowed(activity)) NotificationWatcher.start(activity) else openListenerSettings()
            } else {
                // 끄면 기록을 남기지 않는다.
                NotificationWatcher.stop()
                hub.tools.clearNotices()
            }
            hub.toolsChanged()
        }

        // 루시아가 내 이름으로 보낸다는 것도 켜기 전에 알아야 한다.
        val replyNote = when {
            !settings.toolNotifications -> getString(R.string.tool_reply_needs_log)
            settings.toolReply -> used(R.string.tool_reply_hint, ToolSwitch.REPLY)
            else -> getString(R.string.tool_reply_hint)
        }
        toolRow(rows, R.string.tool_reply, R.drawable.ic_reply, replyNote, settings.toolReply, enabled = settings.toolNotifications) { on ->
            settings.toolReply = on
            hub.toolsChanged()
        }
        if (settings.toolNotifications && settings.toolReply) {
            toolRow(rows, R.string.tool_reply_confirm, R.drawable.ic_ask, "", settings.replyConfirm) { on ->
                settings.replyConfirm = on
            }
        }
        if (settings.toolNotifications) {
            Rows.add(rows, getString(R.string.tool_log_clear), R.drawable.ic_delete, value = getString(R.string.tool_log_count, hub.tools.noticeCount())) {
                hub.tools.clearNotices()
                Peeks.show(activity, getString(R.string.tool_log_cleared), Notice.Level.SUCCESS)
                render()
            }
        }
    }

    /** 줄의 안내에 루시아가 마지막으로 쓴 때를 붙인다. [hint]가 없으면 쓴 때만 적는다. */
    private fun used(hint: Int?, switch: ToolSwitch): String {
        val at = hub.settings.toolUsedAt(switch)
        val last = if (at > 0) getString(R.string.tool_used, Format.ago(at)) else ""
        return listOf(hint?.let { getString(it) }.orEmpty(), last).filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun notificationSection(parent: LinearLayout, welcome: Welcome?) {
        val rows = Sections.add(parent, R.string.settings_notifications)

        // 꺼져 있으면 알림이 오지 않는다. 손봐야 하는 것이라 주의의 색이다.
        val granted = hub.notifier.canPost()
        Rows.add(
            rows, getString(R.string.settings_permission), R.drawable.ic_bell,
            value = getString(if (granted) R.string.permission_granted else R.string.permission_off), chevron = true,
            attention = !granted,
        ) { askPermission(granted) }

        val registered = (server?.push?.registered ?: welcome?.push?.registered) == true
        val pushText = when {
            !hub.push.isSupported -> getString(R.string.push_unsupported_build)
            welcome != null && !welcome.push.available -> getString(R.string.push_server_unavailable)
            pushBusy -> getString(R.string.push_registering)
            registered -> getString(R.string.push_registered)
            else -> getString(R.string.push_not_registered)
        }
        val canRegister = hub.push.isSupported && welcome?.push?.available == true && !pushBusy
        // Firebase 값이 없으면 넣는 화면으로 간다(빌드에 설정이 든 경우는 넣을 것이 없다).
        val canEnter = !hub.push.isSupported && hub.push.source != PushRegistrar.Source.BUILD
        val onPush: (() -> Unit)? = when {
            canRegister -> ({ registerPush() })
            canEnter -> ({ editPush() })
            else -> null
        }
        // 값을 넣으러 가는 줄에만 화살표가 있다. 등록은 그 자리에서 일어난다.
        Rows.add(
            rows, getString(R.string.settings_push), R.drawable.ic_cloud, value = pushText, chevron = canEnter,
            attention = !(registered && hub.push.isSupported) && !pushBusy, onClick = onPush,
        )

        Rows.switch(rows, getString(R.string.settings_preview), R.drawable.ic_eye, checked = hub.settings.previewInNotifications) {
            hub.settings.previewInNotifications = it
        }
    }

    /** 연결: 지금 상태, 주소와 토큰을 바꾸는 길 하나, 연결 해제. */
    private fun connectionSection(parent: LinearLayout) {
        val rows = Sections.add(parent, R.string.settings_connection)
        Rows.add(rows, getString(R.string.settings_status), R.drawable.ic_link, value = linkText(hub.link.value))
        val addresses = listOfNotNull(
            hub.settings.homeBase?.let { getString(R.string.settings_address_home, AddressPolicy.display(it)) },
            hub.settings.publicBase?.let { getString(R.string.settings_address_public, AddressPolicy.display(it)) },
        ).joinToString("\n")
        Rows.add(rows, getString(R.string.settings_addresses), R.drawable.ic_server, note = addresses, chevron = true, onClick = ::editConnection)
        // 무엇이 지워지는지는 누른 뒤의 확인 창이 말한다.
        Rows.add(rows, getString(R.string.settings_disconnect), R.drawable.ic_unlink, danger = true, onClick = ::confirmDisconnect)
    }

    private fun historySection(parent: LinearLayout) {
        val rows = Sections.add(parent, R.string.settings_history)
        Rows.switch(rows, getString(R.string.settings_owner_history), R.drawable.ic_forum, checked = hub.settings.importOwnerHistory) {
            hub.settings.importOwnerHistory = it
        }
        Rows.add(rows, getString(R.string.menu_refresh_history), R.drawable.ic_refresh) {
            activity.lifecycleScope.launch {
                hub.refreshHistory().fold(
                    onSuccess = { Toast.makeText(activity, getString(R.string.history_refreshed, it), Toast.LENGTH_SHORT).show() },
                    onFailure = { Toast.makeText(activity, R.string.history_refresh_failed, Toast.LENGTH_SHORT).show() },
                )
            }
        }
    }

    /**
     * 정보: 읽기만 하는 값들(앱과 서버의 판, 이 기기, 알림 받을 곳, 토큰 범위, 서버가 보낸 번호). 문제를 살필 때만 보므로 맨 끝에
     * 이름 · 값 한 줄씩으로 모은다. 아이콘을 두지 않는다.
     */
    private fun infoSection(parent: LinearLayout, welcome: Welcome?) {
        val rows = Sections.add(parent, R.string.settings_info)
        Rows.add(rows, getString(R.string.app_name), value = BuildConfig.VERSION_NAME)
        if (welcome == null) {
            Rows.add(rows, getString(R.string.settings_protocol), value = getString(R.string.settings_protocol_short, PROTOCOL_VERSION))
            return
        }
        Rows.add(rows, getString(R.string.settings_protocol), value = getString(R.string.settings_protocol_value, welcome.v, PROTOCOL_VERSION))
        Rows.add(rows, getString(R.string.settings_device_name), value = "${welcome.name.ifBlank { getString(R.string.unnamed) }} · ${welcome.client}")
        Rows.add(
            rows, getString(R.string.settings_notify_target),
            value = getString(
                when {
                    !welcome.notifyTarget -> R.string.notify_target_discord
                    // 한 대화(결정 0067)를 다루는 데몬은 알림을 앱 모두에 넣는다. 그 전의 데몬은 이 앱 하나다.
                    welcome.capabilities.sharedConversation -> R.string.notify_target_apps
                    else -> R.string.notify_target_app
                },
            ),
        )
        Rows.add(rows, getString(R.string.settings_scopes), value = if (welcome.scopes.isEmpty()) getString(R.string.scopes_none) else welcome.scopes.joinToString(", "))
        server?.let { Rows.add(rows, getString(R.string.settings_box), value = getString(R.string.settings_box_value, it.seq, it.acked)) }
    }

    // ------------------------------------------------------------------ 동작

    private fun editConnection() {
        activity.startActivity(Intent(activity, SetupActivity::class.java).putExtra(SetupActivity.EXTRA_EDIT, true))
    }

    /** 푸시에 쓸 Firebase 값은 연결 설정 화면에서 넣는다. 그 구역부터 보이게 연다. */
    private fun editPush() {
        activity.startActivity(
            Intent(activity, SetupActivity::class.java).putExtra(SetupActivity.EXTRA_EDIT, true).putExtra(SetupActivity.EXTRA_PUSH, true),
        )
    }

    private fun askPermission(granted: Boolean) {
        if (granted) return openNotificationSettings()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS).not() &&
            !granted(Manifest.permission.POST_NOTIFICATIONS) &&
            hub.settings.askedNotificationPermission
        ) {
            // 이미 거절했으면 시스템이 다시 묻지 않는다. 설정 화면으로 보낸다.
            openNotificationSettings()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hub.settings.askedNotificationPermission = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openNotificationSettings()
        }
    }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED

    /** 위치 권한을 묻는다. 이미 두 번 거절해 시스템이 더 묻지 않으면 앱 정보로 보낸다. */
    private fun askLocation() {
        val blocked = hub.settings.askedLocationPermission &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION) &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
        if (blocked) {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
            return
        }
        hub.settings.askedLocationPermission = true
        locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    /** 시스템의 알림 접근 화면. 안드로이드 11부터는 이 앱의 항목으로 바로 간다. */
    private fun openListenerSettings() {
        val component = ComponentName(activity, NotificationWatcher::class.java).flattenToString()
        val direct = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component)
        } else null
        val opened = direct != null && runCatching { activity.startActivity(direct) }.isSuccess
        if (!opened) runCatching { activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }

    private fun openNotificationSettings() {
        activity.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName),
        )
    }

    private fun registerPush() {
        pushBusy = true
        render()
        // 누른 일은 자리를 옮겨도 끝까지 한다. 결과는 돌아왔을 때 다시 읽는다.
        activity.lifecycleScope.launch {
            val ok = hub.push.registerCurrent()
            pushBusy = false
            Toast.makeText(activity, if (ok) R.string.push_register_done else R.string.push_register_failed, Toast.LENGTH_SHORT).show()
            if (shown) loadServer()
        }
    }

    private fun confirmDisconnect() {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.settings_disconnect_confirm_title)
            .setMessage(R.string.settings_disconnect_confirm_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.settings_disconnect) { _, _ ->
                activity.lifecycleScope.launch {
                    hub.disconnect()
                    FileActions.clear(activity)
                    // 연결이 없으면 틀도 있을 까닭이 없다. 처음 설정 화면만 남긴다.
                    activity.startActivity(
                        Intent(activity, SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                    )
                    activity.finish()
                }
            }
            .show()
    }

    private fun linkText(state: LinkState): String = when (state) {
        is LinkState.Online -> getString(R.string.status_online, getString(if (state.route == Route.HOME) R.string.route_home else R.string.route_public))
        is LinkState.Connecting, LinkState.Idle -> getString(R.string.status_connecting)
        is LinkState.Waiting -> getString(R.string.settings_status_waiting, state.reason)
        is LinkState.Throttled -> getString(R.string.status_throttled)
        is LinkState.Blocked -> getString(R.string.status_blocked)
    }

    // ------------------------------------------------------------------ 줄 만들기

    /**
     * 휴대폰 기능의 스위치 줄([Rows.switch]). 안내는 그때그때 바뀐다(권한이 필요하면 그렇게 적고 주의의 색으로 쓴다).
     * 스위치를 바꾸면 안내와 딸린 줄이 달라지므로 다시 그린다.
     */
    private fun toolRow(
        parent: LinearLayout, title: Int, icon: Int, note: String, checked: Boolean,
        enabled: Boolean = true, attention: Boolean = false, onRowClick: (() -> Unit)? = null, onChange: (Boolean) -> Unit,
    ) {
        Rows.switch(parent, getString(title), icon, note, checked, enabled, onRowClick, attention) { on ->
            onChange(on)
            // 스위치의 움직임이 끝난 뒤 다시 그린다.
            parent.post { render() }
        }
    }

    private fun getString(id: Int): String = activity.getString(id)

    private fun getString(id: Int, vararg args: Any?): String = activity.getString(id, *args)
}
