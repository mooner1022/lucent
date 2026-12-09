package dev.mooner.lucent.ui.common

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ClickableSpan
import android.util.LruCache
import android.view.MotionEvent
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.res.ResourcesCompat
import androidx.core.net.toUri
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.mooner.lucent.R
import dev.mooner.lucent.data.ExpressionText
import dev.mooner.lucent.protocol.Expression
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.LinkResolver
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonVisitor
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.inlineparser.InlineProcessor
import io.noties.markwon.inlineparser.MarkwonInlineParserPlugin
import org.commonmark.node.CustomNode
import org.commonmark.node.Node
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.isVisible
import dev.mooner.lucent.data.MarkdownBlocks

/**
 * 루시아의 글을 그린다(사양 4장). Discord식 마크다운의 하위 집합: 굵게, 기울임, 코드, 목록, 링크, 인용. 표는 따로 떼어
 * 제 뷰로 그린다([renderBody], [MarkdownTable]).
 *
 * - HTML로는 해석하지 않는다(Markwon 코어는 HTML 플러그인 없이는 태그를 글자 그대로 둔다).
 * - 링크는 눌렀을 때 주소를 보이고 사용자가 확인해야 연다. `http`·`https`만 연다.
 * - 같은 글을 다시 그릴 때(스크롤)마다 파싱하지 않도록 결과를 캐시한다.
 * - [emoji]를 주면(대화 화면) 글 속의 `:name:`을 이모지로 그린다(app-expressions.md 4장). 마크다운을 읽는 도중에
 *   찾으므로 코드 안, 링크 주소, `\:` 뒤의 것은 저절로 빠진다. 설정의 글에는 주지 않는다.
 * - [paper]면 메모의 종이에 그리는 글이다([renderOn]). 종이는 색이 있고 좁으므로 코드의 면과 줄을 종이 위의 색
 *   (`note_fill`·`note_edge`)으로 칠하고 제목을 본문보다 조금만 키운다.
 */
class Markdown(private val context: Context, private val emoji: EmojiSpans? = null, private val paper: Boolean = false) {

    /** 글 속의 이모지 한 개. 그릴 때 `:name:` 글자를 놓고 그 위에 그림 표시를 붙인다. */
    private class EmojiNode(val expression: Expression, val literal: String) : CustomNode()

    /**
     * `:`에서 `:name:` 꼴을 찾는다. 꼴이 맞으면 목록에 없어도 통째로 지나간다(닫는 콜론을 다음 토큰과 나눠 쓰지 않는다).
     * 역슬래시 뒤의 콜론과 코드 안의 글은 다른 처리기가 먼저 가져가므로 여기 오지 않는다.
     */
    private inner class EmojiProcessor : InlineProcessor() {
        override fun specialCharacter() = ':'

        override fun parse(): Node? {
            val spans = emoji ?: return null
            if (ExpressionText.afterDiscordOpen(input, index)) return null
            val end = ExpressionText.shapeEnd(input, index)
            if (end < 0) return null
            val literal = input.substring(index, end)
            index = end
            val expression = spans.known(literal.substring(1, literal.length - 1)) ?: return text(literal)
            return EmojiNode(expression, literal)
        }
    }

    /** 글 속 코드의 면과, 코드 블록·가름줄의 선. 종이 위에서는 종이의 색에 얹는 색이다. */
    private val codeFill = if (paper) R.color.note_fill else R.color.fill_2
    private val rule = if (paper) R.color.note_edge else R.color.line

    private val markwon: Markwon = Markwon.builder(context)
        .usePlugin(MarkwonInlineParserPlugin.create { it.addInlineProcessor(EmojiProcessor()) })
        // Discord처럼 한 번의 줄바꿈도 줄바꿈으로 보인다(CommonMark는 공백으로 합친다).
        .usePlugin(io.noties.markwon.SoftBreakAddsNewLinePlugin.create())
        .usePlugin(object : AbstractMarkwonPlugin() {
            override fun configureConfiguration(builder: io.noties.markwon.MarkwonConfiguration.Builder) {
                builder.linkResolver(LinkResolver { view, link ->
                    // 눌린 링크가 선택된 채 남아 하이라이트가 사라지지 않는 것을 막는다.
                    ((view as? TextView)?.text as? Spannable)?.let(android.text.Selection::removeSelection)
                    confirmAndOpen(view.context, link)
                })
            }

            override fun configureVisitor(builder: MarkwonVisitor.Builder) {
                builder.on(EmojiNode::class.java) { visitor, node ->
                    val start = visitor.length()
                    visitor.builder().append(node.literal)
                    // 그림이 아직 없거나 디코더가 받지 못하면 표시를 붙이지 않는다. 글자 그대로 보인다.
                    emoji?.spansFor(node.expression)?.let { visitor.setSpans(start, it) }
                }
            }

            /** 코드 블록은 면을 칠한 상자 대신 세로줄로 구분한다([CodeRuleSpan]). */
            override fun configureSpansFactory(builder: io.noties.markwon.MarkwonSpansFactory.Builder) {
                val mono = ResourcesCompat.getFont(context, R.font.jbmono_nl_regular) ?: Typeface.MONOSPACE
                val res = context.resources
                val factory = io.noties.markwon.SpanFactory { _, _ ->
                    CodeRuleSpan(
                        typeface = mono,
                        textSize = res.getDimension(R.dimen.text_code),
                        textColor = context.getColor(R.color.text_1),
                        ruleColor = context.getColor(rule),
                        ruleWidth = res.getDimensionPixelSize(R.dimen.code_rule),
                        margin = res.getDimensionPixelSize(R.dimen.space_m),
                    )
                }
                builder.setFactory(org.commonmark.node.FencedCodeBlock::class.java, factory)
                builder.setFactory(org.commonmark.node.IndentedCodeBlock::class.java, factory)
            }

            override fun configureTheme(builder: MarkwonTheme.Builder) {
                val mono = ResourcesCompat.getFont(context, R.font.jbmono_nl_regular) ?: Typeface.MONOSPACE
                builder
                    .codeTypeface(mono)
                    .codeBlockTypeface(mono)
                    .codeBackgroundColor(context.getColor(codeFill))
                    .codeBlockBackgroundColor(context.getColor(codeFill))
                    .codeTextSize(context.resources.getDimensionPixelSize(R.dimen.text_code))
                    .codeBlockMargin(dp(10))
                    .linkColor(context.getColor(R.color.accent_text))
                    .isLinkUnderlined(true)
                    .blockQuoteColor(context.getColor(R.color.accent))
                    .bulletWidth(dp(5))
                    .headingBreakHeight(0)
                    .thematicBreakColor(context.getColor(rule))
                if (paper) builder.headingTextSizeMultipliers(PAPER_HEADINGS)
            }
        })
        .build()

    private val cache = LruCache<String, Spanned>(CACHE_SIZE)

    /** 글과 표로 갈라 풀어 둔 한 덩이([renderBody]). */
    private sealed interface Piece {
        class Text(val text: Spanned) : Piece
        class Table(val table: MarkdownTable.Prepared) : Piece
    }

    /** 표가 든 글을 가른 것. 표가 없는 글은 빈 목록으로 적어 두어 다시 가르지 않는다. */
    private val pieces = LruCache<String, List<Piece>>(PIECES_SIZE)

    /** 표가 든 글이면 글과 표로 가른 덩이들을, 아니면 null을 준다(대부분의 글이 그렇다). */
    private fun piecesOf(body: String): List<Piece>? {
        // 표에는 세로줄과 구분 줄의 붙임표가 꼭 있다. 없으면 가를 것도 없다.
        if ('|' !in body || '-' !in body) return null
        val known = pieces.get(body)
        if (known != null) return known.takeIf { it.isNotEmpty() }
        val blocks = MarkdownBlocks.split(body)
        val made = if (blocks.none { it is MarkdownBlocks.Block.Table }) emptyList() else blocks.map { block ->
            when (block) {
                is MarkdownBlocks.Block.Text -> Piece.Text(markwon.toMarkdown(block.markdown))
                is MarkdownBlocks.Block.Table -> Piece.Table(MarkdownTable.prepare(this, block))
            }
        }
        pieces.put(body, made)
        return made.takeIf { it.isNotEmpty() }
    }

    /**
     * 루시아의 글 한 편을 그린다. 표가 없으면 [text] 하나에 그리고([render]와 같다), 표가 있으면 글과 표를 [blocks]에 차례로
     * 놓는다(그때 [text]는 숨는다). 글이 비었으면 둘 다 숨긴다. [selectable]이면 글과 표의 칸을 길게 눌러 그 자리에서 고를 수
     * 있다([SelectableText], 대화).
     */
    fun renderBody(text: TextView, blocks: LinearLayout, body: String, jumbo: Boolean = false, selectable: Boolean = false) {
        val parts = if (body.isBlank()) null else piecesOf(body)
        text.isVisible = parts == null && body.isNotBlank()
        blocks.isVisible = parts != null
        if (parts == null) {
            if (blocks.childCount > 0) {
                blocks.removeAllViews()
                blocks.tag = null
            }
            if (body.isNotBlank()) {
                render(text, body, jumbo)
                if (selectable) SelectableText.on(text, links = true)
            }
            return
        }
        // 같은 글을 다시 그리는 것이면(목록이 줄을 다시 묶을 때) 놓아 둔 것을 그대로 쓴다.
        if (blocks.tag === parts) return
        blocks.removeAllViews()
        blocks.tag = parts
        val gap = context.resources.getDimensionPixelSize(R.dimen.space_s)
        for (part in parts) {
            val view = when (part) {
                is Piece.Text -> TextView(context, null, 0, R.style.Text_Body).apply {
                    markwon.setParsedMarkdown(this, part.text)
                    if (selectable) SelectableText.on(this, links = true)
                }
                is Piece.Table -> MarkdownTable.view(context, this, part.table, selectable)
            }
            blocks.addView(
                view,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (blocks.childCount > 0) topMargin = gap
                },
            )
        }
    }

    /** [jumbo]면(대화의 말풍선) 이모지만 있는 말을 크게 그린다. 카드의 글에는 켜지 않는다. */
    fun render(view: TextView, body: String, jumbo: Boolean = false) {
        val key = if (jumbo) JUMBO_KEY + body else body
        val spanned = cache.get(key) ?: parse(body, jumbo).also { cache.put(key, it) }
        markwon.setParsedMarkdown(view, spanned)
    }

    /**
     * 누르는 면 위의 글(메모의 종이)을 그리고, 그린 글을 준다. 글이 누름을 가져가지 않는다: 링크를 누르면 링크가 열리고
     * (주소를 보이고 확인받는 것은 같다), 그 밖의 자리는 밑의 면이 받는다. 표는 가르지 않는다(좁은 종이다).
     */
    @SuppressLint("ClickableViewAccessibility") // 누름의 주인은 밑의 면이다. 여기는 링크 위의 누름만 가로챈다([linkTouch]).
    fun renderOn(view: TextView, body: String): CharSequence {
        render(view, body)
        // Markwon이 링크를 위해 붙인 것을 뗀다. 붙어 있으면 글 전체가 누름을 삼켜 밑의 면이 눌리지 않는다.
        view.movementMethod = null
        view.setOnTouchListener(linkTouch)
        return view.text
    }

    /** 링크 위에서 시작한 누름만 받는다. 손을 뗀 곳이 같은 링크면 연다. 그 밖의 누름은 밑의 면의 것이라 여기서 누르지 않는다. */
    @SuppressLint("ClickableViewAccessibility")
    private val linkTouch = View.OnTouchListener { view, event ->
        val link = linkAt(view as TextView, event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = link
                link != null
            }
            MotionEvent.ACTION_UP -> {
                val began = pressed
                pressed = null
                if (began != null && began === link) began.onClick(view)
                began != null
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed = null
                false
            }
            else -> pressed != null
        }
    }
    private var pressed: ClickableSpan? = null

    private fun linkAt(view: TextView, event: MotionEvent): ClickableSpan? {
        val text = view.text as? Spanned ?: return null
        val layout = view.layout ?: return null
        val x = event.x - view.totalPaddingLeft + view.scrollX
        val y = event.y - view.totalPaddingTop + view.scrollY
        if (y < 0 || y > layout.height) return null
        val line = layout.getLineForVertical(y.toInt())
        if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return null
        // 줄임표 뒤로 가려진 글의 링크는 누를 수 없다.
        val offset = layout.getOffsetForHorizontal(line, x)
        if (layout.getEllipsisCount(line) > 0 && offset >= layout.getLineStart(line) + layout.getEllipsisStart(line)) return null
        return text.getSpans(offset, offset, ClickableSpan::class.java).firstOrNull()
    }

    /**
     * 긴 글(파일 미리보기)을 화면 밖에서 풀어 둔다. 캐시에 넣지 않는다. 푼 것은 [show]로 그린다.
     */
    fun prepare(body: String): Spanned = markwon.toMarkdown(body)

    fun show(view: TextView, prepared: Spanned) = markwon.setParsedMarkdown(view, prepared)

    private fun parse(body: String, jumbo: Boolean): Spanned {
        val parsed = markwon.toMarkdown(body)
        if (emoji == null || !jumbo) return parsed
        val text = parsed as? Spannable ?: SpannableString(parsed)
        emoji.enlargeIfAlone(text)
        return text
    }

    /** 이모지 목록이나 그림이 바뀌었다. 풀어 둔 글을 버려 다음에 다시 풀게 한다. */
    fun invalidate() {
        cache.evictAll()
        pieces.evictAll()
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val CACHE_SIZE = 200
        private const val PIECES_SIZE = 60
        private const val JUMBO_KEY = "\u0000"

        /** 종이 위의 제목(#~######)이 본문의 몇 배인가. 좁은 종이라 조금만 키운다. */
        private val PAPER_HEADINGS = floatArrayOf(1.2f, 1.1f, 1f, 1f, 1f, 1f)

        fun confirmAndOpen(context: Context, link: String) {
            val uri = runCatching { link.toUri() }.getOrNull()
            val scheme = uri?.scheme?.lowercase()
            if (uri == null || (scheme != "http" && scheme != "https")) {
                Toast.makeText(context, R.string.link_unsupported, Toast.LENGTH_SHORT).show()
                return
            }
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.link_open_title)
                .setMessage(link)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.link_open) { _, _ ->
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, R.string.link_no_app, Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        }
    }
}
