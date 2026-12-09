package dev.mooner.lucent.ui.header

import android.animation.TimeAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import dev.mooner.lucent.R
import dev.mooner.lucent.ui.common.Motion
import kotlin.math.PI
import kotlin.math.cos

/**
 * 머리말의 루시아: 얼굴과 그 오른쪽 아래의 작은 점. 점의 색이 루시아의 지금 기색([Mood])을 말한다(docs/design.md 6장).
 *
 * - 평소(연결됨): 초록 점.
 * - 일하는 중(쓰는 중, 진행 안내): 붓꽃색 점.
 * - 답을 기다림(승인 대기): 호박색 점.
 * - 연결하는 중: 흐린 점이 천천히 깜박인다(곧 끝나는 일이라 이것만 움직인다).
 * - 연결 없음: 옅은 점이고 얼굴의 색이 빠진다.
 *
 * 점은 가만히 있다. 일하는 동안과 기다리는 동안은 길 수 있어서, 그동안 머리말이 계속 움직이면 읽는 데 방해가 된다
 * (움직임은 대화 끝의 "쓰는 중·일하는 중" 줄이 맡는다). 얼굴의 모서리는 한 변의 30%이고, 점은 늘 원이다.
 */
class PresenceAvatarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val inset = resources.getDimension(R.dimen.presence_inset)
    private val dotSize = resources.getDimension(R.dimen.presence_dot)
    private val dotRing = resources.getDimension(R.dimen.presence_dot_ring)
    private var imageRadius = 0f

    private val animates = Motion.enabled(context)

    private val portraitPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    /** 얼굴이 바뀌는 동안, 사라지는 앞의 얼굴. */
    private val leavingPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    /** 점을 얼굴에서 떼어 놓는 테: 머리말의 바탕색이다. */
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.canvas) }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val portraitRect = RectF()
    private val saturation = ColorMatrix()

    private var mood = Mood.CALM
    private var dotColor = colorOf(Mood.CALM)
    private var dotAnimator: ValueAnimator? = null
    /** 1은 제 색, 0은 색이 빠진 얼굴. */
    private var vivid = 1f
    private var vividAnimator: ValueAnimator? = null

    /** 루시아가 정한 프로필 그림. null이면 앱의 기본 모습(ic_avatar_placeholder)이다. */
    private var face: Bitmap? = null
    /** 새 얼굴이 얼마나 드러났는가(0~1). 1이면 앞의 얼굴은 그리지 않는다. */
    private var arrived = 1f
    private var faceAnimator: ValueAnimator? = null

    /** 창까지 포함해 지금 화면에 보이는가. */
    private var shown = false
    private var time = 0f
    private val ticker = TimeAnimator().apply {
        setTimeListener { _, total, _ ->
            time = total / 1000f
            invalidate()
        }
    }

    private fun colorOf(mood: Mood): Int = context.getColor(
        when (mood) {
            Mood.CALM -> R.color.ok
            Mood.ACTIVE -> R.color.accent
            Mood.ATTENTION -> R.color.attn_dot
            Mood.CONNECTING -> R.color.text_3
            Mood.OFFLINE -> R.color.fill_3
        },
    )

    fun show(mood: Mood) {
        if (mood == this.mood) return
        val wasOffline = this.mood == Mood.OFFLINE
        this.mood = mood
        val offline = mood == Mood.OFFLINE
        if (offline != wasOffline) fadeVivid(if (offline) 0f else 1f)
        fadeDot(colorOf(mood))
        updateTicker()
        invalidate()
    }

    /** 점의 색은 잠깐에 걸쳐 바뀐다. */
    private fun fadeDot(to: Int) {
        dotAnimator?.cancel()
        if (!animates || !isLaidOut || !shown) {
            dotColor = to
            return
        }
        dotAnimator = ValueAnimator.ofArgb(dotColor, to).apply {
            duration = Motion.STANDARD
            addUpdateListener {
                dotColor = it.animatedValue as Int
                invalidate()
            }
            start()
        }
    }

    /** 얼굴을 바꾼다. 보이는 중에 바뀌면 앞의 얼굴 위로 새 얼굴이 스며든다. */
    fun setFace(bitmap: Bitmap?) {
        if (bitmap === face) return
        face = bitmap
        val before = portraitPaint.shader
        if (width == 0 || height == 0) return // 아직 크기가 없다. 크기가 정해질 때 그린다.
        portraitPaint.shader = portraitShader()
        faceAnimator?.cancel()
        if (!animates || !isLaidOut || !shown || before == null) {
            finishFace()
            invalidate()
            return
        }
        leavingPaint.shader = before
        arrived = 0f
        faceAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FADE_MS
            addUpdateListener {
                arrived = it.animatedValue as Float
                if (arrived >= 1f) finishFace()
                invalidate()
            }
            start()
        }
    }

    private fun finishFace() {
        arrived = 1f
        leavingPaint.shader = null
    }

    /** 지금 얼굴을 제자리에 꼭 맞게(정사각형이 아니면 가운데를) 그리는 셰이더. */
    private fun portraitShader(): Shader? {
        val size = portraitRect.width().toInt().coerceAtLeast(1)
        val bitmap = face ?: ContextCompat.getDrawable(context, R.drawable.ic_avatar_placeholder)?.toBitmap(size, size) ?: return null
        val scale = maxOf(portraitRect.width() / bitmap.width, portraitRect.height() / bitmap.height)
        return BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate(
                    portraitRect.left + (portraitRect.width() - bitmap.width * scale) / 2f,
                    portraitRect.top + (portraitRect.height() - bitmap.height * scale) / 2f,
                )
            })
        }
    }

    private fun fadeVivid(to: Float) {
        vividAnimator?.cancel()
        if (!animates || !isLaidOut) {
            vivid = to
            applyVivid()
            return
        }
        vividAnimator = ValueAnimator.ofFloat(vivid, to).apply {
            duration = FADE_MS
            addUpdateListener {
                vivid = it.animatedValue as Float
                applyVivid()
                invalidate()
            }
            start()
        }
    }

    private fun applyVivid() {
        saturation.setSaturation(vivid)
        portraitPaint.colorFilter = if (vivid >= 0.999f) null else ColorMatrixColorFilter(saturation)
        portraitPaint.alpha = baseAlpha()
    }

    private fun baseAlpha() = (255 * (OFFLINE_ALPHA + (1f - OFFLINE_ALPHA) * vivid)).toInt()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        portraitRect.set(inset, inset, w - inset, h - inset)
        imageRadius = portraitRect.width() * FACE_ROUND
        faceAnimator?.cancel()
        finishFace()
        portraitPaint.shader = portraitShader()
    }

    override fun onDraw(canvas: Canvas) {
        if (arrived < 1f && leavingPaint.shader != null) {
            // 앞의 얼굴을 바탕에 두고 새 얼굴을 그 위에 올린다. 끊긴 동안의 빠진 색과 흐림은 둘 다 같다.
            leavingPaint.colorFilter = portraitPaint.colorFilter
            leavingPaint.alpha = baseAlpha()
            canvas.drawRoundRect(portraitRect, imageRadius, imageRadius, leavingPaint)
            portraitPaint.alpha = (baseAlpha() * arrived).toInt()
            canvas.drawRoundRect(portraitRect, imageRadius, imageRadius, portraitPaint)
            portraitPaint.alpha = baseAlpha()
        } else {
            canvas.drawRoundRect(portraitRect, imageRadius, imageRadius, portraitPaint)
        }
        // 점은 얼굴의 오른쪽 아래 모서리에 걸쳐, 바탕색 테를 두르고 놓인다.
        val half = dotSize / 2f
        val cx = width - half
        val cy = height - half
        canvas.drawCircle(cx, cy, half, ringPaint)
        dotPaint.color = dotColor
        if (mood == Mood.CONNECTING && animates) {
            val wave = 0.5f + 0.5f * cos(2.0 * PI * time / CONNECTING_SECONDS).toFloat()
            dotPaint.alpha = (255 * (PULSE_LOW + (1f - PULSE_LOW) * wave)).toInt()
        }
        canvas.drawCircle(cx, cy, half - dotRing, dotPaint)
    }

    private fun updateTicker() {
        val wanted = animates && isAttachedToWindow && shown && mood == Mood.CONNECTING
        if (wanted && !ticker.isStarted) ticker.start()
        if (!wanted && ticker.isStarted) ticker.cancel()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateTicker()
    }

    override fun onDetachedFromWindow() {
        ticker.cancel()
        vividAnimator?.cancel()
        faceAnimator?.cancel()
        dotAnimator?.cancel()
        dotColor = colorOf(mood)
        finishFace()
        shown = false
        super.onDetachedFromWindow()
    }

    /** 화면이 꺼지거나 앱이 뒤로 가면(창이 보이지 않으면) 불린다. 보이지 않는 동안에는 돌지 않는다. */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        shown = isVisible
        updateTicker()
    }

    private companion object {
        const val FADE_MS = 350L
        const val OFFLINE_ALPHA = 0.6f
        /** 얼굴의 모서리: 한 변의 30%. */
        const val FACE_ROUND = 0.3f
        const val CONNECTING_SECONDS = 1.6f
        const val PULSE_LOW = 0.35f
    }
}
