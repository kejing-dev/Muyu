package io.embodit.muyufish.domain

/**
 * What a 3D tap can land on (design `input.targets`, Full Space): the three strike zones, the resting mallet, the lamp
 * (beat runs only), the 面板 tag (window closed only) and the tray (its collider starts eye-hand / hand-ray drags).
 * Every holder entity is named after its target; [targetOf] maps a name back (a top-level function, so the resolver
 * never references an object that is still being built — build lessons, bonsai 2026-11-19).
 */
enum class Target(val id: String) {
    ZONE_LEFT("zone:left"),
    ZONE_CENTER("zone:center"),
    ZONE_RIGHT("zone:right"),
    MALLET("mallet"),
    LAMP("beat_lamp"),
    TAG("tag"),
    TRAY("tray");

    /** The zone a tap on this target strikes (the lamp strikes the middle, design `beat_lamp`). */
    val zone: Zone?
        get() = when (this) {
            ZONE_LEFT -> Zone.LEFT
            ZONE_CENTER, LAMP -> Zone.CENTER
            ZONE_RIGHT -> Zone.RIGHT
            else -> null
        }
}

fun targetOf(name: String): Target? = Target.entries.firstOrNull { it.id == name }

fun zoneTarget(z: Zone): Target = when (z) { Zone.LEFT -> Target.ZONE_LEFT; Zone.CENTER -> Target.ZONE_CENTER; Zone.RIGHT -> Target.ZONE_RIGHT }
