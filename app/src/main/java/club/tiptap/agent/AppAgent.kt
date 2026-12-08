package club.tiptap.agent

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTool
import com.anthropic.models.beta.messages.BetaToolResultBlockParam
import com.anthropic.models.beta.messages.BetaToolUseBlock
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.delay
import kotlin.jvm.optionals.getOrNull

/**
 * Drives ONE app towards one goal with a Claude tool-use loop:
 * read screen -> Claude picks an action -> do it -> read screen again.
 */
class AppAgent(
    private val service: AgentAccessibilityService,
    private val log: (String) -> Unit,
) {
    companion object {
        const val MODEL = "claude-opus-5-5"
        private const val MAX_STEPS = 30
        private const val SETTLE_MS = 1500L

        private val client: AnthropicClient by lazy {
            AnthropicOkHttpClient.builder().apiKey(BuildConfig.ANTHROPIC_API_KEY).build()
        }

        private val SYSTEM = """
            You operate an Android app on the user's phone through its accessibility tree.
            Each screen arrives as a numbered list: [id] kind "label" (tap, type, scroll).
            Use only the ids from the latest screen; ids change after every action.

            Rules:
            - Never press the final button that books, confirms, requests or pays. The phone blocks it anyway.
              The user always presses it themselves.
            - Do not change the payment method, apply wallets, or sign up for anything.
            - Do not accept new terms, permissions or subscriptions. If a popup needs that, dismiss it or call finish with failed.
            - If a login, OTP or captcha screen appears, call finish with status failed and say so.
            - Prices: always read the final price shown (with fees). Use rupees as a number, e.g. 142.5.
            - Popups, offers and "rate your last ride" screens: close them and continue.
            - Be quick: take the shortest path, one action per step.
        """.trimIndent()

        private fun prop(type: String, desc: String, extra: Map<String, Any> = emptyMap()) =
            JsonValue.from(mapOf("type" to type, "description" to desc) + extra)

        private fun tool(name: String, desc: String, props: Map<String, JsonValue>, required: List<String>) =
            BetaTool.builder()
                .name(name)
                .description(desc)
                .inputSchema(
                    BetaTool.InputSchema.builder()
                        .properties(
                            BetaTool.InputSchema.Properties.builder()
                                .apply { props.forEach { (k, v) -> putAdditionalProperty(k, v) } }
                                .build()
                        )
                        .required(required)
                        .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                        .build()
                )
                .strict(true)
                .build()

        private val TOOLS = listOf(
            tool("tap", "Tap an element by id.", mapOf("id" to prop("integer", "Element id")), listOf("id")),
            tool(
                "type_text", "Replace the text of an editable field.",
                mapOf("id" to prop("integer", "Element id of the text field"), "text" to prop("string", "Text to type")),
                listOf("id", "text"),
            ),
            tool(
                "scroll", "Scroll the main list.",
                mapOf("direction" to prop("string", "up or down", mapOf("enum" to listOf("up", "down")))),
                listOf("direction"),
            ),
            tool("press_back", "Press the Android back button.", emptyMap(), emptyList()),
            tool(
                "wait", "Wait for something to load.",
                mapOf("seconds" to prop("integer", "1 to 5")), listOf("seconds"),
            ),
            tool(
                "report_options",
                "Report every priced option you can see for the user's request. Call once when prices are visible.",
                mapOf(
                    "options" to JsonValue.from(
                        mapOf(
                            "type" to "array",
                            "items" to mapOf(
                                "type" to "object",
                                "additionalProperties" to false,
                                "properties" to mapOf(
                                    "name" to mapOf("type" to "string", "description" to "e.g. Auto, Bike, Go Sedan, or dish + restaurant"),
                                    "price_inr" to mapOf("type" to "number"),
                                    "eta_minutes" to mapOf("type" to listOf("integer", "null")),
                                    "note" to mapOf("type" to listOf("string", "null"), "description" to "surge, offer, delivery fee..."),
                                ),
                                "required" to listOf("name", "price_inr", "eta_minutes", "note"),
                            ),
                        )
                    )
                ),
                listOf("options"),
            ),
            tool(
                "finish", "End the task.",
                mapOf(
                    "status" to prop("string", "Outcome", mapOf("enum" to listOf("done", "ready_for_payment", "failed"))),
                    "message" to prop("string", "One short sentence for the user"),
                ),
                listOf("status", "message"),
            ),
        )
    }

    data class Outcome(val status: String, val message: String, val options: List<Option>)

    suspend fun run(app: TargetApp, goal: String): Outcome {
        if (!service.launch(app.packageName)) return Outcome("failed", "${app.name} is not installed.", emptyList())
        delay(SETTLE_MS * 2)

        val params = MessageCreateParams.builder()
            .model(MODEL)
            .maxTokens(16000L)
            .system(SYSTEM)
            // Navigation steps are simple; low effort keeps each step fast.
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
            // If a safety classifier declines, retry on a fallback model instead of failing.
            .addBeta("server-side-fallback-2026-07-01")
            .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
            .apply { TOOLS.forEach { addTool(it) } }
            .addUserMessage("App: ${app.name}\nTask: $goal\n\nCurrent screen:\n${service.describeScreen()}")

        val options = mutableListOf<Option>()

        repeat(MAX_STEPS) { step ->
            val response = client.beta().messages().create(params.build())
            if (response.stopReason().getOrNull() == BetaStopReason.REFUSAL) {
                return Outcome("failed", "The model declined this step.", options)
            }
            params.addMessage(response)

            val calls = response.content().mapNotNull { it.toolUse().getOrNull() }
            if (calls.isEmpty()) return Outcome("done", "Stopped without finishing.", options)

            var finished: Outcome? = null
            val results = calls.map { call ->
                val input = inputOf(call)
                log("${app.name} · step ${step + 1}: ${call.name()} $input")
                val text = when (call.name()) {
                    "tap" -> service.tap(input.int("id")).text()
                    "type_text" -> service.type(input.int("id"), input["text"].toString()).text()
                    "scroll" -> service.scroll(input["direction"] == "down").text()
                    "press_back" -> service.back().text()
                    "wait" -> { delay(input.int("seconds").coerceIn(1, 5) * 1000L); "Waited." }
                    "report_options" -> {
                        options += parseOptions(app.name, input["options"])
                        "Recorded ${options.size} options. Now call finish unless you were asked to do more."
                    }
                    "finish" -> {
                        finished = Outcome(input["status"].toString(), input["message"].toString(), options)
                        "OK"
                    }
                    else -> "Unknown tool."
                }
                text to call
            }
            finished?.let { return it }

            delay(SETTLE_MS)
            val screen = service.describeScreen()
            val blocks = results.mapIndexed { i, (text, call) ->
                // Attach the fresh screen once, to the last result.
                val content = if (i == results.lastIndex) "$text\n\nCurrent screen:\n$screen" else text
                BetaContentBlockParam.ofToolResult(
                    BetaToolResultBlockParam.builder().toolUseId(call.id()).content(content).build()
                )
            }
            params.addUserMessageOfBetaContentBlockParams(blocks)
        }
        return Outcome("failed", "Took too many steps in ${app.name}.", options)
    }

    private fun AgentAccessibilityService.Result.text() = when (this) {
        is AgentAccessibilityService.Result.Ok -> message
        is AgentAccessibilityService.Result.Error -> "Error: $message"
    }

    @Suppress("UNCHECKED_CAST")
    private fun inputOf(call: BetaToolUseBlock): Map<String, Any?> =
        call._input().convert(Map::class.java) as? Map<String, Any?> ?: emptyMap()

    private fun Map<String, Any?>.int(key: String): Int = (this[key] as Number).toInt()

    @Suppress("UNCHECKED_CAST")
    private fun parseOptions(app: String, raw: Any?): List<Option> =
        (raw as? List<Map<String, Any?>>).orEmpty().mapNotNull { o ->
            val price = (o["price_inr"] as? Number)?.toDouble() ?: return@mapNotNull null
            Option(app, o["name"].toString(), price, (o["eta_minutes"] as? Number)?.toInt(), o["note"] as? String)
        }
}
