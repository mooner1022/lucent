package dev.mooner.lucent.ui.common

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.core.animation.doOnEnd
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.mooner.lucent.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 옆(끝 쪽)에서 들어오는 시트. 세로 바는 서지만 판을 대화 옆에 나란히 두기에는 좁은 화면(펼친 폴더블)에서 "지금"을 잠깐
 * 띄울 때 쓴다(docs/design.md 6장). 아래에서 올라오는 [SheetDialog]와 짝이다: 같은 어둠(`scrim`)이 들어온 만큼 짙어지고,
 * 같은 길이로 들어오고 나간다. 움직임 줄이기가 켜져 있으면 바로 나타나고 사라진다.
 *
 * - **면과 자리는 이 클래스가 정한다**(아래 시트와 다르다): 뜬 면(`bg_side_sheet`, `radius_l`)이 넓은 화면에서 펴 두는 옆 판과
 *   같은 자리(폭 `side_pane_width`, 가장자리와 시스템 막대에서 `space_m`)에 뜬다. 내용 레이아웃은 그 안을 채우고 면의 모서리에
 *   맞춰 잘린다. 화면 가장자리에 붙지 않으므로 면을 막대 뒤로 잇지 않는다.
 * - 바깥(어둠)을 누르거나 뒤로 가면 닫힌다.
 */
class SideSheet(context: Context) : ComponentDialog(context, R.style.ThemeOverlay_Lucent_SideSheet) {

    private var animator: ValueAnimator? = null
    private var dismissing = false
    private val motion = Motion.enabled(context)
    private val scrimColor = context.getColor(R.color.scrim)
    private val root = FrameLayout(context)
    private val panel = FrameLayout(context)

    init {
        val res = context.resources
        val edge = res.getDimensionPixelSize(R.dimen.space_m)
        panel.setBackgroundResource(R.drawable.bg_side_sheet)
        panel.clipToOutline = true
        panel.elevation = res.getDimension(R.dimen.elevation_bar)
        // 면의 빈 곳을 누른 것이 바깥을 누른 것이 되지 않게 면이 누름을 받는다.
        panel.isClickable = true
        panel.isSoundEffectsEnabled = false
        root.addView(panel, FrameLayout.LayoutParams(res.getDimensionPixelSize(R.dimen.side_pane_width), MATCH_PARENT, Gravity.END))
        root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        root.isSoundEffectsEnabled = false
        root.setOnClickListener { dismiss() }
        super.setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            panel.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = bars.left + edge
                topMargin = bars.top + edge
                rightMargin = bars.right + edge
                bottomMargin = max(bars.bottom, ime.bottom) + edge
            }
            insets
        }
    }

    /** 시트의 내용. 면 안을 채운다. */
    override fun setContentView(view: View) {
        panel.removeAllViews()
        panel.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 창은 화면 전체다: 어둠이 시스템 막대 뒤까지 닿고, 막대의 글자·단추는 테마의 밝기를 따른다.
        val window = window ?: return
        window.setLayout(MATCH_PARENT, MATCH_PARENT)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        val light = ColorUtils.calculateLuminance(context.getColor(R.color.canvas)) > LIGHT_SURFACE
        WindowCompat.getInsetsController(window, window.decorView).run {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    override fun onStart() {
        super.onStart()
        if (dismissing) return
        if (!motion) {
            setScrim(1f)
            return
        }
        panel.visibility = View.INVISIBLE
        setScrim(0f)
        panel.doOnLayout {
            panel.translationX = away()
            panel.visibility = View.VISIBLE
            slide(0f, Motion.ARRIVE, Motion.enter)
        }
    }

    override fun dismiss() {
        if (dismissing) return
        if (!motion || !panel.isLaidOut || !isShowing) {
            removeWindow()
            return
        }
        dismissing = true
        slide(away(), Motion.STANDARD, Motion.move) {
            removeWindow()
            dismissing = false
        }
    }

    /** 화면이 사라질 때 함께 닫는다(회전이나 접기 뒤에 시트만 남지 않게). 닫힐 때 할 일이 있으면 [onDismiss]로 준다. */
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

    /** 면이 화면 밖으로 다 나가는 거리. 면이 붙은 쪽(끝 쪽)으로 나간다. */
    private fun away(): Float =
        if (root.layoutDirection == View.LAYOUT_DIRECTION_RTL) -panel.right.toFloat() else (root.width - panel.left).toFloat()

    private fun slide(target: Float, duration: Long, interpolator: TimeInterpolator, onEnd: (() -> Unit)? = null) {
        animator?.cancel()
        val far = abs(away())
        animator = ValueAnimator.ofFloat(panel.translationX, target).apply {
            this.duration = duration
            this.interpolator = interpolator
            addUpdateListener {
                val x = it.animatedValue as Float
                panel.translationX = x
                if (far > 0f) setScrim(1f - abs(x) / far)
            }
            if (onEnd != null) doOnEnd { onEnd() }
            start()
        }
    }

    /** 뒤의 어둠: 테마의 `scrim`이 면이 들어온 만큼([visible], 0~1) 짙어진다. */
    private fun setScrim(visible: Float) {
        val alpha = (Color.alpha(scrimColor) * visible.coerceIn(0f, 1f)).roundToInt()
        root.setBackgroundColor(ColorUtils.setAlphaComponent(scrimColor, alpha))
    }

    private companion object {
        /** 이보다 밝은 바탕 위에서는 막대의 글자·단추가 어둡다. */
        const val LIGHT_SURFACE = 0.5
    }
}
