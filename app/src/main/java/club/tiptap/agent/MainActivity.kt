package club.tiptap.agent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

/** A deliberately plain screen: speak or type a request, see what the agent does, pick a deal. */
class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private lateinit var input: EditText
    private lateinit var choices: LinearLayout
    private lateinit var logView: TextView
    private lateinit var serviceButton: Button
    private var recognizer: SpeechRecognizer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Voice.init(this)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad * 2, pad, pad) }

        root.addView(TextView(this).apply { text = "Tip Tap"; textSize = 28f })
        root.addView(TextView(this).apply {
            text = "Say \"cheapest cab to the airport\" or \"order a paneer biryani\". " +
                "I compare the apps and stop before payment. You always press the last button."
        })

        serviceButton = Button(this).apply {
            text = "Turn on the Tip Tap accessibility service"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        root.addView(serviceButton)

        input = EditText(this).apply { hint = "What do you want?" }
        root.addView(input)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        row.addView(Button(this).apply { text = "🎤 Speak"; setOnClickListener { listen() } })
        row.addView(Button(this).apply { text = "Find cheapest"; setOnClickListener { go() } })
        row.addView(Button(this).apply { text = "Stop"; setOnClickListener { DealAgent.cancel() } })
        root.addView(row)

        status = TextView(this).apply { textSize = 18f; setPadding(0, pad, 0, pad / 2) }
        root.addView(status)
        choices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(choices)

        root.addView(TextView(this).apply { text = "What the agent did"; setPadding(0, pad, 0, 0) })
        logView = TextView(this).apply { textSize = 12f; setTextIsSelectable(true) }
        root.addView(logView)

        setContentView(ScrollView(this).apply { addView(root) })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { DealAgent.state.collect { render(it) } }
                launch { DealAgent.log.collect { logView.text = it.joinToString("\n") } }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        serviceButton.visibility =
            if (AgentAccessibilityService.instance == null) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun go() {
        val command = input.text.toString().trim()
        if (command.isEmpty()) { status.text = "Type or say what you want first."; return }
        if (BuildConfig.ANTHROPIC_API_KEY.isBlank()) { status.text = "Add ANTHROPIC_API_KEY to local.properties and rebuild."; return }
        DealAgent.compare(command, packageName)
    }

    private fun render(state: DealAgent.State) {
        choices.removeAllViews()
        status.text = when (state) {
            DealAgent.State.Idle -> ""
            is DealAgent.State.Working -> state.what
            is DealAgent.State.Failed -> "⚠️ ${state.message}"
            is DealAgent.State.ReadyToPay ->
                "✅ ${state.option.app} is ready. Check the details there and press the final button yourself.\n${state.message}"
            is DealAgent.State.Compared -> {
                state.options.forEachIndexed { i, o ->
                    choices.addView(Button(this).apply {
                        val tag = if (i == 0) "  ← cheapest" else ""
                        text = "${o.app} · ${o.name} · ₹${o.priceInr.toInt()}" +
                            (o.etaMinutes?.let { " · $it min" } ?: "") + tag
                        isAllCaps = false
                        setOnClickListener { DealAgent.prefill(state.command, o) }
                    })
                }
                "Tap one to set it up (stops before payment):"
            }
        }
    }

    // ---- speech input ----

    private fun listen() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { status.text = "Speech recognition isn't available on this phone."; return }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                    input.setText(heard)
                    handleSpoken(heard)
                }
                override fun onError(error: Int) { status.text = "Didn't catch that. Try again." }
                override fun onReadyForSpeech(params: Bundle?) { status.text = "Listening…" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            })
        }
    }

    /** "yes" after a comparison sets up the cheapest; anything else is a new request. */
    private fun handleSpoken(heard: String) {
        val s = DealAgent.state.value
        if (s is DealAgent.State.Compared && Regex("""^(yes|haan|ha|ok|okay|go ahead|do it)\b""", RegexOption.IGNORE_CASE).containsMatchIn(heard.trim())) {
            DealAgent.prefill(s.command, s.options.first())
        } else {
            go()
        }
    }

    override fun onDestroy() { recognizer?.destroy(); super.onDestroy() }
}
