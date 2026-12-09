package dev.mooner.lucent.ui.common

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.core.animation.doOnEnd
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.doOnLayout
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import dev.mooner.lucent.R
import kotlin.math.roundToInt

/**
 * 아래에서 올라오는 시트(StarLight의 `SlideBottomSheetDialog`를 옮겼다).
 *
 * 시트의 면(뜬 면, 윗모서리 `radius_xl`)은 내용 레이아웃이 그린다(`bg_sheet`. 메모처럼 제 색을 칠하는 시트도 있다). 이 클래스는
 * 세 가지를 맡는다.
 * - 올라오고 내려가는 움직임과 뒤의 어둠(`scrim`): 어둠은 시트가 올라온 만큼만 짙어지고, 손으로 끌어내릴 때도 따라간다.
 *   움직임 줄이기가 켜져 있으면 바로 나타나고 사라진다.
 * - 넓은 화면에서 본문과 같은 폭(`content_max_width`)으로 묶기.
 * - **시트의 면을 내비게이션 막대(와 올라온 키보드) 뒤까지 잇기.** Material의 시트 창은 막대 만큼을 제 틀(`container`,
 *   `coordinator`)의 여백으로 비워 두기도 하는데(`fitsSystemWindows`), 그 틀은 투명해서 그 띠에 뒤의 어두운 화면이 비친다.
 *   그래서 ① 창을 막대 뒤까지 쓰게 하고(틀의 `fitsSystemWindows`를 끄고 여백을 지운다. 내비게이션 막대는 투명하다),
 *   ② 시트 자신의 아래 여백도 끄고(테마 `Widget.Lucent.Sheet`의 `paddingBottomSystemWindowInsets`),
 *   ③ 같은 만큼(막대와 키보드 중 큰 쪽)을 면을 그리는 내용 레이아웃의 아래 여백으로 준다. 내용은 막대와 키보드 위에서 끝나고
 *   면만 그 뒤로 이어진다. 내용 레이아웃이 어떤 면을 칠하든(`bg_sheet`, 메모의 종이색) 같다: 이 클래스는 그 면을 건드리지 않는다.
 */
open class SheetDialog(context: Context) : BottomSheetDialog(context, R.style.ThemeOverlay_Lucent_Sheet) {

    private var animator: ValueAnimator? = null
    private var dismissing = false
    private var tracking = false
    private val motion = Motion.enabled(context)
    private val scrimColor = context.getColor(R.color.scrim)

    private val sheet: View? get() = findViewById(com.google.android.material.R.id.design_bottom_sheet)
    private val frame: View? get() = findViewById(com.google.android.material.R.id.container)
    private val coordinatorView: View? get() = findViewById(com.google.android.material.R.id.coordinator)
    private val scrim: View? get() = findViewById(com.google.android.material.R.id.touch_outside)

    init {
        behavior.skipCollapsed = true
        behavior.maxHeight = (context.resources.displayMetrics.heightPixels * MAX_HEIGHT_RATIO).toInt()
        behavior.maxWidth = context.resources.getDimensionPixelSize(R.dimen.content_max_width)
        behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) = Unit

            override fun onSlide(bottomSheet: View, slideOffset: Float) {
                if (!tracking || animator?.isRunning == true) return
                val parent = bottomSheet.parent as? View ?: return
                if (bottomSheet.height > 0) setScrim((parent.height - bottomSheet.top).toFloat() / bottomSheet.height)
            }
        })
    }

    override fun setContentView(view: View) {
        super.setContentView(view)
        extendBehindBars()
    }

    override fun setContentView(layoutResId: Int) {
        super.setContentView(layoutResId)
        extendBehindBars()
    }

    override fun setContentView(view: View, params: ViewGroup.LayoutParams?) {
        super.setContentView(view, params)
        extendBehindBars()
    }

    /**
     * 내비게이션 막대와 키보드만큼을 내용 레이아웃(면을 그리는 뷰)의 아래 여백으로 준다. 레이아웃이 정한 제 여백은 그대로 더한다.
     * 창 전체가 받는 틀(`container`)에서 여백을 읽는다: 시트 쪽으로 내려가는 길 어딘가에서 바뀌어도 값은 같다. 키보드가 올라와 있으면
     * 키보드가 막대를 포함하므로 둘 중 큰 쪽이 곧 내용이 올라서야 할 높이다.
     */
    private fun extendBehindBars() {
        val content = (sheet as? ViewGroup)?.getChildAt(0) ?: return
        val root = frame ?: return
        val own = content.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val below = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()).bottom
            if (content.paddingBottom != own + below) content.updatePadding(bottom = own + below)
            insets
        }
        root.doOnAttach { ViewCompat.requestApplyInsets(it) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // 창을 막대 뒤까지 쓴다. Material이 막대가 투명하지 않다고 보아 틀에 막대만큼의 여백을 두었다면 거둔다
        // (첫 배치 전이므로 여백이 그려지기 전에 지워진다).
        val window = window ?: return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        for (layer in listOf(frame, coordinatorView)) {
            layer ?: continue
            layer.fitsSystemWindows = false
            layer.setPadding(0, 0, 0, 0)
        }
        // 막대 뒤가 이제 시트의 면이다. 막대의 단추가 그 위에서 보이도록 면의 밝기에 맞춘다.
        val lightSurface = ColorUtils.calculateLuminance(context.getColor(R.color.raised)) > LIGHT_SURFACE
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = lightSurface
        frame?.let { ViewCompat.requestApplyInsets(it) }
    }

    override fun onStart() {
        super.onStart()
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        if (dismissing) return
        val sheet = sheet ?: return
        if (!motion) {
            tracking = true
            setScrim(1f)
            return
        }
        sheet.visibility = View.INVISIBLE
        setScrim(0f)
        sheet.doOnLayout {
            sheet.translationY = sheet.height.toFloat()
            sheet.visibility = View.VISIBLE
            tracking = true
            slide(sheet, 0f, Motion.ARRIVE, Motion.enter)
        }
    }

    override fun dismiss() {
        if (dismissing) return
        val sheet = sheet
        if (!motion || sheet == null || !sheet.isLaidOut || !isShowing || behavior.state == BottomSheetBehavior.STATE_HIDDEN) {
            removeWindow()
            return
        }
        dismissing = true
        slide(sheet, sheet.height.toFloat(), Motion.STANDARD, Motion.move) {
            removeWindow()
            dismissing = false
        }
    }

    /** 화면이 사라질 때 함께 닫는다(회전 뒤에 시트만 남지 않게). 닫힐 때 할 일이 있으면 [onDismiss]로 준다. */
    fun closeWith(activity: ComponentActivity, onDismiss: () -> Unit = {}) {
        val closer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_DESTROY) removeWindow() }
        activity.lifecycle.addObserver(closer)
        setOnDismissListener {
            activity.lifecycle.removeObserver(closer)
            onDismiss()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.removeAllListeners()
        animator?.cancel()
        dismissing = false
    }

    /** 창이 이미 화면과 함께 사라졌으면 창 관리자가 예외로 알린다. 그때는 할 일이 없다. */
    private fun removeWindow() {
        try {
            super.dismiss()
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun slide(sheet: View, target: Float, duration: Long, interpolator: TimeInterpolator, onEnd: (() -> Unit)? = null) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(sheet.translationY, target).apply {
            this.duration = duration
            this.interpolator = interpolator
            addUpdateListener {
                val y = it.animatedValue as Float
                sheet.translationY = y
                if (sheet.height > 0) setScrim(1f - y / sheet.height)
            }
            if (onEnd != null) doOnEnd { onEnd() }
            start()
        }
    }

    /** 뒤의 어둠: 테마의 `scrim`이 시트가 올라온 만큼([visible], 0~1) 짙어진다. */
    private fun setScrim(visible: Float) {
        val alpha = (Color.alpha(scrimColor) * visible.coerceIn(0f, 1f)).roundToInt()
        scrim?.setBackgroundColor(ColorUtils.setAlphaComponent(scrimColor, alpha))
    }

    private companion object {
        const val MAX_HEIGHT_RATIO = 0.85f
        /** 이보다 밝은 면 위에서는 막대의 단추가 어둡다. */
        const val LIGHT_SURFACE = 0.5
    }
}
