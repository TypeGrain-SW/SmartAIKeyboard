package com.github.dm17ryk.smartaikeyboard.sim

import kotlin.math.ln

/**
 * People of other kinds (#1132), made from the typist fitted to real typing by a few plain numbers. Only
 * [OWNER] is measured; [why] says where the numbers of the others come from. A number without a study behind
 * it is a round guess and called one.
 *
 * Speeds are against the fitted typist's: a letter every 0.33 s, about 36 words of five letters a minute, which is
 * also the mean of 37,000 people (36.2, Palin et al., "How do people type on mobile devices?", MobileHCI 2019).
 */
internal enum class TypistKind(
    val id: String,
    /** The spread of the touch around the place aimed at, against the fitted one. */
    val spread: Double = 1.0,
    /** The time between two presses, against the fitted one. */
    val time: Double = 1.0,
    /** How often a press is lost, doubled, swapped, joined by another key, or a space goes wrong, against the fitted one. */
    val slips: Double = 1.0,
    /** Fingers at work, each on its own side of the keyboard; a finger's move starts where that finger was. */
    val fingers: Int = 1,
    val why: String,
) {
    OWNER(FittedTypist.NAME, why = "measured: the logs"),
    EXACT(
        "exact", spread = 0.75, time = 0.95, slips = 0.5, fingers = 2,
        why = "two thumbs at 38 words a minute (Palin 2019); spread and slips are guesses",
    ),
    CARELESS(
        "careless", spread = 1.2, time = 0.72, slips = 1.5, fingers = 2,
        why = "two thumbs at 50 words a minute, wrong in 11 % against 7 to 8 % with one finger (Azenkot and Zhai, MobileHCI 2012); spread is a guess",
    ),
    OLDER(
        "older", spread = 1.4, time = 3.0, slips = 3.0,
        why = "slower, with more lost and wrong presses (Nicolau and Jorge, ASSETS 2012: 15 older people new to it, 4.7 words a minute); " +
            "milder than those beginners, all three numbers are guesses",
    ),
    ONE_FINGER(
        "onefinger", time = 1.4,
        why = "one index finger at 26 words a minute (Palin 2019); spread and slips as fitted",
    ),
    TABLET(
        "tablet", spread = 1.5, fingers = 2,
        why = "both hands, the touch half as loose again as on a phone: a guess, as in TabletKeysEvalTest",
    );

    /** The fitted [model] as this kind of person types. */
    fun of(model: TypistModel): TypistModel {
        if (this == OWNER) return model
        fun Offset.wider() = copy(sx = sx * spread, sy = sy * spread)
        fun Rate.more() = copy(rate = minOf(1.0, rate * slips))
        return model.copy(
            global = model.global.wider(),
            rows = model.rows.mapValues { it.value.wider() },
            groups = model.groups.mapValues { it.value.wider() },
            keys = model.keys.mapValues { it.value.wider() },
            interval = model.interval.mapValues { it.value.copy(mu = it.value.mu + ln(time)) },
            lost = model.lost.map { it.copy(p = minOf(1.0, it.p * slips)) },
            slips = model.slips.mapValues { it.value.more() },
            touchShape = model.touchShape?.wider(spread),
            letterForSpace = model.letterForSpace.more(),
            missedSpace = model.missedSpace.more(),
            spacePlaces = model.spacePlaces?.let { p ->
                p.copy(missedAfter = p.missedAfter.mapValues { it.value.more() }, extraAfter = p.extraAfter.mapValues { it.value.more() })
            },
        )
    }
}
