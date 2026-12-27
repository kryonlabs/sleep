package xyz.waozi.sleep

import java.io.File
import java.io.RandomAccessFile

// A newline commits a reading. Only inspect the tail when opening or recovering a log.
internal fun File.discardPartialRow(): Boolean {
    if (!exists()) return false
    return RandomAccessFile(this, "rw").use { file ->
        var end = file.length()
        while (end > 0) {
            file.seek(end - 1)
            if (file.read() == '\n'.code) break
            end--
        }
        if (end < file.length()) file.setLength(end)
        end > 0
    }
}
