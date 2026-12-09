package dev.mooner.lucent.ui.agents

import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import dev.mooner.lucent.LucentHub
import dev.mooner.lucent.R
import dev.mooner.lucent.data.AgentNames
import dev.mooner.lucent.databinding.ViewAgentFaceBinding
import dev.mooner.lucent.protocol.AgentRef
import dev.mooner.lucent.protocol.Party
import dev.mooner.lucent.protocol.Work
import dev.mooner.lucent.ui.common.FaceViewer

/**
 * 에이전트의 얼굴과 이름을 그리는 한 곳(맡은 일·에이전트·대화방의 줄, 대화방의 말).
 *
 * - **루시아**의 얼굴과 이름은 프로필이 정한다(`hub.profile`, 결정 0060·0064): 루시아가 정한 그림, 없으면 앱의 기본 모습.
 *   누르면 다른 자리와 같이 크게 본다([FaceViewer]).
 * - **다른 에이전트**는 받아 둔 그림(`hub.agents.faces`), 없으면 이름의 첫 글자다. 지운 에이전트는 목록에 없으므로 미리 받아 둔
 *   그림이 없으면 글자만 보인다(사양 8.12).
 */
class AgentFaces(private val activity: AppCompatActivity, private val hub: LucentHub) {

    /** 루시아의 보이는 이름. */
    fun luciaName(): String = hub.profile.name.value ?: activity.getString(R.string.assistant_name)

    fun isLucia(id: String): Boolean = id == Work.MAIN || hub.agents.agents.value.firstOrNull { it.id == id }?.main == true

    /** 화면에 보일 이름. 루시아는 프로필 이름, 그 밖은 데몬이 준 이름을 다듬은 것(없으면 id)이다. */
    fun name(id: String, raw: String, lucia: Boolean = isLucia(id)): String =
        if (lucia) luciaName() else AgentNames.clean(raw, id)

    fun name(agent: AgentRef): String = name(agent.id, agent.name)

    fun name(party: Party): String = name(party.id, party.name, party.isLucia || isLucia(party.id))

    fun bind(face: ViewAgentFaceBinding, agent: AgentRef) = bind(face, agent.id, agent.name, isLucia(agent.id))

    fun bind(face: ViewAgentFaceBinding, party: Party) = bind(face, party.id, party.name, party.isLucia || isLucia(party.id))

    fun bindLucia(face: ViewAgentFaceBinding) = bind(face, Work.MAIN, "", lucia = true)

    fun bind(face: ViewAgentFaceBinding, id: String, rawName: String, lucia: Boolean) {
        if (lucia) {
            val own = hub.profile.face.value
            if (own != null) face.facePicture.setImageBitmap(own.small) else face.facePicture.setImageResource(R.drawable.ic_avatar_placeholder)
            face.facePicture.isVisible = true
            face.faceMark.isVisible = false
            face.root.contentDescription = activity.getString(R.string.face_view)
            face.root.setOnClickListener { FaceViewer.open(activity, hub.profile.face.value, luciaName()) }
            return
        }
        val picture = hub.agents.faces.value[id]
        face.facePicture.setImageBitmap(picture)
        face.facePicture.isVisible = picture != null
        face.faceMark.isVisible = picture == null
        face.faceMark.text = AgentNames.mark(name(id, rawName, lucia = false))
        face.root.setOnClickListener(null)
        face.root.isClickable = false
        face.root.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
}
