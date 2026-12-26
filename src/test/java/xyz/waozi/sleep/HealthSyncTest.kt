package xyz.waozi.sleep

import org.junit.Assert.assertEquals
import org.junit.Test

class HealthSyncTest {
    @Test fun syncTransfersTimesOnlyAndRepeatingDoesNothing() {
        val local = listOf(Night(10, 20, "1", "private", 5, "tags"))
        val remote = listOf(Night(20, 30), Night(20, 25), Night(25, 28))
        val plan = healthPlan(local, remote, 10, 40)
        assertEquals(listOf(Night(20, 30)), plan.imports)
        assertEquals(listOf(Night(10, 20)), plan.exports)
        assertEquals(HealthPlan(emptyList(), emptyList()), healthPlan(local + plan.imports, remote + plan.exports, 10, 40))
    }

    @Test fun importOnlyNeverExportsEvenWithUnmatchedLocalSessions() {
        val local = listOf(Night(10, 20, note = "private"))
        val remote = listOf(Night(15, 25), Night(25, 35, note = "watch"))
        val plan = healthPlan(local, remote, 10, 40, importOnly = true)
        assertEquals(HealthPlan(listOf(Night(25, 35)), emptyList()), plan)
        assertEquals(HealthPlan(emptyList(), emptyList()),
            healthPlan(local + plan.imports, remote, 10, 40, importOnly = true))
    }

    @Test fun conflictingActiveFutureAndInvalidRecordsAreSkipped() {
        val local = listOf(Night(12, 18), Night(20, 30), Night(40))
        val remote = listOf(Night(8, 13), Night(25, 32), Night(33, 33), Night(35, 34), Night(39, 45), Night(55, 70))
        assertEquals(HealthPlan(emptyList(), emptyList()), healthPlan(local, remote, 10, 60))
    }
}
