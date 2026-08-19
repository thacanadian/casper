package com.casper.ai.notifications

import com.casper.ai.memory.NotificationRow
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationIntelligenceTest {
    @Test
    fun priorityOrderingIsStable() {
        assertTrue(NotificationIntelligence.priorityRank("urgent") > NotificationIntelligence.priorityRank("high"))
        assertTrue(NotificationIntelligence.priorityRank("high") > NotificationIntelligence.priorityRank("normal"))
        assertTrue(NotificationIntelligence.priorityRank("normal") > NotificationIntelligence.priorityRank("low"))
    }

    @Test
    fun digestSurfacesUrgentBeforeNormal() {
        val now = System.currentTimeMillis()
        val normal = row(1, "normal", "Routine", now + 100)
        val urgent = row(2, "urgent", "Security alert", now)
        val digest = NotificationIntelligence.digest(listOf(normal, urgent), limit = 10)
        assertTrue(digest.indexOf("Security alert") < digest.indexOf("Routine"))
        assertTrue(digest.contains("1 urgent"))
    }

    private fun row(id: Long, priority: String, title: String, time: Long) = NotificationRow(
        id = id,
        packageName = "test.package",
        title = title,
        body = "body",
        postedAt = time,
        notificationKey = "key-$id",
        category = null,
        importance = 0,
        priority = priority,
        isOngoing = false,
        appLabel = "Test",
        removedAt = null,
    )
}
