package dev.mooner.lucent.ui.common

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader

/**
 * 따로 그려 둔 내용의 위·아래 끝을 옅게 지우는 붓(docs/design.md 7장 "그 밖"). 굴러가는 내용이 종이색 머리말 밑이나 화면의
 * 아래 끝에서 칼로 자른 듯 끊기지 않게 한다. 대화 목록([EdgeFadeRecyclerView])과 쪽 화면의 본문([EdgeFadeScrollView])이 같이 쓴다.
 *
 * 쓰는 쪽은 스러질 것이 있을 때만 `saveLayer`로 내용을 따로 그리고, 그 위에서 [top]·[bottom]을 부른 뒤 되돌린다.
 */
internal class EdgeFade {

    /** 높이 1짜리 "불투명 → 투명". 그릴 때 길이와 방향을 맞춘다. 그려 둔 내용을 이만큼 지운다. */
    private val shader = LinearGradient(0f, 0f, 0f, 1f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    private val matrix = Matrix()
    private val eraser = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        shader = this@EdgeFade.shader
    }

    /** [line]에서 다 지워지고, 아래로 [length]만큼 내려오며 되살아난다. */
    fun top(canvas: Canvas, line: Float, length: Float, width: Float) {
        matrix.setScale(1f, length)
        matrix.postTranslate(0f, line)
        shader.setLocalMatrix(matrix)
        canvas.drawRect(0f, line, width, line + length, eraser)
    }

    /** [edge]에서 다 지워지고, 위로 [length]만큼 올라가며 되살아난다. */
    fun bottom(canvas: Canvas, edge: Float, length: Float, width: Float) {
        matrix.setScale(1f, -length)
        matrix.postTranslate(0f, edge)
        shader.setLocalMatrix(matrix)
        canvas.drawRect(0f, edge - length, width, edge, eraser)
    }
}
