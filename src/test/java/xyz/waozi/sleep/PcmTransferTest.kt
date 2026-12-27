package xyz.waozi.sleep

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class PcmTransferTest {
    @Test fun shortTransfersResumeAtFirstUnsentSample() = runBlocking {
        val replies = listOf(2, 0, 1, 3).iterator()
        val calls = mutableListOf<Pair<Int, Int>>()
        transferPcm(6, 48000) { offset, count ->
            calls.add(offset to count)
            replies.next()
        }
        assertEquals(listOf(0 to 6, 2 to 4, 2 to 4, 3 to 3), calls)
    }

    @Test fun errorsAndOversizedRepliesStopImmediately() {
        for (error in listOf(-2, 5)) {
            assertThrows(IllegalStateException::class.java) {
                runBlocking { transferPcm(4, 16000) { _, _ -> error } }
            }
        }
    }

    @Test fun cancellationStopsRetriesOnAnEmptyDevice() = runBlocking {
        val waiting = CompletableDeferred<Unit>()
        var calls = 0
        val job = launch {
            transferPcm(1600, 16000) { _, _ ->
                calls++
                waiting.complete(Unit)
                0
            }
        }
        waiting.await()
        job.cancelAndJoin()
        assertEquals(1, calls)
    }
}
