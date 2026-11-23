package io.embodit.muyufish.platform.input

import io.embodit.muyufish.domain.Target
import io.embodit.muyufish.domain.Zone
import io.embodit.muyufish.domain.targetOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Hit replay (design acceptance M5, board-input 命中回放): logged hit paths — as BoardInput writes them to
 * files/input-log.txt — resolve back to the right target through the same resolver the live input uses.
 */
class InputReplayTest {
    private fun resolve(path: String): Target? = resolvePath(parseLoggedPath(path), ::targetOf)

    @Test fun everyTargetResolvesFromItsOwnPath() {
        assertEquals(Target.ZONE_CENTER, resolve("mark:center < zone:center < fishGroup < trayRoot < stageRoot"))
        assertEquals(Target.ZONE_LEFT, resolve("zone:left < fishGroup < trayRoot < stageRoot"))
        assertEquals(Target.ZONE_RIGHT, resolve("mark:right < zone:right < fishGroup < trayRoot"))
        assertEquals(Target.MALLET, resolve("? < malletRest < mallet < trayRoot < stageRoot"))
        assertEquals(Target.LAMP, resolve("lampShade < beat_lamp < trayRoot"))
        assertEquals(Target.TAG, resolve("tagFace < tag < trayRoot"))
        assertEquals(Target.TRAY, resolve("trayMesh < tray < trayRoot < stageRoot"))
    }

    @Test fun nothingOfOursIsNull() {
        assertNull(resolve("fishModel < fishBody < fishGroup < trayRoot < stageRoot"))
        assertNull(resolve("<none>"))
    }

    @Test fun lampStrikesTheMiddle() {
        assertEquals(Zone.CENTER, Target.LAMP.zone)
        assertNull(Target.TAG.zone)
    }

    @Test fun logLinesReplay() {
        val lines =
            listOf(
                "11-22 17:01:02.003 BoardInput TAP src=eye-hand kind=GazePinch hit=ZONE_CENTER path=mark:center < zone:center < fishGroup < trayRoot pos=(1, 2, 3)",
                "11-22 17:01:03.100 BoardInput DRAG->TAP src=hand-ray hit=ZONE_LEFT path=zone:left < fishGroup < trayRoot travel=0.004m 120ms",
                "11-22 17:01:04.000 BoardInput POINTER down src=controller kind=Pointer hit=null path=<none>",
                "11-22 17:01:05.000 BoardInput TAP src=controller kind=Pointer hit=MALLET path=malletRest < mallet < trayRoot pos=(0, 0, 0)",
            )
        assertEquals(listOf(Target.ZONE_CENTER, Target.ZONE_LEFT, null, Target.MALLET), lines.map { InputReplay.targetOfLine(it) })
    }
}
