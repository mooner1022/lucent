package dev.mooner.lucent.ui.agents

import android.app.Dialog
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import dev.mooner.lucent.LucentHub
import dev.mooner.lucent.databinding.SheetNowBinding
import dev.mooner.lucent.ui.common.SheetDialog
import dev.mooner.lucent.ui.common.SideSheet

/**
 * "지금": 끝나지 않은 맡은 일만 모아 보이는 시트. 좁은 화면에서는 아래에서 올라오고([SheetDialog]), 세로 바는 서지만 판을
 * 나란히 둘 수 없는 폭(펼친 폴더블)에서는 옆에서 들어온다([SideSheet]). 더 넓은 화면에서는 같은 목록이 대화 옆의 판에 놓인다.
 * 한 줄 요약과 상태별 묶음은 [WorkPane]이 그리고([WorkPane.Part.NOW]), 아래의 단추는 맡은 일 자리로 간다. **보기만 한다.**
 *
 * 내용과 목록은 한 번 만들어 다시 쓴다: 다시 열면 지난번에 읽은 것이 바로 보이고 그사이 바뀐 것을 다시 읽는다.
 * 목록은 시트가 떠 있는 동안에만 읽는다.
 */
class NowSheet(private val activity: AppCompatActivity, private val hub: LucentHub) {

    private val binding by lazy { SheetNowBinding.inflate(LayoutInflater.from(activity)).also { ownBottom = it.root.paddingBottom } }
    /** 레이아웃이 정한 제 아래 여백. 아래 시트는 여기에 내비게이션 막대만큼을 더해 두므로, 다시 열기 전에 되돌린다. */
    private var ownBottom = 0
    private val pane by lazy {
        WorkPane(activity, hub, binding.scroll, binding.sections, WorkPane.Part.NOW, WorkPane.Surface.RAISED, active = false)
    }
    private var dialog: Dialog? = null

    /**
     * 시트를 연다. 이미 떠 있으면 아무 일도 없다. [side]이면 옆에서 들어온다(손잡이가 없다). [onAll]은 "맡은 일에서 모두 보기"를
     * 눌렀을 때다(시트는 스스로 닫힌다).
     */
    fun show(side: Boolean, onAll: () -> Unit) {
        if (dialog != null) return
        // 지난번 시트의 틀에 남아 있는 내용을 떼어 새 시트에 넣는다. 지난번 시트가 더해 둔 아래 여백은 거둔다.
        (binding.root.parent as? ViewGroup)?.removeView(binding.root)
        binding.root.updatePadding(bottom = ownBottom)
        binding.handle.isVisible = !side
        lateinit var sheet: Dialog
        val closed = {
            if (dialog === sheet) {
                dialog = null
                pane.active = false
            }
        }
        sheet = if (side) {
            SideSheet(activity).also {
                it.setContentView(binding.root)
                it.closeWith(activity, closed)
            }
        } else {
            SheetDialog(activity).also {
                it.setContentView(binding.root)
                it.closeWith(activity, closed)
            }
        }
        binding.close.setOnClickListener { sheet.dismiss() }
        binding.all.setOnClickListener {
            sheet.dismiss()
            onAll()
        }
        dialog = sheet
        binding.scroll.scrollTo(0, 0)
        // 올라오기 전에 그려 둔다: 시트의 높이가 올라오는 도중에 바뀌지 않게.
        pane.active = true
        sheet.show()
    }

    /** 떠 있으면 닫는다(틀이 다른 자리로 옮길 때). */
    fun dismiss() {
        dialog?.dismiss()
    }
}
