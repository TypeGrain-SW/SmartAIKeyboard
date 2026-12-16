package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

/**
 * What a skin draws on its keys besides their colors (#494). Pure data: the keycap turns it into paths
 * once per key size (see [com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable]). [caps] change
 * how the whole cap is drawn; [decor] is drawn on the face, under the legend.
 */
data class KeyEffects(val caps: List<CapEffect> = emptyList(), val decor: List<KeyDecor> = emptyList()) {
    /** The cap effects that apply to a key of [role]. */
    fun capsFor(role: KeyRole): List<CapEffect> = caps.filter { role in it.roles }

    /** The decorations that apply to a key of [role]. */
    fun decorFor(role: KeyRole): List<KeyDecor> = decor.filter { role in it.roles }

    val isEmpty: Boolean get() = caps.isEmpty() && decor.isEmpty()

    companion object {
        val NONE = KeyEffects()
    }
}

/** A change to how the whole keycap is drawn. Only the plain keycap takes them (not round, soft or mechanical keys). */
sealed interface CapEffect {
    /** The keys it applies to. */
    val roles: Set<KeyRole>

    /**
     * A bright [color] outline with a soft glow around it, [widthDp] wide and glowing [glowDp] out, like a
     * neon tube; the face is the palette's (dark) top.
     */
    data class GlowOutline(
        val color: Int,
        val widthDp: Float = 1.5f,
        val glowDp: Float = 4f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
    ) : CapEffect

    /**
     * A see-through cap: the face and side drawn at [alpha] (0..1) over the deck, a [gloss] on its upper
     * half, and [underLight] (ARGB, 0 for none) rising from its bottom edge, like light under a clear key.
     */
    data class Translucent(
        val alpha: Float = 0.6f,
        val gloss: Boolean = true,
        val underLight: Int = 0,
        override val roles: Set<KeyRole> = KeyRole.ALL,
    ) : CapEffect

    /** A ring round the face, [widthDp] wide, shaded [light] at the top through [mid] to [dark] at the bottom: metal or pearl. */
    data class Rim(
        val light: Int,
        val mid: Int,
        val dark: Int,
        val widthDp: Float = 2f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
    ) : CapEffect
}

/** Where on the face a decoration lies. */
enum class DecorArea {
    /** The left part of the face, [KeyDecor.Stripes.share] of its width. */
    LEFT,
    /** Both ends of the face, each [KeyDecor.Stripes.share] of its width (the space bar's hazard tape). */
    ENDS,
    /** A band along the bottom, [KeyDecor.Stripes.share] of its height. */
    BOTTOM_BAND,
}

/** A small mark drawn on a key. */
enum class MarkKind { STAR, PLANET, MOON, DOT, SPLATTER, CHEVRONS }

/** Where marks go on the face. */
enum class MarkPlace {
    /** One mark in the bottom corner at the end of the line (bottom right). */
    BOTTOM_END,
    /** One mark near a corner the key's seed picks. */
    CORNER,
    /** A pair, one near each end (a wide key's), the right one mirrored. */
    ENDS,
    /** A pair either side of the middle, as round a space bar's label. */
    FLANKS,
}

/** A decoration on the face of the keys of [roles], drawn under the legend and kept inside the outline. */
sealed interface KeyDecor {
    val roles: Set<KeyRole>

    /**
     * Diagonal stripes of [ink] in [area], over [ground] (ARGB, 0 for the key's own face): hazard tape. Each
     * stripe is [widthDp] wide with [gapDp] between them.
     */
    data class Stripes(
        override val roles: Set<KeyRole>,
        val area: DecorArea,
        val share: Float,
        val ink: Int,
        val ground: Int = 0,
        val widthDp: Float = 3f,
        val gapDp: Float = 3f,
    ) : KeyDecor

    /**
     * Marks of [kinds] in [ink], [sizeDp] across, at [place]. A key gets them with [chance] (0..1), and its
     * kind, both picked by the key's seed, so a key keeps its marks while its neighbours differ.
     */
    data class Marks(
        override val roles: Set<KeyRole>,
        val kinds: List<MarkKind>,
        val ink: Int,
        val sizeDp: Float,
        val place: MarkPlace,
        val chance: Float = 1f,
    ) : KeyDecor
}

/**
 * One key's look from a skin, as its keycap draws it: [outline], the [caps] effects and the [decor] for its
 * role, and its [seed] (which key it is: its seeded outline and marks follow it).
 */
class CapLook(val outline: KeyOutline, val caps: List<CapEffect>, val decor: List<KeyDecor>, val seed: Int) {
    /** Whether the keycap draws its cap as a path (an outline other than the rounded rectangle, or a cap effect). */
    val pathCap: Boolean get() = outline != KeyOutline.ROUNDED || caps.isNotEmpty()

    inline fun <reified T : CapEffect> cap(): T? = caps.firstOrNull { it is T } as T?

    companion object {
        /**
         * The look of a key of [role] for [outline] and [effects]; null when it has nothing of its own, so
         * the keycap draws exactly as it did before skins. [plainCap] is false for round, soft and mechanical
         * keys: they keep their own outline and take no cap effects, only the decorations.
         */
        fun of(outline: KeyOutline, effects: KeyEffects, role: KeyRole, seed: Int, plainCap: Boolean): CapLook? {
            val o = if (plainCap) outline else KeyOutline.ROUNDED
            val caps = if (plainCap) effects.capsFor(role) else emptyList()
            val decor = effects.decorFor(role)
            if (o == KeyOutline.ROUNDED && caps.isEmpty() && decor.isEmpty()) return null
            return CapLook(o, caps, decor, seed)
        }
    }
}
