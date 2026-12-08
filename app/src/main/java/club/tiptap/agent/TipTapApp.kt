package club.tiptap.agent

import android.app.Application
import club.tiptap.agent.core.Brain
import club.tiptap.agent.core.DealOrchestrator
import club.tiptap.agent.data.Settings
import club.tiptap.agent.device.AgentAccessibilityService
import club.tiptap.agent.llm.ClaudeBrain
import club.tiptap.agent.voice.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Wires the app together. One orchestrator lives here so work survives switching between apps. */
class TipTapApp : Application() {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var settings: Settings
        private set
    lateinit var orchestrator: DealOrchestrator
        private set
    lateinit var speaker: Speaker
        private set

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        orchestrator = DealOrchestrator(
            scope = scope,
            device = { AgentAccessibilityService.device() },
            brain = ::brain,
        )
        speaker = Speaker(this, settings, orchestrator, scope)
    }

    private suspend fun brain(): Brain? {
        val key = settings.apiKey() ?: return null
        return ClaudeBrain(key, settings.current().model)
    }
}
