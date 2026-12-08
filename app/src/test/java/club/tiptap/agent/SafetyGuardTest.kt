package club.tiptap.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyGuardTest {
    @Test fun blocksMoneyButtons() {
        listOf("Book Auto", "Confirm pickup", "Request UberGo", "Proceed to Pay", "Place Order", "Slide to book", "PAY ₹142")
            .forEach { assertTrue(it, SafetyGuard.isForbidden(it)) }
    }

    @Test fun allowsNavigation() {
        listOf("Where to?", "Auto ₹142", "Add", "View Cart", "Search for dishes", "Bookings", "Airport Terminal 1")
            .forEach { assertFalse(it, SafetyGuard.isForbidden(it)) }
    }
}

class CategoryTest {
    @Test fun detectsFood() = assertTrue(DealAgent.categoryOf("order a paneer biryani") == Category.FOOD)
    @Test fun defaultsToCab() = assertTrue(DealAgent.categoryOf("cheapest ride to the airport") == Category.CAB)
}
