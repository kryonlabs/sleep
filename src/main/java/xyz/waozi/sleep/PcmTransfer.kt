package xyz.waozi.sleep

import kotlinx.coroutines.delay

// Android counts individual shorts, including both channels in a stereo stream.
// Suspend between calls so a full output buffer or empty input cannot hold the runtime.
internal suspend fun transferPcm(samples: Int, samplesPerSecond: Int, transfer: (Int, Int) -> Int) {
    var offset = 0
    var waitMs = 1L
    var stalledMs = 0L
    while (offset < samples) {
        // Even a continuously ready stream must allow cancellation between blocks.
        delay(waitMs)
        val remaining = samples - offset
        val count = transfer(offset, remaining)
        check(count >= 0 && count <= remaining)
        if (count == 0) {
            stalledMs += waitMs
            check(stalledMs < 2000L)
        } else {
            stalledMs = 0L
            offset += count
        }
        waitMs = maxOf(1L, (samples - offset) * 1000L / samplesPerSecond)
    }
}
