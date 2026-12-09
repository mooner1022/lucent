package dev.mooner.lucent.ui.common

import android.app.Activity
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.Transition
import android.transition.TransitionSet
import android.view.View
import android.view.animation.Interpolator
import androidx.core.view.isVisible
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.interpolator.view.animation.LinearOutSlowInInterpolator
import dev.mooner.lucent.R

/**
 * 앱의 움직임을 정하는 한 곳(docs/design.md 12장). 길이는 셋, 곡선은 둘뿐이다.
 *
 * - [QUICK]: 누름에 답하는 작은 변화(단추가 생기고 사라짐, 점, 글의 바뀜).
 * - [STANDARD]: 자리가 바뀌는 것(상황 자리, 펼침, 옆의 판).
 * - [ARRIVE]: 들어오는 것(새 말, 화면).
 *
 * 들어오는 것은 [enter](빠르게 와서 천천히 멎는다), 자리를 옮기는 것은 [move]로 움직인다. 시스템의 "움직임 줄이기"
 * (애니메이션 배율 0)를 따른다: 꺼져 있으면 앱이 직접 돌리는 움직임도 멈추고 결과만 보인다.
 */
object Motion {
    const val QUICK = 120L
    const val STANDARD = 220L
    const val ARRIVE = 360L

    val enter: Interpolator = LinearOutSlowInInterpolator()
    val move: Interpolator = FastOutSlowInInterpolator()

    /** 작은 것이 생길 때의 처음 크기. */
    private const val POP_FROM = 0.7f

    fun enabled(context: Context): Boolean = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }.getOrDefault(true)

    /**
     * 작은 것(단추, 점)을 보이거나 숨긴다. 생길 때는 작게 튀어나오고 없어질 때는 옅어진다. 같은 상태를 다시 말하면 아무 일도 없다.
     * 목록의 스크롤 콜백 안에서 부르지 않는다(보이기·숨기기는 다음 차례로 미룬다).
     */
    fun pop(view: View, shown: Boolean) {
        val showing = view.isVisible && view.getTag(R.id.motion_leaving) != true
        if (showing == shown) return
        view.animate().cancel()
        view.setTag(R.id.motion_leaving, null)
        if (!enabled(view.context) || !view.isLaidOut && !shown) {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
            view.isVisible = shown
            return
        }
        if (shown) {
            if (!view.isVisible) {
                view.alpha = 0f
                view.scaleX = POP_FROM
                view.scaleY = POP_FROM
                view.isVisible = true
            }
            view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(QUICK).setInterpolator(enter).withEndAction(null).start()
        } else {
            view.setTag(R.id.motion_leaving, true)
            view.animate().alpha(0f).scaleX(POP_FROM).scaleY(POP_FROM).setDuration(QUICK).setInterpolator(move).withEndAction {
                view.setTag(R.id.motion_leaving, null)
                view.isVisible = false
                view.alpha = 1f
                view.scaleX = 1f
                view.scaleY = 1f
            }.start()
        }
    }

    /** 방금 생긴 것이 옅은 데서 드러난다(쓰는 중 줄, 말 아래의 단추 줄). */
    fun fadeIn(view: View) {
        if (!enabled(view.context)) return
        view.animate().cancel()
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(STANDARD).setInterpolator(enter).start()
    }

    /**
     * 나란한 두 화면을 제자리에서 바꾼다(자리를 옮길 때): 앞의 것이 옅어져 사라진 뒤 새것이 드러난다. 옆에서 밀려 들어오지
     * 않는다. [animate]가 아니거나 움직임을 줄였으면 바로 바꾼다. 부르기 전에 두 뷰에 걸린 움직임은 부르는 쪽이 멈춘다.
     */
    fun swap(leaving: View, entering: View, animate: Boolean = true) {
        if (leaving === entering) return
        if (!animate || !enabled(entering.context) || !leaving.isLaidOut) {
            leaving.isVisible = false
            leaving.alpha = 1f
            entering.alpha = 1f
            entering.isVisible = true
            return
        }
        entering.isVisible = false
        leaving.animate().alpha(0f).setDuration(QUICK / 2).setInterpolator(move).withEndAction {
            leaving.isVisible = false
            leaving.alpha = 1f
            entering.alpha = 0f
            entering.isVisible = true
            entering.animate().alpha(1f).setDuration(QUICK).setInterpolator(enter).withEndAction(null).start()
        }.start()
    }

    /** 자리와 크기가 바뀌는 것과 생기고 사라지는 것을 함께 움직이는 전환(상황 자리, 펼침, 옆의 판). */
    fun reflow(): Transition = TransitionSet()
        .addTransition(Fade(Fade.OUT).setDuration(QUICK))
        .addTransition(ChangeBounds())
        .addTransition(Fade(Fade.IN).setDuration(QUICK))
        .setOrdering(TransitionSet.ORDERING_TOGETHER)
        .setDuration(STANDARD)
        .setInterpolator(move)

    /**
     * 그림을 크게 보는 화면처럼 제자리에서 드러나는 화면: 옆에서 밀려 들어오지 않고 옅은 데서 나타났다 사라진다.
     * `onCreate`에서 부른다. 닫을 때의 전환을 미리 정할 수 없는 예전 기기에서는 `finish` 뒤에 [fadeOut]을 부른다.
     */
    fun fadeThrough(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, R.anim.fade_in, R.anim.hold)
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, R.anim.hold, R.anim.fade_out)
        } else {
            @Suppress("DEPRECATION")
            activity.overridePendingTransition(R.anim.fade_in, R.anim.hold)
        }
    }

    fun fadeOut(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            activity.overridePendingTransition(R.anim.hold, R.anim.fade_out)
        }
    }
}
