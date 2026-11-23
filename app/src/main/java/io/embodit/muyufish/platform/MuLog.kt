package io.embodit.muyufish.platform

import android.util.Log
import io.embodit.muyufish.domain.Quat4
import io.embodit.muyufish.domain.Vec3
import java.util.Locale

/**
 * One line per event under the tag `Muyu`, stable prefixes:
 * `STATE UI ITEM STROKE BRUSH ALIGN ANCHOR PLANE DESK WINDOW GATE FRAME DIAG CMD DUMP TAP DRAG SOUND OVERFLOW`.
 */
object MuLog {
    const val TAG = "Muyu"

    fun i(line: String) {
        Log.i(TAG, line)
    }

    fun w(line: String, error: Throwable? = null) {
        Log.w(TAG, line, error)
    }

    fun e(line: String, error: Throwable? = null) {
        Log.e(TAG, line, error)
    }

    fun pos(v: Vec3?): String = if (v == null) "null" else String.format(Locale.US, "(%.3f, %.3f, %.3f)", v.x, v.y, v.z)

    fun quat(q: Quat4?): String = if (q == null) "null" else String.format(Locale.US, "q(%.4f, %.4f, %.4f, %.4f)", q.x, q.y, q.z, q.w)

    fun f(format: String, vararg args: Any?): String = String.format(Locale.US, format, *args)
}
