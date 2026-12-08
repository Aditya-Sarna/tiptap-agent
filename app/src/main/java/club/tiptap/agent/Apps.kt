package club.tiptap.agent

enum class Category { CAB, FOOD }

/** An app Tip Tap knows how to compare. Add a new one here and in the manifest's <queries>. */
data class TargetApp(val name: String, val packageName: String, val category: Category)

object Apps {
    val all = listOf(
        TargetApp("Uber", "com.ubercab", Category.CAB),
        TargetApp("Ola", "com.olacabs.customer", Category.CAB),
        TargetApp("Rapido", "com.rapido.passenger", Category.CAB),
        TargetApp("Swiggy", "in.swiggy.android", Category.FOOD),
        TargetApp("Zomato", "com.application.zomato", Category.FOOD),
    )

    fun forCategory(c: Category) = all.filter { it.category == c }
}

/** One priced choice the agent found inside an app, e.g. "Rapido Auto, ₹142". */
data class Option(
    val app: String,
    val name: String,
    val priceInr: Double,
    val etaMinutes: Int? = null,
    val note: String? = null,
) {
    fun spoken(): String = buildString {
        append("$app $name, ${priceInr.toInt()} rupees")
        etaMinutes?.let { append(", $it minutes away") }
    }
}
