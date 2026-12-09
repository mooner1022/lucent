package dev.mooner.lucent.ui.common

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * 손끝의 답을 정하는 한 곳(docs/design.md 12장). 눌러서 무언가가 **정해질 때**만 답한다. 화면을 옮겨 다니는 누름(뒤로, 줄을 눌러
 * 다른 화면 열기)과 스크롤에는 답하지 않는다. 자리를 고르는 누름에는 `NavBar`만 답한다(다른 칸을 골랐을 때의 [tick]).
 * 길게 누름은 시스템이 스스로 답한다.
 *
 * - [tick]: 고르기. 스위치, 선택지, 펼치고 접기, 이모지·권하는 말을 입력창에 담기.
 * - [confirm]: 내보내기. 말 보내기, 카드의 버튼, 복사.
 * - [reject]: 하지 못했다. 보내지 못함, 칸에 넣은 값이 맞지 않음.
 *
 * 시스템의 "터치 진동" 설정을 그대로 따르므로 앱에 따로 끄는 스위치를 두지 않고, 진동 권한도 쓰지 않는다.
 */
object Haptics {
    fun tick(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun toggle(view: View, on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            view.performHapticFeedback(if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF)
        } else {
            tick(view)
        }
    }

    fun confirm(view: View) {
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK,
        )
    }

    fun reject(view: View) {
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS,
        )
    }
}
