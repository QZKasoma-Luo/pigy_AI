package io.github.qzkasomaluo.pigyai.core.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class TopLevelDestinationTest {

    @Test
    fun tabsAreDocumentsRemindersNotesInOrder() {
        assertEquals(
            listOf("Documents", "Reminders", "Notes"),
            TopLevelDestination.entries.map { it.name },
        )
    }

    @Test
    fun routesAreDistinct() {
        val routes = TopLevelDestination.entries.map { it.route }
        assertEquals(routes.size, routes.toSet().size)
    }

    @Test
    fun labelResAreDistinct() {
        val labelRes = TopLevelDestination.entries.map { it.labelRes }
        assertEquals(labelRes.size, labelRes.toSet().size)
    }

    @Test
    fun iconResAreDistinct() {
        val iconRes = TopLevelDestination.entries.map { it.iconRes }
        assertEquals(iconRes.size, iconRes.toSet().size)
    }
}
