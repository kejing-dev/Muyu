package io.embodit.muyufish.platform.input

import io.embodit.muyufish.domain.Target
import io.embodit.muyufish.domain.targetOf

/**
 * Replays files/input-log.txt (BoardInputLog): a `TAP …` or `DRAG->TAP …` line's hit path back to its target with the
 * same resolver the live input uses (resolvePath + parseLoggedPath, design `input.log`). Pure.
 */
object InputReplay {
    fun targetOfLine(line: String): Target? {
        if (!line.contains("TAP ")) return null
        val path = line.substringAfter("path=", "").substringBefore(" pos=").trim()
        if (path.isEmpty()) return null
        return resolvePath(parseLoggedPath(path), ::targetOf)
    }
}
