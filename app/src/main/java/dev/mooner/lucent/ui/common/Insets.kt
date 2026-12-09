package dev.mooner.lucent.ui.common

import android.graphics.Color
import android.os.Build
import android.view.View
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import dev.mooner.lucent.R
import kotlin.math.max

/**
 * 모든 화면의 시스템 막대 설정. 상태 표시줄과 내비게이션 막대를 투명하게 두고 창의 바탕이 그 뒤까지 이어지게 한다. 바탕의
 * 색이 테마를 따르므로 상태 표시줄 아이콘의 색도 테마를 따른다. 내비게이션 막대를 명시적으로 투명하게 주지 않으면 3버튼
 * 내비게이션에서 창이 막대 위까지만 쓰인다.
 */
fun ComponentActivity.enableAppEdgeToEdge() {
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
    )
    // 3버튼 내비게이션에서는 시스템이 막대 뒤에 반투명한 가림막을 깐다. 그러면 화면 맨 아래에 바탕과 다른 색의 띠가
    // 생기므로 끈다. 막대의 단추 색은 위의 설정이 테마에 맞춘다.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
}

/** 넓은 화면(태블릿·폴더블)에서 본문이 퍼지지 않도록, 가운데 [R.dimen.content_max_width]만 쓰게 하는 좌우 여백. */
fun sideInset(contentWidthPx: Int, resources: android.content.res.Resources): Int {
    val maxWidth = resources.getDimensionPixelSize(R.dimen.content_max_width)
    return max(0, (contentWidthPx - maxWidth) / 2)
}

/** 머리말 줄을 상태 표시줄 아래로 내리고, 그 아래로 줄의 높이([height], 토큰)를 지킨다. */
fun placeHeader(content: View, top: Int, height: Int) {
    content.updatePadding(top = top)
    if (content.minimumHeight != top + height) content.minimumHeight = top + height
}

/**
 * 쪽 화면(연결 설정 · 대화방)의 공통 틀: 바탕 위에 머리말 줄이 있고 그 아래에 본문([body])이 바로 놓인다. 따로 띄운 면은 없다.
 *
 * - 머리말 줄은 상태 표시줄 아래로 내린다. [bar]가 아니면(처음 연결하는 화면: 돌아갈 곳도 제목도 없다) 줄의 높이를 두지 않고
 *   상태 표시줄만큼만 비운다.
 * - 본문과 그 아래에 붙박인 것([footer])은 내비게이션 막대와 키보드 위까지만 쓴다. 그 뒤로는 창의 바탕이 이어진다.
 * - 넓은 화면에서는 본문과 [footer]만 좌우를 묶는다(머리말은 폭을 다 쓴다).
 * - 본문이 머리말 밑으로 지나가는 동안에만 머리말 아래의 가는 선([line])이 보인다.
 */
fun applyPageInsets(root: View, headerContent: View, body: ScrollView, line: View? = null, footer: View? = null, bar: Boolean = true) {
    val res = root.resources
    val headerHeight = if (bar) res.getDimensionPixelSize(R.dimen.header_page) else 0
    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        val side = sideInset(root.width - bars.left - bars.right, res)
        root.updatePadding(left = bars.left, right = bars.right, bottom = max(ime.bottom, bars.bottom))
        placeHeader(headerContent, bars.top, headerHeight)
        body.updatePadding(left = side, right = side)
        footer?.updatePadding(left = side, right = side)
        insets
    }
    root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
        if (right - left != oldRight - oldLeft) ViewCompat.requestApplyInsets(root)
    }
    if (line != null) {
        // 굴린 만큼 짙어진다(조금만 굴려도 다 보인다). 맨 위에서는 선이 없다.
        val full = res.getDimension(R.dimen.space_s)
        line.alpha = 0f
        body.setOnScrollChangeListener { _, _, scrollY, _, _ -> line.alpha = (scrollY / full).coerceIn(0f, 1f) }
    }
}
