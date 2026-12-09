package dev.mooner.lucent.ui.main

/**
 * 화면 폭에 따른 틀의 모양(docs/design.md 6장 "길"). 폭은 시스템 막대를 뺀, 틀이 쓰는 폭이다.
 *
 * 세로 바가 서는 폭과 "지금" 판을 대화 옆에 나란히 둘 수 있는 폭은 다르다. 펼친 폴더블처럼 그 사이에 있는 화면에서
 * 판을 나란히 두면 대화가 휴대폰보다 좁아진다. 그래서 그 사이에서는 판을 펴 두지 않고 잠깐 띄운다.
 */
enum class FrameShape {
    /** 좁다: 아래에 뜬 바. "지금"은 대화 머리말의 단추가 아래에서 올라오는 시트로 연다. */
    BAR,

    /** 넓다: 왼쪽의 세로 바. "지금"은 세로 바의 맨 위 칸이 옆에서 들어오는 시트로 잠깐 연다. */
    RAIL,

    /** 아주 넓다: 세로 바와, 대화 옆에 펴 두는 "지금" 판. */
    DOCK;

    /** 세로 바가 선다. */
    val rail: Boolean get() = this != BAR

    companion object {
        /** [railFrom]은 세로 바가 서는 폭(`wide_min_width`), [dockFrom]은 판을 나란히 두는 폭(`side_dock_min_width`)이다. */
        fun of(width: Int, railFrom: Int, dockFrom: Int): FrameShape = when {
            width >= dockFrom -> DOCK
            width >= railFrom -> RAIL
            else -> BAR
        }
    }
}
