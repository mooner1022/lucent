package dev.mooner.lucent.ui.chat

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.transition.TransitionManager
import android.util.LruCache
import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.doOnNextLayout
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import androidx.exifinterface.media.ExifInterface
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.decode.BitmapFactoryDecoder
import coil.load
import coil.size.Precision
import coil.size.Scale
import dev.mooner.lucent.R
import dev.mooner.lucent.data.Delivery
import dev.mooner.lucent.data.ExpressionStore
import dev.mooner.lucent.data.HistoryLines
import dev.mooner.lucent.data.StickerLine
import dev.mooner.lucent.data.StickerRef
import dev.mooner.lucent.data.StoredItem
import dev.mooner.lucent.databinding.ItemActivityBinding
import dev.mooner.lucent.databinding.ItemActivityStepBinding
import dev.mooner.lucent.databinding.ItemCardBinding
import dev.mooner.lucent.databinding.ItemCardFieldBinding
import dev.mooner.lucent.databinding.ItemDateBinding
import dev.mooner.lucent.databinding.ItemFileBinding
import dev.mooner.lucent.databinding.ItemImageBinding
import dev.mooner.lucent.databinding.ItemLuciaBinding
import dev.mooner.lucent.databinding.ItemUserBinding
import dev.mooner.lucent.databinding.ItemWorkingBinding
import dev.mooner.lucent.protocol.Card
import dev.mooner.lucent.protocol.CardButton
import dev.mooner.lucent.protocol.FileRef
import dev.mooner.lucent.protocol.Forms
import dev.mooner.lucent.ui.common.EmojiSpans
import dev.mooner.lucent.ui.common.ExpressionImage
import dev.mooner.lucent.ui.common.FileActions
import dev.mooner.lucent.ui.common.FileIcons
import dev.mooner.lucent.ui.common.Format
import dev.mooner.lucent.ui.common.Markdown
import dev.mooner.lucent.ui.common.Haptics
import dev.mooner.lucent.ui.common.Motion
import dev.mooner.lucent.ui.common.Plain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 어댑터가 화면에 알리는 사용자 동작. */
interface ChatActions {
    fun onPress(ref: String, button: CardButton)
    fun onResend(item: StoredItem)
    fun onDiscard(item: StoredItem)
    fun onOpenFile(file: FileRef)
    fun onSaveFile(file: FileRef)

    /** 말을 길게 눌렀다. [anchor] 곁에 그 말로 할 수 있는 일(복사, 글 고르기)을 보인다. */
    fun onMessageMenu(anchor: View, item: StoredItem)

    /** 맨 끝 말 아래의 단추: 그 말을 통째로 복사한다. */
    fun onCopy(item: StoredItem)

    /** 맨 끝 말 아래의 단추: 그 말을 시트에 펼쳐 일부만 고를 수 있게 한다. */
    fun onSelect(item: StoredItem)

    /** 루시아의 얼굴을 눌렀다. 프로필 그림을 크게 보인다. */
    fun onFace()

    /** 그림이 실려 줄의 높이가 달라졌다. 끝을 보고 있었다면 화면이 끝에 머물게 한다. */
    fun onRowResized()
}

/**
 * 대화 목록. 줄 종류마다 레이아웃이 하나씩 있고(날짜, 내 말, 루시아의 말, 진행 안내, 카드, 지금 하는 중), [Row.key]가 같으면 같은
 * 줄로 보고 내용이 바뀐 것만 다시 그린다. 카드는 `card_closed`가 오면 같은 줄이 닫힌 모양으로 바뀐다.
 */
class ChatAdapter(
    private val scope: CoroutineScope,
    private val markdown: Markdown,
    private val actions: ChatActions,
    private val ownConversation: () -> String?,
    private val expressions: ExpressionStore,
    private val emoji: EmojiSpans,
) : ListAdapter<Row, RecyclerView.ViewHolder>(Diff) {

    private object Diff : DiffUtil.ItemCallback<Row>() {
        override fun areItemsTheSame(a: Row, b: Row) = a.key == b.key
        override fun areContentsTheSame(a: Row, b: Row) = a == b
    }

    override fun getItemViewType(position: Int): Int = when (val row = getItem(position)) {
        is Row.Day -> TYPE_DAY
        is Row.Message -> if (row.item.sender == dev.mooner.lucent.data.Sender.USER) TYPE_USER else TYPE_LUCIA
        is Row.Note -> TYPE_NOTE
        is Row.CardRow -> TYPE_CARD
        is Row.Working -> TYPE_WORKING
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_DAY -> DayHolder(ItemDateBinding.inflate(inflater, parent, false))
            TYPE_USER -> UserHolder(ItemUserBinding.inflate(inflater, parent, false))
            TYPE_LUCIA -> LuciaHolder(ItemLuciaBinding.inflate(inflater, parent, false))
            TYPE_NOTE -> NoteHolder(ItemActivityBinding.inflate(inflater, parent, false))
            TYPE_CARD -> CardHolder(ItemCardBinding.inflate(inflater, parent, false))
            else -> WorkingHolder(ItemWorkingBinding.inflate(inflater, parent, false))
        }
    }

    // ------------------------------------------------------------------ 루시아의 얼굴

    /**
     * 루시아가 정한 프로필 그림(사양 8.7). null이면 앱의 기본 모습이다. 바뀌면 이미 그려 둔 줄의 얼굴만 바꿔 그린다
     * (줄의 나머지는 건드리지 않는다).
     */
    var face: Bitmap? = null
        set(value) {
            if (field === value) return
            field = value
            if (itemCount > 0) notifyItemRangeChanged(0, itemCount, FACE)
        }

    /** 보이는 이름(결정 0064). 루시아의 말 묶음 머리에 적고, "지금 하는 중" 줄을 읽어 줄 때 쓴다. */
    var name: String = ""
        set(value) {
            if (field == value) return
            field = value
            if (itemCount > 0) notifyItemRangeChanged(0, itemCount, FACE)
        }

    private fun showFace(view: ImageView) {
        val bitmap = face
        if (bitmap != null) view.setImageBitmap(bitmap) else view.setImageResource(R.drawable.ic_avatar_placeholder)
    }

    /**
     * 지금 하는 중: 꽃(잎이 차례로 밝아진다)과 "쓰는 중 · 1분 13초". 지난 시간은 화면에 붙어 있는 동안 1초마다 스스로 고친다
     * (목록을 다시 그리지 않는다). 처음 몇 초는 시간을 적지 않는다(금방 끝나는 답에 숫자가 번쩍이지 않게).
     */
    private inner class WorkingHolder(private val b: ItemWorkingBinding) : RecyclerView.ViewHolder(b.root) {
        private var row: Row.Working? = null
        private val tick = object : Runnable {
            override fun run() {
                show()
                b.root.postDelayed(this, TICK_MS)
            }
        }

        init {
            b.root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { b.root.removeCallbacks(tick); tick.run() }
                override fun onViewDetachedFromWindow(v: View) { b.root.removeCallbacks(tick) }
            })
        }

        fun bind(row: Row.Working) {
            this.row = row
            show()
        }

        private fun show() {
            val row = row ?: return
            val ctx = b.root.context
            val state = ctx.getString(if (row.writing) R.string.working_writing else R.string.working_busy)
            val seconds = row.since?.let { (System.currentTimeMillis() - it) / 1000 } ?: 0
            val text = if (seconds >= ELAPSED_FROM_S) ctx.getString(R.string.working_elapsed, state, Format.elapsed(seconds)) else state
            if (b.label.text.toString() != text) b.label.text = text
            // 읽어 주는 글은 1초마다 바뀌지 않게 시간을 빼고 이름을 넣는다.
            b.working.contentDescription = ctx.getString(if (row.writing) R.string.chat_typing else R.string.chat_working, name)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.all { it === FACE }) {
            when (holder) {
                is LuciaHolder -> holder.bindFace()
                is WorkingHolder -> (getItem(position) as? Row.Working)?.let(holder::bind)
            }
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is Row.Day -> (holder as DayHolder).bind(row)
            is Row.Message -> if (holder is UserHolder) holder.bind(row) else (holder as LuciaHolder).bind(row)
            is Row.Note -> (holder as NoteHolder).bind(row)
            is Row.CardRow -> (holder as CardHolder).bind(row)
            is Row.Working -> (holder as WorkingHolder).bind(row)
        }
    }

    // ------------------------------------------------------------------ 날짜, 진행 안내

    private class DayHolder(private val b: ItemDateBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Day) {
            b.date.text = Format.day(row.epochDay)
        }
    }

    /**
     * 한 일의 줄(진행 안내). 잇달아 온 안내는 한 줄이다: 마지막 것만 보이고, 앞의 것이 있으면 "외 N단계"와 화살표가 그것을 알린다.
     * 누르면 그 아래에 모든 단계가 온 차례대로 펼쳐진다(마지막 것까지. 점과 그 사이의 가는 세로줄이 차례를 잇는다).
     */
    private inner class NoteHolder(private val b: ItemActivityBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Note) {
            val ctx = b.root.context
            // 진행 안내의 글에도 이모지 표기가 올 수 있다(app-expressions.md 4.2).
            b.note.text = emoji.plain(Plain.text(row.latest.body))

            val earlier = row.items.size - 1
            val foldable = earlier > 0
            val open = foldable && row.key in expanded
            b.count.isVisible = foldable
            b.count.text = ctx.getString(R.string.note_more, earlier)
            b.chevron.isVisible = foldable
            b.chevron.rotation = if (open) CHEVRON_OPEN else CHEVRON_CLOSED
            bindSteps(if (open) row.items else emptyList())
            if (foldable) {
                b.root.setOnClickListener { toggle(row.key, this) }
                b.root.contentDescription = null
            } else {
                b.root.setOnClickListener(null)
                b.root.isClickable = false
            }
        }

        private fun bindSteps(steps: List<StoredItem>) {
            b.steps.removeAllViews()
            b.steps.isVisible = steps.isNotEmpty()
            val inflater = LayoutInflater.from(b.root.context)
            steps.forEachIndexed { index, step ->
                val sb = ItemActivityStepBinding.inflate(inflater, b.steps, false)
                sb.step.text = emoji.plain(Plain.text(step.body))
                // 세로줄은 점과 점 사이만 잇는다.
                sb.ruleAbove.isInvisible = index == 0
                sb.ruleBelow.isInvisible = index == steps.lastIndex
                b.steps.addView(sb.root)
            }
        }
    }

    // ------------------------------------------------------------------ 내 말

    /**
     * 묶음의 첫 줄 위는 chat_group_gap이다(말풍선이 없는 루시아의 말은 여백이 묶음을 가른다). 묶음 안의 다음 줄 위는 내
     * 말풍선끼리는 space_xs, 루시아의 글끼리는 문단 사이만큼(space_s)이다.
     */
    private fun spaceAbove(root: View, groupStart: Boolean, within: Int = R.dimen.space_xs) {
        root.updatePadding(top = root.resources.getDimensionPixelSize(if (groupStart) R.dimen.chat_group_gap else within))
    }

    private inner class UserHolder(private val b: ItemUserBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(row: Row.Message) {
            spaceAbove(b.root, row.head)
            val item = row.item
            val ctx = b.root.context
            // 다른 기기에서 한 내 말(결정 0067)이면 묶음의 첫 줄 위에 그 기기를 작게 적는다.
            val device = deviceOf(item, ownConversation())
            b.source.isVisible = device != null && row.head
            b.source.text = when (device) {
                null -> ""
                is Device.Named -> ctx.getString(R.string.sent_from, device.name)
                Device.Other -> ctx.getString(R.string.sent_from_other)
                Device.Discord -> ctx.getString(R.string.sent_from, ctx.getString(R.string.source_discord))
            }
            // 함께 보낸 고른 글은 글이 아니라 표지 한 줄로만 보인다(고른 글 자체는 오지 않는다).
            b.context.isVisible = item.contextNote != null
            b.context.text = item.contextNote?.let { Plain.line(HistoryLines.contextLabel(it)) }.orEmpty()
            // 스티커는 말풍선 아래에 그림 한 장으로 놓인다. 보내는 중·실패 표시와 다시 보내기는 그대로 그 아래에 붙는다.
            bindSticker(b.sticker, b.stickerFallback, item.sticker, below = item.body.isNotBlank())
            b.text.isVisible = item.body.isNotBlank()
            // 내 말은 마크다운 없이 글 그대로 보이되, 글 속의 `:name:`은 이모지로 그린다.
            b.text.text = emoji.plain(item.body, jumbo = true)
            b.text.setOnLongClickListener { actions.onMessageMenu(b.text, item); true }
            bindFiles(b.files, item.files)

            val failed = item.delivery == Delivery.FAILED
            val unconfirmed = item.delivery == Delivery.UNCONFIRMED
            val text = when (item.delivery) {
                Delivery.SENDING -> ctx.getString(R.string.message_sending)
                Delivery.UNCONFIRMED -> ctx.getString(R.string.message_unconfirmed)
                Delivery.FAILED -> ctx.getString(R.string.message_failed)
                Delivery.SENT -> if (row.time) Format.time(item.at) else ""
            }
            b.statusRow.isVisible = text.isNotEmpty()
            b.status.text = text
            b.status.setTextColor(ctx.getColor(if (failed) R.color.danger else if (unconfirmed) R.color.attn else R.color.text_3))
            b.resend.isVisible = failed || unconfirmed
            b.discard.isVisible = failed || unconfirmed
            b.resend.setOnClickListener { actions.onResend(item) }
            b.discard.setOnClickListener { actions.onDiscard(item) }
        }
    }

    // ------------------------------------------------------------------ 루시아의 말

    /**
     * 루시아의 말은 말풍선 없이 바탕에 바로 쓴다. 묶음의 첫 줄 위에 머리 줄(얼굴 · 이름 · 시각)이 놓인다. 이 앱의 타임라인
     * 밖에서 온 말이면 이름 자리에 그 출처가 함께 적힌다(알림, Discord).
     */
    private inner class LuciaHolder(private val b: ItemLuciaBinding) : RecyclerView.ViewHolder(b.root) {
        init {
            b.avatar.setOnClickListener { actions.onFace() }
        }

        private var row: Row.Message? = null

        /** 얼굴이나 보이는 이름이 바뀌었다. 머리 줄만 다시 그린다. */
        fun bindFace() {
            showFace(b.avatar)
            row?.let(::bindByline)
        }

        private fun bindByline(row: Row.Message) {
            b.byline.isVisible = row.head
            if (!row.head) return
            val ctx = b.root.context
            b.name.text = when (sourceOf(row.item, ownConversation())) {
                Source.DISCORD -> ctx.getString(R.string.byline_source, name, ctx.getString(R.string.source_discord))
                Source.DAEMON -> ctx.getString(R.string.source_daemon)
                null -> name
            }
            b.time.text = Format.time(row.item.at)
        }

        fun bind(row: Row.Message) {
            this.row = row
            spaceAbove(b.root, row.head, R.dimen.space_s)
            val item = row.item
            showFace(b.avatar)
            bindByline(row)

            val hasText = item.body.isNotBlank()
            bindSticker(b.sticker, b.stickerFallback, item.sticker, below = hasText || item.files.isNotEmpty())
            // 표가 든 글은 글과 표로 갈려 그려진다. 글 안의 링크를 누를 수 있게 하면 글이 긴 누름을 가져가므로, 그 긴 누름에
            // 할 일을 띄운다(누른 자리 곁에).
            markdown.renderBody(b.text, b.blocks, item.body, jumbo = true) { pressed ->
                actions.onMessageMenu(pressed, item)
                true
            }
            bindFiles(b.files, item.files)
            b.files.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = if (hasText) b.root.resources.getDimensionPixelSize(R.dimen.space_m) else 0
            }

            b.actions.isVisible = row.actions
            // 답이 끝나 단추 줄이 새로 붙을 때만 옅은 데서 드러난다. 다시 그릴 때는 가만히 있는다.
            b.actions.animate().cancel()
            b.actions.alpha = 1f
            if (row.actions) {
                if (actionsFor != null && actionsFor != row.key) Motion.fadeIn(b.actions)
                actionsFor = row.key
            }
            b.copy.setOnClickListener {
                Haptics.confirm(it)
                actions.onCopy(item)
            }
            b.select.setOnClickListener { actions.onSelect(item) }
        }
    }

    // ------------------------------------------------------------------ 스티커

    /**
     * 스티커 한 장을 싣는다(app-expressions.md 5.3, 5.4). 지금의 목록에서 찾고(ID 먼저, 없으면 이름), 그릴 수 없으면
     * (목록에 없음, 그림을 아직 못 받음, 디코더가 받지 못함) 작은 상자의 `[스티커: 이름]`으로 대신한다.
     * 그림이 나중에 도착하면 화면이 이 줄을 다시 그린다.
     */
    private fun bindSticker(view: ImageView, fallback: TextView, ref: StickerRef?, below: Boolean) {
        // 같은 말의 글 아래에 놓일 때만 사이를 띄운다(묶음 안의 줄 사이와 같은 간격).
        val gap = if (below) view.resources.getDimensionPixelSize(R.dimen.space_xs) else 0
        for (v in arrayOf<View>(view, fallback)) {
            val params = v.layoutParams as ViewGroup.MarginLayoutParams
            if (params.topMargin != gap) v.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = gap }
        }
        if (ref == null) {
            view.isVisible = false
            fallback.isVisible = false
            ExpressionImage.clear(view)
            return
        }
        val ctx = view.context
        val sticker = expressions.current.value.sticker(ref)
        val file = sticker?.let(expressions::file)
        val name = sticker?.name ?: ref.name
        fallback.text = StickerLine.fallback(name)
        fallback.isVisible = file == null
        view.isVisible = file != null
        if (sticker == null || file == null) {
            ExpressionImage.clear(view)
            return
        }
        val spoken = ctx.getString(R.string.sticker_spoken, name)
        view.contentDescription = if (sticker.description.isBlank()) spoken else "$spoken, ${sticker.description}"
        ExpressionImage.load(view, file) {
            view.isVisible = false
            fallback.isVisible = true
        }
        // 길게 누르면 이름과 설명을 보인다.
        view.setOnLongClickListener {
            val about = if (sticker.description.isBlank()) name else "$name\n${sticker.description}"
            android.widget.Toast.makeText(ctx, about, android.widget.Toast.LENGTH_SHORT).show()
            true
        }
    }

    // ------------------------------------------------------------------ 파일

    /**
     * 이미지는 이미지 그대로, 그 밖의 파일은 채운 면의 줄로 보인다. 둘 다 상자 안의 상자를 만들지 않는다. 첫 파일의 위 여백은
     * 없앤다(글과의 사이는 파일 묶음을 놓는 쪽이 정한다). 파일과 파일 사이는 줄의 레이아웃이 정한 그대로다.
     */
    private fun bindFiles(container: LinearLayout, files: List<FileRef>) {
        container.removeAllViews()
        container.isVisible = files.isNotEmpty()
        if (files.isEmpty()) return
        val inflater = LayoutInflater.from(container.context)
        for (file in files) {
            // 기록에 보인 파일 가운데 지워졌거나 이 기기에서 받을 수 없는 것은 이름만 있는 줄이다(사양 6.2).
            if (file.isImage && file.available) {
                val ib = ItemImageBinding.inflate(inflater, container, false)
                ib.image.contentDescription = file.name
                ib.image.setOnClickListener { actions.onOpenFile(file) }
                ib.image.setOnLongClickListener { actions.onSaveFile(file); true }
                loadImage(ib, file)
                container.addView(ib.root)
            } else {
                val fb = ItemFileBinding.inflate(inflater, container, false)
                fb.thumb.setImageResource(FileIcons.of(file))
                fb.name.text = file.name
                fb.meta.text = Format.fileMeta(container.context, file)
                fb.save.isVisible = file.available
                fb.root.setOnClickListener { actions.onOpenFile(file) }
                fb.save.setOnClickListener { actions.onSaveFile(file) }
                container.addView(fb.root)
            }
        }
        container.getChildAt(0)?.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
    }

    /** 받아 둔 그림과 그 크기(화소, 돌려 찍은 사진은 바로 세운 크기). 크기를 읽지 못했으면 0이다. */
    private class Picture(val file: File, val width: Int, val height: Int)

    /**
     * 그림 받기는 줄(뷰)이 아니라 목록이 쥔다. 줄은 자주 다시 그려지는데(다음 말이 와서 시각이 옮겨 가는 등), 그때마다
     * 받던 것을 버리고 처음부터 다시 받지 않게 하려는 것이다. 받지 못한 것은 지워 두어 다음에 그릴 때 다시 받아 본다.
     */
    private val pictures = HashMap<String, Deferred<Picture?>>()

    /** 한 번 잰 그림의 크기. 줄이 다시 그려질 때 자리부터 제 크기로 잡아, 줄의 높이가 출렁이지 않게 한다. */
    private val pictureSizes = LruCache<String, Size>(PICTURE_SIZES)

    private fun picture(ctx: Context, file: FileRef): Deferred<Picture?> = pictures.getOrPut(file.id) {
        scope.async {
            val local = try {
                FileActions.fetch(ctx, file)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                return@async null
            }
            val size = withContext(Dispatchers.IO) { runCatching { sizeOf(local) }.getOrNull() }
            Picture(local, size?.width ?: 0, size?.height ?: 0)
        }
    }

    /** 그림을 풀지 않고 크기만 읽는다. 사진기가 돌려 저장한 사진은 가로·세로를 바꿔 준다. */
    private fun sizeOf(file: File): Size? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val turned = when (runCatching { ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0) }.getOrDefault(0)) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE -> true
            else -> false
        }
        return if (turned) Size(bounds.outHeight, bounds.outWidth) else Size(bounds.outWidth, bounds.outHeight)
    }

    /**
     * 이미지는 내려받아 보인다. 내려받지 못하면 자리표시(하늘 안개 면)만 남는다. 자리의 크기는 [ImageBox]가 정한다:
     * 길쭉한 그림은 자리를 채우고 넘치는 쪽을 자르고, 작은 그림은 조금만 키워 가운데에 둔다.
     */
    private fun loadImage(ib: ItemImageBinding, file: FileRef) {
        val view = ib.image
        val ctx = view.context
        val known = pictureSizes.get(file.id)
        place(view, known)
        var shown = false
        fun show(): Job = scope.launch {
            val waiting = picture(ctx, file)
            val picture = waiting.await()
            if (picture == null) {
                pictures.remove(file.id, waiting)
                return@launch
            }
            val size = Size(picture.width, picture.height)
            if (known == null) {
                pictureSizes.put(file.id, size)
                val before = view.layoutParams.height
                val box = place(view, size)
                if (box.height != before) actions.onRowResized()
            }
            val box = boxOf(view, size)
            view.load(picture.file) {
                crossfade(known == null)
                // 자리에 맞는 만큼만 푼다. 자르는 그림은 자리를 덮을 만큼만, 가운데에 두는 작은 그림은 보일 크기에 꼭 맞춰
                // (조금 키워서) 푼다. 뷰는 푼 그대로를 가운데에 그린다.
                size(box.contentWidth, box.contentHeight)
                scale(if (box.crop) Scale.FILL else Scale.FIT)
                precision(if (box.crop) Precision.INEXACT else Precision.EXACT)
                if (!Motion.enabled(ctx)) decoderFactory(BitmapFactoryDecoder.Factory())
            }
            shown = true
        }
        var job = show()
        ib.root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            // 받는 도중 화면 바로 밖으로 나갔던 줄은 다시 그려지지 않은 채(목록이 쥐고 있던 뷰 그대로) 돌아온다.
            // 그때 기다리기를 다시 시작하지 않으면 빈 자리로 남는다.
            override fun onViewAttachedToWindow(v: View) { if (!shown && !job.isActive) job = show() }
            // 기다리기만 그만둔다. 받는 일은 이어진다.
            override fun onViewDetachedFromWindow(v: View) { job.cancel() }
        })
    }

    private fun boxOf(view: ImageView, size: Size?): ImageBox {
        val r = view.resources
        return ImageBox.fit(
            size?.width ?: 0, size?.height ?: 0,
            minWidth = r.getDimensionPixelSize(R.dimen.image_preview_min_width),
            minHeight = r.getDimensionPixelSize(R.dimen.image_preview_min_height),
            max = r.getDimensionPixelSize(R.dimen.image_preview_max),
        )
    }

    /** 그림의 자리를 잡는다. 크기를 아직 모르면 가장 작은 자리다. */
    private fun place(view: ImageView, size: Size?): ImageBox {
        val box = boxOf(view, size)
        view.updateLayoutParams {
            width = box.width
            height = box.height
        }
        // 모서리를 깎는 뷰는 안쪽 여백을 주면 깎는 자리도 따라 줄어든다. 여백 없이, 그리는 방식으로 가운데에 둔다.
        view.scaleType = if (box.crop) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.CENTER
        return box
    }

    // ------------------------------------------------------------------ 카드

    /**
     * 카드. 답을 기다리는 카드는 대화에서 하나뿐인 뜬 면이고(호박색 둘레, 그림자), 닫힌 카드는 평평한 채운 면으로 접힌다.
     * 두 모양은 한 레이아웃을 같이 쓰고, 달라지는 것(면, 뜬 높이, 여백, 제목의 글자, 옮겨 적은 글의 면)은 여기서 정한다.
     */
    private inner class CardHolder(private val b: ItemCardBinding) : RecyclerView.ViewHolder(b.root) {

        private fun px(dimen: Int) = b.root.resources.getDimensionPixelSize(dimen)

        fun bind(row: Row.CardRow) {
            val item = row.item
            val card: Card = item.card ?: Card(headline = item.body)
            val ctx = b.root.context
            val pending = card.isPending
            val look = Look.of(card.tone, pending)

            // 대기 카드만 뜬다. 그림자가 줄의 끝에서 잘리지 않게 그때만 줄 아래를 비운다.
            b.card.setBackgroundResource(if (pending) R.drawable.bg_card_pending else R.drawable.bg_card)
            b.card.elevation = if (pending) b.root.resources.getDimension(R.dimen.elevation_card) else 0f
            b.root.updatePadding(bottom = if (pending) px(R.dimen.space_s) else 0)

            // 서버가 붙인 이모지(✅ ⌛ 등)는 지운다. 같은 뜻을 어조 표시가 이미 전한다.
            val headline = Plain.line(card.headline)
            val title = Plain.text(card.title)
            b.headline.text = headline
            b.headline.isVisible = headline.isNotBlank()
            b.headline.setTextColor(ctx.getColor(look.ink))
            b.title.text = title
            b.title.isVisible = title.isNotBlank()
            // 대기 카드의 제목은 카드의 주인공이고, 닫힌 카드의 제목은 지나간 일의 이름이다.
            TextViewCompat.setTextAppearance(b.title, if (pending) R.style.Text_Title else R.style.Text_BodyS)
            b.tone.setImageResource(look.icon)
            ImageViewCompat.setImageTintList(b.tone, ColorStateList.valueOf(ctx.getColor(look.tint)))

            val body = Plain.text(card.body)
            val footer = Plain.text(card.footer.orEmpty())
            val ref = item.ref
            val hasButtons = card.buttons.isNotEmpty() && ref != null
            val hasDetails = card.fields.isNotEmpty() || body.isNotBlank() || footer.isNotBlank() || hasButtons

            // 답을 기다리는 카드는 늘 다 보인다(사양 12.5). 닫힌 카드는 머리만 보이게 접혀 있다가 누르면 펼쳐진다.
            val open = pending || row.key in expanded
            val foldable = !pending && hasDetails
            b.details.isVisible = hasDetails && open
            b.chevron.isVisible = foldable
            b.chevron.rotation = if (open) CHEVRON_OPEN else CHEVRON_CLOSED
            if (foldable) {
                b.head.setBackgroundResource(R.drawable.bg_card_row)
                b.head.setOnClickListener { toggle(row.key, this) }
                b.head.contentDescription = ctx.getString(if (open) R.string.card_collapse else R.string.card_expand, title.ifBlank { headline })
            } else {
                b.head.background = null
                b.head.setOnClickListener(null)
                b.head.isClickable = false
                b.head.contentDescription = null
            }
            // 뜬 면은 안쪽 여백이 넉넉하고(space_l), 접힌 줄은 위아래가 같다.
            b.head.updatePadding(
                top = px(if (pending) R.dimen.space_l else R.dimen.space_m),
                bottom = px(if (pending) R.dimen.space_s else R.dimen.space_m),
            )
            if (!b.details.isVisible) return

            bindFields(card)
            val hasFields = card.fields.isNotEmpty()
            b.body.isVisible = body.isNotBlank()
            // 대기 카드는 옮겨 적은 글을 뜬 면 위의 면에 담는다. 닫힌 카드는 이미 채운 면이라 면을 겹치지 않고 옅은 글로만 적는다.
            if (pending) {
                b.body.setBackgroundResource(R.drawable.bg_card_body)
                b.body.setPadding(px(R.dimen.space_m), px(R.dimen.space_m), px(R.dimen.space_m), px(R.dimen.space_m))
            } else {
                b.body.background = null
                b.body.setPadding(0, 0, 0, 0)
            }
            b.body.setTextColor(ctx.getColor(if (pending) R.color.text_1 else R.color.text_2))
            if (body.isNotBlank()) markdown.render(b.body, body)
            b.body.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = when {
                    hasFields -> px(R.dimen.space_s)
                    pending -> px(R.dimen.space_xs)
                    else -> 0
                }
            }
            b.footer.isVisible = footer.isNotBlank()
            b.footer.text = footer
            b.footer.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = when {
                    body.isNotBlank() && pending -> px(R.dimen.space_m)
                    body.isNotBlank() || hasFields -> px(R.dimen.space_s)
                    pending -> px(R.dimen.space_xs)
                    else -> 0
                }
            }
            b.buttons.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = px(if (hasFields || body.isNotBlank() || footer.isNotBlank()) R.dimen.space_l else R.dimen.space_s)
            }

            bindButtons(item, Forms.buttons(card, row.forms), row.pressing)
        }

        /** 짧은 값(`inline`)은 옆 칸과 나란히 두고, 나머지는 한 줄씩 둔다. */
        private fun bindFields(card: Card) {
            b.fields.removeAllViews()
            b.fields.isVisible = card.fields.isNotEmpty()
            val inflater = LayoutInflater.from(b.root.context)
            var pending: LinearLayout? = null
            for (field in card.fields) {
                // 나란한 칸은 가로 줄을 부모로 삼아 만든다. 부모 없이 만들면 칸의 너비 나눔(0dp, 무게 1)이 버려져
                // 칸이 글 길이만큼만 차지하고 서로 붙는다.
                val rowLayout = if (!field.inline) null else pending ?: LinearLayout(b.root.context).also {
                    it.orientation = LinearLayout.HORIZONTAL
                    b.fields.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                }
                val fb = ItemCardFieldBinding.inflate(inflater, rowLayout ?: b.fields, false)
                val name = Plain.text(field.name)
                fb.name.text = name
                fb.name.isVisible = name.isNotBlank()
                markdown.render(fb.value, Plain.text(field.value))
                if (rowLayout != null) {
                    rowLayout.addView(fb.root)
                    pending = if (rowLayout.childCount >= INLINE_PER_ROW) null else rowLayout
                } else {
                    pending = null
                    fb.root.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    b.fields.addView(fb.root)
                }
            }
        }

        /**
         * 대기 중인 카드만 버튼이 있다. 누른 뒤 `card_closed`가 올 때까지 잠근다(사양 12.5). 둘까지는 폭을 똑같이 나눠 나란히 놓고
         * (서버가 준 차례 그대로), 셋부터는 한 줄에 하나씩 쌓는다. 주 동작만 붓꽃색 채움이고 나머지는 뜬 면 위의 채운 면이다.
         */
        private fun bindButtons(item: StoredItem, buttons: List<CardButton>, pressing: Boolean) {
            val ref = item.ref
            b.buttons.removeAllViews()
            b.buttons.isVisible = buttons.isNotEmpty() && ref != null
            if (buttons.isEmpty() || ref == null) return

            val vertical = buttons.size > 2
            b.buttons.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            val inflater = LayoutInflater.from(b.root.context)
            buttons.forEachIndexed { index, button ->
                val view = inflater.inflate(R.layout.item_card_button, b.buttons, false) as TextView
                view.text = Plain.text(button.label)
                if (button.primary) {
                    view.setBackgroundResource(R.drawable.bg_button_primary)
                    view.setTextColor(view.context.getColor(R.color.on_accent))
                }
                val params = view.layoutParams as LinearLayout.LayoutParams
                val gap = if (index == 0) 0 else px(R.dimen.space_s)
                if (vertical) {
                    params.width = ViewGroup.LayoutParams.MATCH_PARENT
                    params.weight = 0f
                    params.topMargin = gap
                } else {
                    params.marginStart = gap
                }
                view.isEnabled = !pressing
                view.alpha = if (pressing) PRESSING_ALPHA else 1f
                view.setOnClickListener {
                    Haptics.confirm(it)
                    actions.onPress(ref, button)
                }
                b.buttons.addView(view)
            }
        }
    }

    /**
     * 카드의 어조 표시와 그 색. [tint]는 표시의 색, [ink]는 곁에 놓이는 상태 한 줄의 색이다. 색에만 기대지 않도록 모양도 다르다.
     * 호박색은 답을 기다리는 카드에만 쓴다(나를 기다린다는 뜻 하나다): 닫힌 카드의 주의·안내는 둘째 잉크다.
     */
    private class Look(val icon: Int, val tint: Int, val ink: Int = tint) {
        companion object {
            fun of(tone: String, pending: Boolean) = when {
                pending -> Look(R.drawable.bg_status_dot, R.color.attn_dot, R.color.attn)
                tone == "success" -> Look(R.drawable.ic_check, R.color.ok)
                tone == "danger" -> Look(R.drawable.ic_close, R.color.danger)
                tone == "warning" -> Look(R.drawable.ic_warning, R.color.text_2)
                // 버튼 없이 기다리는 중이라고만 알리는 카드(누를 것이 없다).
                tone == "pending" -> Look(R.drawable.ic_clock, R.color.text_2)
                else -> Look(R.drawable.ic_info, R.color.text_2)
            }
        }
    }

    // ------------------------------------------------------------------ 등장

    /** 방금 도착한 줄의 열쇠. 그 줄이 화면에 붙는 순간 한 번, 살짝 떠오르며 나타난다. */
    var arriving: String? = null

    /** 단추 줄을 마지막으로 보인 말의 열쇠. 다른 말로 옮겨 갈 때만 드러나는 움직임을 준다. */
    private var actionsFor: String? = null

    /** 지금의 "쓰는 중" 줄을 이미 보였다. 생길 때 한 번만 드러나고, 굴려서 다시 보일 때는 가만히 있는다. */
    private var workingShown = false

    override fun onCurrentListChanged(previousList: MutableList<Row>, currentList: MutableList<Row>) {
        if (currentList.none { it is Row.Working }) workingShown = false
    }

    override fun onViewAttachedToWindow(holder: RecyclerView.ViewHolder) {
        if (holder is WorkingHolder && !workingShown) {
            workingShown = true
            Motion.fadeIn(holder.itemView)
            return
        }
        val position = holder.bindingAdapterPosition
        if (position == RecyclerView.NO_POSITION || arriving == null || getItem(position).key != arriving) return
        arriving = null
        val view = holder.itemView
        if (!Motion.enabled(view.context)) return
        view.alpha = 0f
        view.translationY = view.resources.getDimension(R.dimen.arrive_rise)
        view.animate().alpha(1f).translationY(0f).setDuration(Motion.ARRIVE).setInterpolator(Motion.enter).start()
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        // 떠오르던 줄이 다른 내용으로 다시 쓰일 때 반쯤 투명한 채 남지 않게 한다.
        holder.itemView.animate().cancel()
        holder.itemView.alpha = 1f
        holder.itemView.translationY = 0f
    }

    // ------------------------------------------------------------------ 펼침

    /** 펼쳐 둔 줄(닫힌 카드, 합친 진행 안내)의 열쇠. 화면을 떠나면 잊는다. */
    private val expanded = HashSet<String>()

    private fun toggle(key: String, holder: RecyclerView.ViewHolder) {
        val opened = expanded.add(key)
        if (!opened) expanded.remove(key)
        val position = holder.bindingAdapterPosition
        if (position == RecyclerView.NO_POSITION) return
        val list = holder.itemView.parent as? RecyclerView
        if (list != null && Motion.enabled(list.context)) TransitionManager.beginDelayedTransition(list, Motion.reflow())
        Haptics.tick(holder.itemView)
        notifyItemChanged(position)
        // 펼친 내용이 입력창 아래로 넘어가면 보이는 데까지 따라 올린다.
        if (opened) list?.doOnNextLayout { list.smoothScrollToPosition(position) }
    }

    private companion object {
        const val TYPE_DAY = 0
        const val TYPE_USER = 1
        const val TYPE_LUCIA = 2
        const val TYPE_NOTE = 3
        const val TYPE_CARD = 4
        const val TYPE_WORKING = 5
        const val TICK_MS = 1_000L
        /** 이만큼 지난 뒤부터 "지금 하는 중" 줄에 지난 시간을 적는다. */
        const val ELAPSED_FROM_S = 5L
        const val INLINE_PER_ROW = 2
        const val PRESSING_ALPHA = 0.45f
        const val CHEVRON_CLOSED = 90f
        const val CHEVRON_OPEN = 270f
        const val PICTURE_SIZES = 300
        /** 얼굴과 이름만 바꿔 그리라는 표시(`notifyItemRangeChanged`의 payload). */
        val FACE = Any()
    }
}
