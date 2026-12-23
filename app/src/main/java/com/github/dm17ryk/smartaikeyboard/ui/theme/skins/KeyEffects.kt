package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import androidx.annotation.StringRes

/**
 * What a skin draws on its keys besides their colors (#494). Pure data: the keycap turns it into paths
 * once per key size (see [com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable]). [caps] change
 * how the whole cap is drawn; [decor] is drawn on the face, under the legend.
 */
data class KeyEffects(
    val caps: List<CapEffect> = emptyList(),
    val decor: List<KeyDecor> = emptyList(),
    /** A glow round the legends when the backlight gives them none (#478): neon and laser light. */
    val legendGlow: LegendGlow? = null,
    /** A New Year skin's snow, pictures, garland and badges (#535); null for none. */
    val newYear: NewYearDecor? = null,
) {
    /** The cap effects that apply to a key of [role]. */
    fun capsFor(role: KeyRole): List<CapEffect> = caps.filter { role in it.roles }

    /** The decorations that apply to a key of [role]. */
    fun decorFor(role: KeyRole): List<KeyDecor> = decor.filter { role in it.roles }

    /** The small word a key of [role] carries under its legend (see [KeyDecor.Caption]); null for none. */
    fun captionFor(role: KeyRole): KeyDecor.Caption? = decor.firstOrNull { it is KeyDecor.Caption && role in it.roles } as KeyDecor.Caption?

    val isEmpty: Boolean get() = caps.isEmpty() && decor.isEmpty() && legendGlow == null && newYear == null

    companion object {
        val NONE = KeyEffects()
    }
}

/**
 * A soft [color] light round a key's legend, [radiusDp] wide, moved [dyDp] down (a drop shadow when dark).
 * With [overRim], it is a crisp outline [radiusDp] wide round a typewriter key's letters instead, which keeps them
 * readable where they reach onto the metal rim: they are fitted larger, their edges up to the rim's inner edge (#598).
 */
data class LegendGlow(val color: Int, val radiusDp: Float = 3f, val dyDp: Float = 0f, val overRim: Boolean = false)

/**
 * A change to how the whole keycap is drawn. Only the plain keycap takes them, and a worn skin's mechanical
 * keycap on its face (#623); not round or soft keys, except that round (typewriter) keys take a [Halo] and a
 * [Glint] round their own cap, and a [TypeCap] in place of it.
 */
sealed interface CapEffect {
    /** A stone or metal surface (#516), with its own wear pattern and edge treatment. */
    data class Material(
        val finish: Finish,
        val face: Int,
        val enter: Boolean = false,
        override val roles: Set<KeyRole> = KeyRole.ALL,
    ) : CapEffect

    /** The keys it applies to. */
    val roles: Set<KeyRole>

    /**
     * A bright [color] outline with a soft glow around it, [widthDp] wide and glowing [glowDp] out, like a
     * neon tube; the face is the palette's (dark) top. [strength] scales how bright the glow is (1: as
     * before). The glow stays in the key's cell: a light that spreads past it is a [Halo] drawn [Halo.under]
     * the keys.
     */
    data class GlowOutline(
        val color: Int,
        val widthDp: Float = 1.5f,
        val glowDp: Float = 4f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
        val strength: Float = 1f,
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

    /**
     * A ring round the face, [widthDp] wide, shaded [light] at the top through [mid] to [dark] at the bottom: metal or
     * pearl. With [underTail] (not 0), a key whose letter reaches the ring at the bottom (a Ц's, Щ's or Д's tail,
     * #598) has the ring in that color along a short arc under the letter, fading into the ring at its ends, and no
     * [InnerLine] there: the tail keeps 4.5:1 with what is round it. Other keys keep the ring as it is.
     */
    data class Rim(
        val light: Int,
        val mid: Int,
        val dark: Int,
        val widthDp: Float = 2f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
        val underTail: Int = 0,
    ) : CapEffect

    /**
     * A glossy highlight over the upper [share] of the face, white at [alpha] (0..1) at its top fading to
     * nothing, [insetDp] in from the face's edge: jelly, candy and bubble keys.
     */
    data class Gloss(
        val alpha: Float = 0.55f,
        val share: Float = 0.42f,
        val insetDp: Float = 2f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
    ) : CapEffect

    /**
     * Light on the face's top and left inner edge in [light], shadow on its bottom and right in [dark]
     * (both ARGB), [widthDp] wide: a chiselled or moulded edge.
     */
    data class Bevel(
        val light: Int,
        val dark: Int,
        val widthDp: Float = 1f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
    ) : CapEffect

    /**
     * A soft [color] glow under the whole key, [spreadDp] past its edge: a light under the key. By default it
     * glows inside the key's own cell (the cap is drawn that much smaller). [under] draws it instead with the
     * deck, under all the keys at once (see [KeyBedDrawable]): blurred, as wide as it likes, over the gaps and
     * under the keys next to it, and the cap keeps its full size (#478). On a round (typewriter) key it is the
     * light on the plate round its foot, as the key light draws it.
     */
    data class Halo(
        val color: Int,
        val spreadDp: Float = 4f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
        val under: Boolean = false,
    ) : CapEffect

    /**
     * A thin line [insetDp] inside the face's edge, [widthDp] wide, in [color]: a frame drawn on the key. Unlike
     * the other effects, a key draws every inner line it has, in order: a ring and a frame line inside it (#610).
     */
    data class InnerLine(
        val color: Int,
        val insetDp: Float = 2f,
        val widthDp: Float = 0.5f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
    ) : CapEffect

    /**
     * A soap film's rainbow round the face: every hue round the edge at [edgeAlpha] (0..1), fading to
     * [midAlpha] in the middle; [turn] (0..1) turns the hues, so keys may differ, and with [perKey] each key
     * turns them further by its seed, as no two bubbles catch the light alike. The edge band is [edgeDp] deep;
     * with [fade] it fades from the edge inward over that depth instead of ending sharp, a film filling the bubble.
     */
    data class Iridescent(
        val edgeAlpha: Float = 0.9f,
        val midAlpha: Float = 0.1f,
        val turn: Float = 0f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
        val perKey: Boolean = false,
        val edgeDp: Float = 3f,
        val fade: Boolean = false,
    ) : CapEffect

    /**
     * Glints on a glossy round cap: a thin arc of light in [arc] (ARGB, 0 for none) round the face, from
     * [arcFrom] to [arcTo] degrees clockwise from its right, [arcInset] of the face in from its edge and
     * [arcDp] wide, and a dot of [dot] (0 for none), [dotDp] across, at [dotX], [dotY] (shares of the face):
     * the reflections on a soap bubble or a glass dome.
     */
    data class Glint(
        val arc: Int = 0xDCFFFFFF.toInt(),
        val dot: Int = 0xAAFFFFFF.toInt(),
        val arcFrom: Float = 200f,
        val arcTo: Float = 250f,
        val arcInset: Float = 0.09f,
        val arcDp: Float = 1f,
        val dotX: Float = 0.72f,
        val dotY: Float = 0.8f,
        val dotDp: Float = 2.4f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
    ) : CapEffect

    /**
     * The face shaded from [top] at its top edge to [bottom] at its bottom edge (ARGB overlays, 0 for none):
     * a face that is lighter at the top, as the mockups' gradient caps are. On a key of the Large keys layout
     * (#387) the shade runs from the top over [largeSpan] times the face's height: its light reaches further down,
     * where a large key's letters reach (#669). 1 keeps it the face's height.
     */
    data class FaceShade(
        val top: Int,
        val bottom: Int,
        val largeSpan: Float = 1f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
    ) : CapEffect

    /**
     * A soft oval of light in [color] on the face, [widthDp] x [heightDp] with an edge [softDp] wide, its middle
     * [liftDp] above the face's bottom: a lamp under a clear cap shining through it (#479).
     *
     * With [middle] it is a shade instead, on the face's middle under the legend and kept to the face, drawn
     * over the film and the gloss: a dark [color] dims them where the legend lies, so it reads (#598).
     * Under a label of a width the key reports (the space bar's language name), a shade with [labelReach] reaches
     * that many times half the label's width either side of the middle, when that is wider: a long name lies on it
     * end to end. 0 keeps it [widthDp] wide.
     * Under a key's label as the key reports it drawn (its letters' box, from the face's middle: a large key's is
     * larger and lower, a capital lower still), a shade with [legendReach] reaches that many times the box's half
     * width and height, a pixel round it, either way of the box's middle, when the shade as sized does not: the
     * letters lie on its dark core end to end. 0 keeps it as sized. On a key of the Large keys layout (#387) it
     * reaches [largeReach] times instead, when that is set: a large key's wide letters (Ы, Л) reach further out to
     * the shade's soft edge than a small key's (#669).
     */
    data class Spot(
        val color: Int,
        val widthDp: Float = 12f,
        val heightDp: Float = 8f,
        val softDp: Float = 2f,
        val liftDp: Float = 4f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
        val middle: Boolean = false,
        val labelReach: Float = 0f,
        val legendReach: Float = 0f,
        val largeReach: Float = 0f,
    ) : CapEffect

    /**
     * Cloudy blotches of [ink] over the face (#484), up to [amount] (0..1) of it, [scaleDp] across with finer
     * ones in them, a part of the pattern of its own for every key: stone, marble.
     */
    data class Texture(
        val ink: Int,
        val scaleDp: Float = 6f,
        val amount: Float = 0.5f,
        override val roles: Set<KeyRole> = KeyRole.ALL,
    ) : CapEffect

    /**
     * The round typewriter cap (#522), on a round (typewriter) key in place of its own rim and wall: a [ring]
     * of metal round an inset top, a short [stem] (ARGB) under it and a soft shadow on the deck. The top is
     * the palette's face, blended down to [faceBottom] (0 for one color: glass), with a [grain] of that ink
     * over it (0 for none: paper), a soft [dome] of light (ARGB) on its upper part and an [innerLine] (ARGB)
     * round its edge. One-unit keys are round; a [plate] is a wide key's cap: the same ring and top, as tall
     * as [PLATE_SHARE] of the key, with rounded corners, or ends as round as a [pill]'s. See [TypeCapPainter].
     */
    data class TypeCap(
        val ring: RingMetal,
        val stem: Int,
        val plate: Boolean = false,
        val pill: Boolean = false,
        val faceBottom: Int = 0,
        val grain: Int = 0,
        val dome: Int = 0x37FFFFFF,
        val innerLine: Int = 0x6E000000,
        val shadow: Int = 0x96000000.toInt(),
        override val roles: Set<KeyRole> = KeyRole.ALL,
    ) : CapEffect {
        companion object {
            /** A plate's height as a share of its key's. */
            const val PLATE_SHARE = 0.6f
        }
    }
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

/**
 * A small mark drawn on a key. The later ones (#484): a pen's [SWASH] (one curve, as wide as the mark; the
 * right one of a pair turns the other way), a [RUNE] (a stave crossed once), a [TICK] (a short stroke
 * toward the corner it is in), a wax [SEAL] (a disc with an uneven edge), a [RING] and a [CRACK] in stone;
 * and a [THIN_RING] drawn with the marks' line, a bubble in a membrane (#483). For #612: a baroque [SCROLL]
 * (an S with a curl at each end, as wide as the mark; the right one of a pair mirrored) and a [RULE] (a hairline
 * as wide as the mark with a small diamond at its outer end).
 */
enum class MarkKind { STAR, PLANET, MOON, DOT, SPLATTER, CHEVRONS, CHEVRON, HEART, SPARKLE, PLUS, SWASH, RUNE, TICK, SEAL, RING, CRACK, THIN_RING, SCROLL, RULE }

/** Where marks go on the face. */
enum class MarkPlace {
    /** One mark in the bottom corner at the end of the line (bottom right). */
    BOTTOM_END,
    /** One mark near a corner the key's seed picks. */
    CORNER,
    /** Two to six marks of different sizes, each near a corner the seed picks: drops splashed on the key. */
    CORNERS,
    /** A pair, one near each end (a wide key's), the right one mirrored. */
    ENDS,
    /** A pair either side of the middle, as round a space bar's label. */
    FLANKS,
    /** Two pairs either side of the middle, the inner ones larger: a little constellation round a label. */
    FLANK_PAIRS,
    /** One mark in the top corner at the end of the line (top right). */
    TOP_END,
    /** One mark in the bottom corner at the start of the line (bottom left). */
    BOTTOM_START,
    /** Two pairs close round the middle, the outer ones larger: hearts round a space bar's label (#124). */
    FLANK_PAIRS_OUT,
    /** One mark in the middle of the face, under the legend, up to most of the face's height: a seal. */
    CENTER,
    /** One mark in each of the four corners, each turned toward its corner. */
    FOUR_CORNERS,
}

/**
 * A key by where it is: [row] counted from the top row of the page (0, the digit row on the letters
 * page), [col] counted from the row's first letter (Shift is not counted). A mockup's chosen keys keep
 * their place in every language.
 */
data class KeySpot(val row: Int, val col: Int)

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
     * kind, both picked by the key's seed, so a key keeps its marks while its neighbours differ. With [at],
     * only the keys there get one, of the kind given for each (the mockup's own picks), whatever the seed.
     */
    data class Marks(
        override val roles: Set<KeyRole>,
        val kinds: List<MarkKind>,
        val ink: Int,
        val sizeDp: Float,
        val place: MarkPlace,
        val chance: Float = 1f,
        val at: Map<KeySpot, MarkKind> = emptyMap(),
    ) : KeyDecor

    /**
     * A small word under the legend, [text] in the app's language (as a label key carries "SHIFT" under its
     * arrow), in [ink], its baseline [baseline] of the face's height up from the bottom and its letters
     * [size] of the face's height. The legend moves up by [lift] of the face's height to make room.
     */
    data class Caption(
        override val roles: Set<KeyRole>,
        @StringRes val text: Int,
        val ink: Int,
        val size: Float = 0.12f,
        val baseline: Float = 0.2f,
        val lift: Float = 0.05f,
    ) : KeyDecor

    /**
     * A bar of light across the face in [ink], [heightDp] tall and glowing [glowDp] round it, [inset] of the
     * face's width in from each end, its middle [y] of the face's height down: a light strip in the key.
     */
    data class LightBar(
        override val roles: Set<KeyRole>,
        val ink: Int,
        val y: Float = 0.78f,
        val inset: Float = 0.13f,
        val heightDp: Float = 2f,
        val glowDp: Float = 2.5f,
    ) : KeyDecor
}

/**
 * One key's look from a skin, as its keycap draws it: [outline], the [caps] effects and the [decor] for its
 * role, and its [seed] (which key it is: its seeded outline and marks follow it). [spot] is where it is (for
 * marks on chosen keys); [caption] the text of its [KeyDecor.Caption]; [sculpt] its row's cap (see [CapSculpt]);
 * [newYear] a New Year skin's pictures (#535) on a key of [role].
 */
class CapLook(
    val outline: KeyOutline,
    val caps: List<CapEffect>,
    val decor: List<KeyDecor>,
    val seed: Int,
    val spot: KeySpot? = null,
    val caption: String? = null,
    val sculpt: SculptRow? = null,
    val newYear: NewYearDecor? = null,
    val role: KeyRole = KeyRole.LETTER,
) {
    /** Whether the keycap draws its cap as a path (an outline other than the rounded rectangle, or a cap effect). */
    val pathCap: Boolean get() = outline != KeyOutline.ROUNDED || caps.isNotEmpty()

    inline fun <reified T : CapEffect> cap(): T? = caps.firstOrNull { it is T } as T?

    companion object {
        /**
         * The look of a key of [role] for [outline] and [effects]; null when it has nothing of its own, so
         * the keycap draws exactly as it did before skins. [plainCap] is false for round and soft keys, and
         * mechanical keys without a worn skin (#623): they keep their own outline and take no cap effects, only the decorations. [text] gives a
         * caption's words; [sculpt] is the key's row's sculpted cap (plain caps only). A [roundCap] (a typewriter
         * key) takes the cap effects it draws round its own cap: a [CapEffect.Halo] and a [CapEffect.Glint], and
         * a [CapEffect.TypeCap] it draws in place of it, unless [typeCap] is false (the user changed what the
         * typewriter cap does not follow, see KeyboardStyle.keycap). [outlines] gives some kinds of key their own
         * outline instead of [outline] (see [Skin.outlines]).
         * [capRole] is the key whose cap effects it takes: its own [role], or the Enter's for an accent Shift
         * or Delete under a skin (#623), which wears the skin's Enter cap with its own outline, decorations and
         * New Year picture.
         */
        fun of(
            outline: KeyOutline,
            effects: KeyEffects,
            role: KeyRole,
            seed: Int,
            plainCap: Boolean,
            spot: KeySpot? = null,
            text: ((Int) -> String)? = null,
            sculpt: SculptRow? = null,
            roundCap: Boolean = false,
            outlines: Map<KeyRole, KeyOutline> = emptyMap(),
            capRole: KeyRole = role,
            typeCap: Boolean = true,
        ): CapLook? {
            val o = if (plainCap) outlines[role] ?: outline.forRole(role) else KeyOutline.ROUNDED
            val caps = when {
                plainCap -> effects.capsFor(capRole)
                roundCap -> effects.capsFor(capRole).filter { it is CapEffect.Halo || it is CapEffect.Glint || (typeCap && it is CapEffect.TypeCap) }
                else -> emptyList()
            }
            val decor = effects.decorFor(role)
            val shaped = sculpt?.takeIf { plainCap }
            // A New Year skin's pictures (#535) lie on the plain cap only.
            val newYear = effects.newYear?.takeIf { plainCap }
            if (o == KeyOutline.ROUNDED && caps.isEmpty() && decor.isEmpty() && shaped == null && newYear == null) return null
            val caption = effects.captionFor(role)?.let { c -> text?.invoke(c.text) }
            return CapLook(o, caps, decor, seed, spot, caption, shaped, newYear, role)
        }
    }
}
