package club.tiptap.agent

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The whole flow: understand the request, check each app, pick the cheapest,
 * then fill it in and stop before payment.
 *
 * Lives outside the Activity so the work keeps going while the other apps are on screen.
 */
object DealAgent {

    sealed interface State {
        data object Idle : State
        data class Working(val what: String) : State
        data class Compared(val command: String, val options: List<Option>) : State
        data class ReadyToPay(val option: Option, val message: String) : State
        data class Failed(val message: String) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private val _log = MutableStateFlow(listOf<String>())
    val log: StateFlow<List<String>> = _log

    private fun log(line: String) { _log.value = (_log.value + line).takeLast(200) }

    private val foodWords = Regex(
        """\b(food|order|eat|hungry|pizza|biryani|burger|dosa|thali|lunch|dinner|breakfast|swiggy|zomato|deliver)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun categoryOf(command: String): Category =
        if (foodWords.containsMatchIn(command)) Category.FOOD else Category.CAB

    fun compare(command: String, ourPackage: String) {
        val service = AgentAccessibilityService.instance
            ?: return fail("Turn on the Tip Tap accessibility service first.")
        job?.cancel()
        _log.value = emptyList()
        job = scope.launch {
            try {
                val category = categoryOf(command)
                val agent = AppAgent(service, ::log)
                val found = mutableListOf<Option>()
                val apps = Apps.forCategory(category)
                for (app in apps) {
                    _state.value = State.Working("Checking ${app.name}…")
                    Voice.say("Checking ${app.name}")
                    val outcome = agent.run(app, compareGoal(category, command))
                    log("${app.name}: ${outcome.status}. ${outcome.message}")
                    found += outcome.options
                }
                service.bringBack(ourPackage)
                if (found.isEmpty()) return@launch fail("I couldn't read any prices. See the log for what happened.")

                val sorted = found.sortedBy { it.priceInr }
                _state.value = State.Compared(command, sorted)
                Voice.say("Cheapest is ${sorted.first().spoken()}. Should I set it up?")
            } catch (e: Exception) {
                fail("Something went wrong: ${e.message}")
            }
        }
    }

    fun prefill(command: String, option: Option) {
        val service = AgentAccessibilityService.instance
            ?: return fail("Turn on the Tip Tap accessibility service first.")
        val app = Apps.all.first { it.name == option.app }
        job?.cancel()
        job = scope.launch {
            try {
                _state.value = State.Working("Setting up ${option.app} ${option.name}…")
                val outcome = AppAgent(service, ::log).run(app, prefillGoal(command, option))
                if (outcome.status == "ready_for_payment") {
                    _state.value = State.ReadyToPay(option, outcome.message)
                    Voice.say("Done. Check the details on ${option.app} and press the final button yourself.")
                } else {
                    fail(outcome.message)
                }
            } catch (e: Exception) {
                fail("Something went wrong: ${e.message}")
            }
        }
    }

    fun cancel() { job?.cancel(); _state.value = State.Idle }

    private fun fail(message: String) {
        _state.value = State.Failed(message)
        Voice.say(message)
    }

    private fun compareGoal(category: Category, command: String) = when (category) {
        Category.CAB -> """
            The user said: "$command".
            Set the drop location they asked for, and the pickup if they named one (otherwise keep the current location).
            When the ride options with prices are on screen, call report_options with every option you see,
            then call finish with status done. Do not choose or book a ride.
        """.trimIndent()
        Category.FOOD -> """
            The user said: "$command".
            Search for what they want. Pick the best-matching restaurant that is open and delivers now
            (prefer good ratings). Add one portion to the cart and open the cart.
            Report ONE option named "<dish> from <restaurant>" whose price is the cart's final total
            including delivery fee, taxes and charges. Then call finish with status done. Do not place the order.
        """.trimIndent()
    }

    private fun prefillGoal(command: String, option: Option) = """
        The user said: "$command".
        They chose "${option.name}" at about ${option.priceInr.toInt()} rupees.
        Get the app to the screen where the only thing left is the user pressing the final
        book / confirm / pay button, with this choice selected and all details filled in.
        Then call finish with status ready_for_payment. If the price changed by more than 10%,
        still stop there, and say the new price in your message.
    """.trimIndent()
}
