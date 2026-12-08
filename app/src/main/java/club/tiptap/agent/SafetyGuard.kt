package club.tiptap.agent

/**
 * The one hard rule of Tip Tap: the agent never presses the button that spends money.
 *
 * This check runs in code on every tap, whatever the model asks for, so a confused or
 * manipulated model still cannot book a ride or place an order.
 */
object SafetyGuard {
    private val forbidden = Regex(
        listOf(
            """\bbook\b""", """\bbook (ride|now|auto|cab|bike)""",
            """\bconfirm\b""", """\brequest\b""",
            """\bpay\b""", """\bpay now\b""", """proceed to pay""", """\bpayment\b""",
            """place order""", """\bcheckout\b""", """slide to""", """swipe to""",
            """\border now\b""", """\bbuy\b""",
        ).joinToString("|"),
        RegexOption.IGNORE_CASE,
    )

    /** Text of the element and of the clickable ancestor that would actually receive the tap. */
    fun isForbidden(vararg labels: String?): Boolean =
        labels.filterNotNull().any { forbidden.containsMatchIn(it) }
}
