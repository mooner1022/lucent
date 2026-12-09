package dev.mooner.lucent.ui.common

import android.content.Context
import android.text.Spanned
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import androidx.core.content.ContextCompat
import dev.mooner.lucent.R
import dev.mooner.lucent.data.MarkdownBlocks

/**
 * 마크다운의 표를 그린다(docs/design.md 8장 "표"). 대화의 루시아 글과 파일 미리보기가 같이 쓴다.
 *
 * 면도 테두리도 없다: 작고 옅은 머리 줄, 그 아래로 줄마다 가는 선 하나. 첫 칸은 앞에, 수뿐인 칸은 뒤에 맞춘다
 * ([MarkdownBlocks.Block.Table.alignOf]). 표의 양 끝은 글의 양 끝에 맞고, 좁은 표는 폭을 채우며 넓은 표는 제 폭대로
 * 가로로 구른다(칸이 너무 길면 그 안에서 줄을 바꾼다).
 */
object MarkdownTable {

    /** 풀어 둔 표: 칸의 글은 이미 마크다운으로 풀려 있다([Markdown.prepare]). */
    class Prepared(val aligns: List<MarkdownBlocks.Align>, val header: List<Spanned>, val rows: List<List<Spanned>>)

    fun prepare(markdown: Markdown, table: MarkdownBlocks.Block.Table) = Prepared(
        table.header.indices.map(table::alignOf),
        table.header.map(markdown::prepare),
        table.rows.map { row -> row.map(markdown::prepare) },
    )

    /** [onLongClick]을 주면 칸을 길게 눌렀을 때 부른다(대화에서 말의 할 일을 띄운다). */
    fun view(context: Context, markdown: Markdown, table: Prepared, onLongClick: View.OnLongClickListener? = null): View {
        val res = context.resources
        val gap = res.getDimensionPixelSize(R.dimen.table_gap) / 2
        val headPad = res.getDimensionPixelSize(R.dimen.table_head_pad)
        val cellPad = res.getDimensionPixelSize(R.dimen.table_cell_pad)
        val cellMax = res.getDimensionPixelSize(R.dimen.table_cell_max_width)
        val layout = TableLayout(context).apply {
            isStretchAllColumns = true
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
            dividerDrawable = ContextCompat.getDrawable(context, R.drawable.divider_line)
        }

        fun row(cells: List<Spanned>, header: Boolean) = TableRow(context).apply {
            cells.forEachIndexed { column, cell ->
                addView(
                    TextView(context, null, 0, if (header) R.style.Text_TableHead else R.style.Text_TableCell).apply {
                        maxWidth = cellMax
                        gravity = when (table.aligns.getOrNull(column)) {
                            MarkdownBlocks.Align.CENTER -> Gravity.CENTER_HORIZONTAL
                            MarkdownBlocks.Align.END -> Gravity.END
                            else -> Gravity.START
                        }
                        // 칸 사이는 틈으로만 나눈다. 표의 양 끝은 글의 양 끝에 맞춘다.
                        val vertical = if (header) headPad else cellPad
                        setPadding(if (column == 0) 0 else gap, vertical, if (column == cells.lastIndex) 0 else gap, vertical)
                        markdown.show(this, cell)
                        if (onLongClick != null) setOnLongClickListener(onLongClick)
                    },
                )
            }
        }
        layout.addView(row(table.header, header = true))
        for (cells in table.rows) layout.addView(row(cells, header = false))
        return HorizontalScrollView(context).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(layout)
        }
    }
}
