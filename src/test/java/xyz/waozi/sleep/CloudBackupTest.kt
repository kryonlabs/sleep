package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class CloudBackupTest {
    private val rows = listOf(Night(20, 30), Night(10, 20))

    @Test fun simultaneousBackupsHaveDistinctVersionedUtcNames() {
        val first = snapshotName(0, 2)
        assertTrue(first.startsWith("Sleep-v1-19700101-000000Z-2-"))
        assertTrue(first.endsWith(".sleep"))
        assertNotEquals(first, snapshotName(0, 2))
        validateSnapshot(first, rows)
    }

    @Test fun rejectTruncationEvenAtACompleteRowBoundary() {
        val name = snapshotName(1000, 2)
        assertThrows(IllegalArgumentException::class.java) { validateSnapshot(name, rows.take(1)) }
        assertThrows(IllegalArgumentException::class.java) { validateSnapshot(name, emptyList()) }
    }

    @Test fun rejectOverlapsBeforeRestoreAndAcceptExistingDiaryNames() {
        validateSnapshot("Sleep-2026-12-26.sleep", rows)
        assertThrows(IllegalArgumentException::class.java) {
            validateSnapshot(snapshotName(0, 2), listOf(Night(20, 30), Night(10, 21)))
        }
    }
}
