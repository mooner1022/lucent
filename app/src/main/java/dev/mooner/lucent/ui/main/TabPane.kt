package dev.mooner.lucent.ui.main

import android.view.View

/**
 * 자리 하나(맡은 일 · 메모 · 설정). 대화는 틀(`ChatActivity`)이 직접 쥐고, 나머지 자리는 이 모양으로 틀에 끼운다
 * (docs/design.md 6장 "길").
 *
 * 자리는 틀의 화면(Activity) 안에서 산다: 수명은 틀을 따르고, 보이는 동안에만 읽고 그린다.
 */
interface TabPane {

    /** 자리 전체. 틀이 제 칸에 넣는다. */
    val view: View

    /** 이 자리가 앞에 왔다. 여기서부터 읽고 그린다. */
    fun onShown() {}

    /** 다른 자리로 갔다(또는 틀이 뒤로 갔다). 읽기를 멈춘다. */
    fun onHidden() {}

    /**
     * 틀이 알려 주는 여백. [top]은 상태 표시줄, [bottom]은 아래에 뜬 바와 내비게이션 막대(와 자판)가 차지하는 높이,
     * [side]는 넓은 화면에서 본문을 가운데로 묶는 좌우 여백이다.
     */
    fun applyInsets(top: Int, bottom: Int, side: Int)

    /** 뒤로 가기를 이 자리가 먼저 쓴다면 true(예: 열어 둔 것을 닫는다). 기본은 쓰지 않는다. */
    fun onBack(): Boolean = false
}
