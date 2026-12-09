package dev.mooner.lucent.ui.header

/** 루시아의 지금 상태가 화면에 주는 기색. 머리말의 상태 줄과 얼굴 곁의 둥근 점이 이 값을 함께 본다(docs/design.md 6장). */
enum class Mood {
    /** 연결돼 있고 아무 일도 없다. */
    CALM,
    /** 루시아가 답을 쓰거나 일을 하는 중이다. */
    ACTIVE,
    /** 루시아가 내 답(승인)을 기다린다. */
    ATTENTION,
    /** 연결하는 중이다. */
    CONNECTING,
    /** 연결이 없다(끊김, 막힘). */
    OFFLINE;

    /** 연결이 없다(연결하는 중도). 머리말의 꽃 가지와 맺음 줄이 흐려진다. */
    val quiet: Boolean get() = this == CONNECTING || this == OFFLINE
}
