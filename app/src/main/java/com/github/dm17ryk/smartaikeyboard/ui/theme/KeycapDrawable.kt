package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RecordingCanvas
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.annotation.VisibleForTesting
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.ui.FaceArea
import com.github.dm17ryk.smartaikeyboard.ui.OutlineFace
import com.github.dm17ryk.smartaikeyboard.ui.RoundFace
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DecorPainter
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.GlintPainter
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Honeycomb
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.NewYearKeyPainter
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.NewYearLegends
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.NewYearOverlay
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.OutlineGeometry
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.OutlineShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.SculptRow
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.SkinCapPainter
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.TypeCapPainter
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.capsReachDp
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A keycap drawn in code: a shadow, the side (skirt) and the top surface shaded by [KeyShape.surface].
 * Pressing sinks the top surface into the skirt; releasing lets it spring back in
 * [KeyboardStyle.releaseMs]. Set the view's pressed state to drive it (the drawable is stateful).
 *
 * [onFaceMoved] reports how far the center of the top surface is from the center of the bounds,
 * so labels drawn by other views can sit on the surface and sink with it.
 */
class KeycapDrawable(
    private val palette: KeyPalette,
    private val shape: KeyShape,
    private val darkTheme: Boolean,
    private val density: Float,
    private val releaseMs: Long,
    /** Raise the key out of the deck with light and shadow instead of a side (see [KeyboardTheme.morph]). */
    private val morph: Boolean = false,
    /**
     * A real mechanical keycap seen a little from the front: a tapered body with shaded side walls,
     * a long keystroke and a small bounce when the switch springs back.
     */
    private val mechanical: Boolean = false,
    /** Rim and wall of a [KeyShape.rimmed] keycap (see [KeyboardStyle.metal]). */
    private val metal: Metal = Metal.CHROME,
    /**
     * Corner share of the shorter side; the user may set it (see [KeyboardStyle.cornerRatio]). On a
     * rimmed key, fully round (0.5) is a round cap and less is a rounded square in the same rim (#434).
     */
    private var cornerRatio: Float = shape.cornerRatio,
    /** Height of the side under the top surface, or a rimmed key's metal wall; the user may set it (see [KeyboardStyle.depthDp]). */
    private var depthDp: Float = shape.depthDp,
    /** How the rim and wall of a [KeyShape.rimmed] keycap are finished (#435, see [KeyboardStyle.rimFinish]). */
    private val finish: RimFinish = RimFinish.THEME,
    /**
     * A skin's look for this key (#494): its outline, cap effects and decorations. Null draws the keycap
     * exactly as before skins.
     */
    private val look: CapLook? = null,
) : Drawable() {

    /** Paints a rimmed key's metal; made only for those keys. */
    private val rimPainter: RimPainter? = if (shape.rimmed) RimPainter(metal, finish, density) else null

    /**
     * Draws a skin's cap as a path (an outline or cap effects, #494): on the plain keycap, and on the face of a
     * mechanical one, whose body then follows the skin's outline (#623).
     */
    private val skinCap: SkinCapPainter? =
        look?.takeIf { it.pathCap && !morph && !shape.rimmed }?.let { SkinCapPainter(it, density, palette.top) }

    /** Whether this key draws a skin's cap: its outline and cap effects (#494, #623). For tests. */
    @VisibleForTesting
    internal val drawsSkinCap: Boolean get() = skinCap != null

    /** The outline of a skin's cap, built per part (#494, #876); null without one. For tests. */
    @VisibleForTesting
    internal val capOutline: CapOutline? get() = skinCap?.outline

    /** A skin's outline other than the rounded rectangle, on this keycap; null keeps the rounded one. */
    private val outline: KeyOutline? = look?.outline?.takeIf { skinCap != null && it != KeyOutline.ROUNDED }

    /** A skin's decorations on the face (#494), kept inside its outline. */
    private val decor: DecorPainter? = look?.takeIf { it.decor.isNotEmpty() }
        ?.let { DecorPainter(it, outline ?: KeyOutline.ROUNDED, density) }

    /**
     * Half the width of the label drawn in the middle of the face, in px, as the key's view reports it (the space
     * bar's language name, #598); 0 when not reported. A skin's marks round the label keep clear of its ends, and
     * its shade under the label is as wide as it.
     */
    var legendHalfWidth: Float = 0f
        set(value) {
            if (value == field) return
            field = value
            decor?.labelHalf = value
            skinCap?.labelHalf = value
            invalidateSelf()
        }

    /**
     * Whether the key is one of the Large keys layout's (#387): a skin's washes may reach its larger letters
     * further ([SkinCapPainter.largeKey], #669).
     */
    var largeKey: Boolean = false
        set(value) {
            if (value == field) return
            field = value
            skinCap?.largeKey = value
            invalidateSelf()
        }

    /**
     * Whether the key is on a page of the Large keys layout (#387), large or not: a skin's shade under the legend is
     * centred on the label ([SkinCapPainter.shadeOnLegend], #768).
     */
    var onLargePage: Boolean = false
        set(value) {
            if (value == field) return
            field = value
            skinCap?.shadeOnLegend = value
            invalidateSelf()
        }

    /** Whether a skin's shade under the legend follows the label as drawn (#598): the key's view reports it ([setLegendInk]). */
    val followsLegend: Boolean get() = skinCap?.followsLegend == true

    /** Whether a letter with a tail sits a little higher on this face, its tail off the edge (#598). */
    val liftsTails: Boolean get() = skinCap?.liftsTails == true

    /** The label's box last reported ([setLegendInk]), a copy; null when the face does not follow the label. */
    @VisibleForTesting
    internal fun legendInk(): RectF? = skinCap?.legendInk?.let { RectF(it) }

    /**
     * The key's label as drawn, its letters' box in px from the middle of the resting face (y down), as the key's
     * view reports it (#598): a skin's shade under the legend reaches it ([followsLegend]).
     */
    fun setLegendInk(left: Float, top: Float, right: Float, bottom: Float) {
        val skin = skinCap ?: return
        val ink = skin.reportedInk
        if (ink.left == left && ink.top == top && ink.right == right && ink.bottom == bottom) return
        ink.set(left, top, right, bottom)
        skin.scaleLabel() // a mechanical key scales it when it draws ([drawScaledSkinFace])
        invalidateSelf()
    }

    /**
     * The box every form of the key's label takes (the letter and its capital), as [setLegendInk] takes one: a
     * skin's glint dot keeps clear of it on both, so Shift does not make it come and go (#669).
     */
    fun setLegendExtent(left: Float, top: Float, right: Float, bottom: Float) {
        val skin = skinCap ?: return
        val box = skin.reportedExtent
        if (box.left == left && box.top == top && box.right == right && box.bottom == bottom) return
        box.set(left, top, right, bottom)
        skin.scaleLabel()
        invalidateSelf()
    }

    /** A New Year skin's snow and picture on this key (#535): on the plain keycap and a mechanical one's face (#623). */
    private val newYear: NewYearKeyPainter? = look?.newYear?.takeIf { !morph && !shape.rimmed }
        ?.let { NewYearKeyPainter(it, look.role, outline ?: KeyOutline.ROUNDED, density) }

    /** What this key is for, when a New Year skin draws on it (#535, see [NewYearOverlay]); null otherwise. */
    val newYearRole: KeyRole? get() = if (newYear != null) look?.role else null

    /** The outline a New Year skin's pictures follow on this key (#535); null when it draws none here. */
    val newYearOutline: KeyOutline? get() = newYear?.outline

    /** The New Year snow on this key as last drawn (#535), in its bounds; null without snow. For tests. */
    @VisibleForTesting
    internal val newYearSnow: NewYearKeyPainter.SnowDrawn? get() = newYear?.snowDrawn

    /**
     * How far the face is below where it rests now, as the key goes down (0 when it is up): what a New Year
     * skin's badge on it sinks by (#535).
     */
    fun pressTravel(): Float = (faceOffset() ?: 0f) - restingFaceOffset()

    /**
     * Whether a New Year skin may draw its picture for this key's role here (#535): the keyboard turns it off on
     * the keys of a role that are not the one the picture is for (the language key is a MODE key, but no bell).
     */
    var newYearPicture: Boolean = true

    /** Whether a New Year skin's picture takes the place of this key's icon or text (#535): the keyboard hides them. */
    val showsPicture: Boolean get() = newYear?.pictured == true && newYearPicture

    /**
     * Writes where this key's legends are now, in its bounds (#535), into the [NewYearLegends] given: a New
     * Year skin's snow stays above its label and clear of its corner hint. Asked on every draw, after the
     * legends have followed the face ([onFaceMoved]); null for none.
     */
    var newYearLegends: ((NewYearLegends) -> Unit)? = null
    private val legendSpace = NewYearLegends()

    /** Which key this is for a New Year skin's snow (#535), from where it is: every key's drift its own. */
    var newYearSeed: (() -> Int)? = null

    /** A skin's light on the plate round a rimmed key (its [CapEffect.Halo], #494); 0 for none. */
    private val roundLight: Int = look?.takeIf { shape.rimmed }?.cap<CapEffect.Halo>()?.color ?: 0

    /** A skin's glints on a rimmed key's face (#494). */
    private val roundGlint: GlintPainter? = look?.takeIf { shape.rimmed }?.cap<CapEffect.Glint>()?.let { GlintPainter(it, density) }

    /** A skin's typewriter cap (#522), drawn on a rimmed key in place of its own rim and wall. */
    private val typeCap: TypeCapPainter? = look?.takeIf { shape.rimmed && !morph }?.cap<CapEffect.TypeCap>()
        ?.let { TypeCapPainter(it, palette, density, look?.seed ?: 0) }

    /** How many times this key built its skin's outline and decorations: once per size, never per frame. */
    @VisibleForTesting
    internal val skinBuilds: Int get() = (skinCap?.outline?.builds ?: 0) + (decor?.builds ?: 0)

    /** How many times this key built a gem skin's stone (#663): once per size and label, not per frame of a press. */
    @VisibleForTesting
    internal val gemBuilds: Int get() = skinCap?.gemBuilds ?: 0

    /**
     * Which key this is (its label or key code): a worn rim (#435) takes its patina from it, so a key keeps
     * its own marks on every redraw while its neighbours look different.
     */
    var wearSeed: Int
        get() = rimPainter?.seed ?: 0
        set(value) {
            val painter = rimPainter ?: return
            if (painter.seed == value) return
            painter.seed = value
            // Only a worn rim draws the seed; the other finishes look the same for every key.
            if (finish == RimFinish.WORN) invalidateSelf()
        }

    /**
     * Takes a new corner setting and 3D height (a slider moved, #434) and redraws in place, so a preview
     * follows the slider without new drawables.
     */
    fun setShapeSize(cornerRatio: Float, depthDp: Float) {
        if (this.cornerRatio == cornerRatio && this.depthDp == depthDp) return
        this.cornerRatio = cornerRatio
        this.depthDp = depthDp
        shading.reset()
        rimPainter?.reset()
        skinCap?.reset()
        forgetClips()
        reportFace()
        invalidateSelf()
    }

    /**
     * Where the key's corner hint lies on this key at rest, [w] x [h] px, as the key's view lays it out (#611):
     * a gem skin sets a plate under it and its sparkle clear of it. The plate is placed on the face, so it
     * sinks with the face as the hint does. On a mechanical key the hint lies on the smaller top, but the stone is
     * laid out on the flat key's face and scaled onto it (#623, [drawScaledSkinFace]): the hint's place is told
     * where that scaling comes from. Nothing to do on the other keys.
     */
    fun hintAt(w: Int, h: Int, left: Float, top: Float, right: Float, bottom: Float) {
        val painter = skinCap?.takeIf { it.takesHint } ?: return // no gems: nothing to place, so no face to find
        restingFaceIn(w, h, hintFace)
        val f = hintFace
        var sx = 1f
        var sy = 1f
        if (mechanical && !f.isEmpty) {
            val saved = android.graphics.Rect(bounds)
            bounds.set(0, 0, w, h)
            flatFaceAtRest(hintFlatFace)
            bounds.set(saved)
            sx = hintFlatFace.width() / f.width()
            sy = hintFlatFace.height() / f.height()
        }
        if (painter.hintAt((left - f.left) * sx, (top - f.top) * sy, (right - f.left) * sx, (bottom - f.top) * sy)) invalidateSelf()
    }

    private val hintFace = RectF()
    private val hintFlatFace = RectF()

    /** How far a gem skin's plate reaches past its corner hint's line, px (#611, [hintAt]); 0 with no plate. */
    val hintPlatePad: Float get() = skinCap?.hintPlatePad ?: 0f

    var onFaceMoved: ((dy: Float) -> Unit)? = null

    /** Light under the key (see [KeyLights]): ARGB whose alpha is the intensity; 0 is dark. */
    var light: Int = 0
        set(value) { if (field != value) { field = value; invalidatePress() } }

    /** Called when the key goes down (true) and comes back up (false), for the key lights. */
    var onLightPress: ((Boolean) -> Unit)? = null

    /**
     * Light reflected onto this key by its neighbours (#48): one ARGB color per side, in the order of
     * [Reflections.LEFT], TOP, RIGHT, BOTTOM; the alpha is how strong the wash is.
     */
    private val reflected = IntArray(4)
    private var reflectedAny = false

    /** Takes the four reflection colors at [offset] in [colors]; redraws only when they changed. */
    fun setReflection(colors: IntArray, offset: Int) {
        var changed = false
        var any = false
        for (s in 0..3) {
            val c = colors[offset + s]
            if (reflected[s] != c) { reflected[s] = c; changed = true }
            if (c ushr 24 != 0) any = true
        }
        reflectedAny = any
        if (changed) invalidateSelf()
    }

    fun clearReflection() {
        if (!reflectedAny) return
        reflected.fill(0)
        reflectedAny = false
        invalidateSelf()
    }

    /** Called when the key goes down (true) and comes back up (false), e.g. for key vibration. */
    var onPressChange: ((Boolean) -> Unit)? = null

    /** Color of a small indicator light in the top-right corner of the face (Shift, Caps Lock); null hides it. */
    var led: Int? = null
        set(value) { field = value; invalidateSelf() }

    /** 0 = resting, 1 = fully pressed. */
    private var press = 0f
    private var pressed = false
    private var animator: ValueAnimator? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lip = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    /** The face's shading from the shape, and the light washed over it (see KeycapFace.kt). */
    private val shading = FaceShading(shape, palette, density)
    private val ramps = FaceRamps()
    /** Fills or strokes the face as it is now: the rounded rectangle or a skin's outline. */
    private val facePart = FacePart { c, p -> part(c, CapOutline.FACE, face, typeCap?.faceRadius ?: radius(face), p) }
    private val rect = RectF()
    private val face = RectF()
    private val body = RectF()
    private val bodyPath = Path()
    private val wallShape = Path()
    /** A mechanical body round a skin's face (#623): where its walls show. */
    private val wallClip = Path()
    /** Where a mechanical key's contact shadow falls under a skin (#623): round its face, never under it. */
    private val shadowClip = Path()
    /** The box and face [shadowClip] and the body and face [wallClip] were made for; NaN until made. */
    private val shadowClipBox = RectF(Float.NaN, Float.NaN, Float.NaN, Float.NaN)
    private val shadowClipFace = RectF(Float.NaN, Float.NaN, Float.NaN, Float.NaN)
    private val wallClipBody = RectF(Float.NaN, Float.NaN, Float.NaN, Float.NaN)
    private val wallClipFace = RectF(Float.NaN, Float.NaN, Float.NaN, Float.NaN)

    /** Makes [shadowClip] and [wallClip] again on the next draw: a new corner or size changes the outlines in them. */
    private fun forgetClips() {
        shadowClipFace.set(Float.NaN, Float.NaN, Float.NaN, Float.NaN)
        wallClipFace.set(Float.NaN, Float.NaN, Float.NaN, Float.NaN)
    }

    /**
     * A skin's row profile (#494) for this key: its side, the room above its face and its lip, as shares of
     * the key's height. Only on the plain keycap (a mechanical body has its own walls, #623); null keeps the
     * shape's own depth and inset.
     */
    private val sculpt: SculptRow? = look?.sculpt?.takeIf { !morph && !shape.rimmed && !mechanical }

    /** The row profile the flat keycap would have (#494): where a mechanical one lays out its skin's face ([flatFaceAtRest]). */
    private val flatSculpt: SculptRow? = look?.sculpt?.takeIf { !morph && !shape.rimmed }

    /** A mechanical keycap's skin face as the flat key lays it out, its own top, and the scale from one to the other (#623). */
    private val skinFace = RectF()
    private val topFace = RectF()
    private val toTop = Matrix()

    private val depth get() = sculpt?.let { it.lip * capBox().height() } ?: (depthDp * density)
    private val inset get() = sculpt?.let { it.side * capBox().height() } ?: (shape.insetDp * density)
    /** The room between the top of the key and its face at rest. */
    private val topInset get() = sculpt?.let { it.top * capBox().height() } ?: (inset * 0.5f)

    private val capRect = android.graphics.Rect()
    private var blockReach: android.graphics.Rect? = null

    /** Narrow the seams without changing the cell. Only fitted stones meet at a hairline joint. */
    internal fun fitBlock(left: Int, top: Int, right: Int, bottom: Int) {
        if (skinCap == null) return
        val fitted = outline == KeyOutline.FITTED
        val limit = (2f * density).roundToInt()
        val joint = if (fitted) 1 else (density * 1.4f).roundToInt()
        fun reach(gap: Int) = (min(gap, limit) - joint).coerceAtLeast(0)
        blockReach = android.graphics.Rect(reach(left), blockReachPx(top, fitted, density), reach(right), blockReachPx(bottom, fitted, density))
    }

    /**
     * A honeycomb's interlock for this key (#482, see [Honeycomb]): its cap draws staggered and reaching past
     * its cell into the gaps between the rows; null keeps it in its cell. Only the drawing moves.
     */
    var interlock: Honeycomb.Interlock? = null
        set(value) {
            if (field == value) return
            field = value
            onBoundsChange(bounds)
            invalidateSelf()
        }

    /** Called with how far the center of the face is across from the center of the bounds (a honeycomb's stagger). */
    var onFaceShifted: ((dx: Float) -> Unit)? = null

    private val reachPx = FloatArray(4)

    /**
     * The plain cap's box: the bounds, less the room a skin's halo glows in round the key (#494), moved and
     * stretched by a honeycomb's [interlock] (#482).
     */
    private fun capBox(): android.graphics.Rect {
        capRect.set(bounds)
        val halo = skinCap?.haloPx ?: 0
        if (halo > 0) capRect.inset(halo, halo)
        blockReach?.let { capRect.set(bounds.left - it.left, bounds.top - it.top, bounds.right + it.right, bounds.bottom + it.bottom) }
        val lock = interlock
        if (lock != null && skinCap != null && !capRect.isEmpty) {
            Honeycomb.reach(lock, capRect.width().toFloat(), capRect.height().toFloat(), reachPx)
            capRect.set(
                capRect.left + reachPx[0].roundToInt(), capRect.top - reachPx[1].roundToInt(),
                capRect.right + reachPx[2].roundToInt(), capRect.bottom + reachPx[3].roundToInt(),
            )
        }
        return capRect
    }

    /**
     * How far a honeycomb's [interlock] moves the center of the face at rest (#482), across and down, written
     * to [out]; both 0 without one.
     */
    fun interlockShift(out: FloatArray) {
        out[0] = 0f
        out[1] = 0f
        if (interlock == null || skinCap == null || bounds.isEmpty) return
        capBox()
        out[0] = (reachPx[0] + reachPx[2]) / 2f
        out[1] = (reachPx[3] - reachPx[1]) / 2f
    }

    private val shiftOut = FloatArray(2)
    private val shadow get() = if (depthDp > 0f || sculpt != null) SHADOW_DP * density else 0f
    /** The plain keycap's shadow on the deck; under a mechanical one's clear skin face too (#623). */
    private val plainShadow get() = if (darkTheme) 0x66000000 else 0x33000000
    /** The plain keycap's lit edge round its face; a mechanical one's skin face keeps it too (#623). */
    private val plainLip get() = if (darkTheme) 0x1AFFFFFF else 0x80FFFFFF.toInt()

    /**
     * Whether a label view on this key must be moved to sit on its face (a skin's sculpted row, #494) or
     * above its caption; see [legendOffset].
     */
    val movesLegend: Boolean get() = sculpt != null || (decor?.lift ?: 0f) != 0f

    /**
     * Where a function key's legend belongs at rest, from the center of the bounds: on the face, lifted
     * over a skin's caption (#494).
     */
    fun legendOffset(): Float {
        val dy = restingFaceOffset()
        val lift = decor?.lift ?: 0f
        if (lift == 0f) return dy
        restingFace(liftFace, keepToCurve = false)
        return dy - lift * liftFace.height()
    }

    private val liftFace = RectF()

    /**
     * Whether this key's outline takes its wide form ([OutlineGeometry.wide], #876): chosen once, from the flat face at
     * rest ([flatFaceAtRest]), for the shadow, the body and its walls, the face and the legends' box alike, and given
     * to the skin's [CapOutline]. A mechanical key lays its skin's flat face onto its top, so that face's form is the one
     * the key shows. Null without a skin's outline.
     */
    private fun keyWide(): Boolean? {
        val skin = skinCap ?: return null
        flatFaceAtRest(formBox)
        skin.outline.formFrom(formBox.width(), formBox.height())
        return outline?.let { OutlineGeometry.wide(it, formBox.width(), formBox.height()) }
    }

    private val formBox = RectF()

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        keyWide()
        if (morph) { drawMorph(canvas); return }
        if (shape.rimmed) { drawTypewriter(canvas); return }
        if (mechanical) { drawMechanical(canvas); return }
        val b = capBox()
        val shift = depth * PRESS_TRAVEL * press
        val skirtBottom = b.bottom - shadow

        val skin = skinCap
        if (drawFromPictures(canvas, b)) return
        if (skin != null) {
            // A light under the whole key, round its outline (#494).
            rect.set(b.left.toFloat(), b.top + shift, b.right.toFloat(), skirtBottom)
            skin.drawBehind(canvas, skin.outline.at(CapOutline.SIDE, rect, cornerRatio))
        }
        if (shadow > 0f) {
            rect.set(b.left + density, b.top + shift + shadow, b.right - density, b.bottom.toFloat())
            fill.shader = null
            fill.color = faded(plainShadow)
            part(canvas, CapOutline.SHADOW, rect, radius(rect), fill)
        }
        if (depth > 0f) {
            rect.set(b.left.toFloat(), b.top + shift, b.right.toFloat(), skirtBottom)
            fill.color = faded(palette.side)
            part(canvas, CapOutline.SIDE, rect, radius(rect), fill)
            // The front of the skirt, under the face, catches light from the row below.
            val front = tint(reflected[Reflections.BOTTOM], WALL_SHARE)
            if (front != 0) { fill.color = front; part(canvas, CapOutline.SIDE, rect, radius(rect), fill) }
        }

        face.set(b.left + inset, b.top + shift + topInset, b.right - inset, skirtBottom - (depth - shift))
        drawCapFace(canvas, press, plainLip)
    }

    /**
     * The top of the cap in [face], pressed [p] of the way: its fill, the shape's shading, a skin's cap
     * effects and decorations (#494), the neighbours' light, a lit edge in [lipColor] (unless the skin draws
     * its own), a New Year skin's snow and picture (#535), the key light and the LED. The plain keycap and the
     * top of a mechanical one draw their face here; a skin's face on a mechanical one is [drawScaledSkinFace].
     */
    private fun drawCapFace(canvas: Canvas, p: Float, lipColor: Int) {
        drawCapPicture(canvas, p, lipColor, legendsOn = null)
        drawCapLights(canvas)
    }

    /**
     * The cap's own drawing in [face] (see [drawCapFace]): its fill, shading, a skin's effects and plate, the
     * neighbours' light, the lit edge and a New Year skin's snow and picture. The legends the snow keeps under
     * are on [legendsOn] when the face is drawn scaled onto it (#623), else on the face.
     */
    private fun drawCapPicture(canvas: Canvas, p: Float, lipColor: Int, legendsOn: RectF?) {
        val r = radius(face)
        val skin = skinCap
        skin?.drawUnder(canvas, skin.outline.at(CapOutline.FACE, face, cornerRatio))
        fill.color = faceColor(p)
        part(canvas, CapOutline.FACE, face, r, fill)
        drawFaceBelow(canvas, p)
        drawFaceAbove(canvas, lipColor)
        // The legends sink with the face: the snow keeps above where the highest one is now.
        newYear?.let { ny ->
            legendSpace.clear()
            newYearLegends?.invoke(legendSpace)
            val legends = if (legendsOn == null) legendSpace else onFace(legendSpace, legendsOn)
            ny.draw(canvas, face, cornerRatio, legends, newYearSeed?.invoke() ?: 0, showsPicture)
        }
    }

    /** The shape's shading and a skin's effects on the face, which may follow the press ([p] of the way). */
    private fun drawFaceBelow(canvas: Canvas, p: Float) {
        drawSurface(canvas, radius(face))
        skinCap?.let { it.drawFace(canvas, it.outline.at(CapOutline.FACE, face, cornerRatio), face, p, palette.side) }
    }

    /** What lies over them, whatever the press: the plate, the neighbours' light, the lit edge, a skin's lights and lines. */
    private fun drawFaceAbove(canvas: Canvas, lipColor: Int) {
        val r = radius(face)
        val skin = skinCap
        decor?.draw(canvas, face, r)
        drawReflections(canvas, r)

        if (skin?.ownEdge != true) {
            lip.strokeWidth = density
            lip.color = lipColor
            part(canvas, CapOutline.FACE, face, r, lip)
        }
        skin?.drawOver(canvas, skin.outline.at(CapOutline.FACE, face, cornerRatio), face)
    }

    /**
     * Draws the plain cap in [b] while it goes down or up, from pictures of what stays as it is ([KeyPictures]), and only
     * the color the press changes anew; false when it is not such a frame. At rest and held the cap is always drawn
     * itself, so what stands on the screen does not go through a picture.
     */
    private fun drawFromPictures(canvas: Canvas, b: android.graphics.Rect): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || canvas !is RecordingCanvas || !takesPictures()) return false
        val skin = skinCap ?: return false
        val moving = animator?.isRunning == true
        if (!moving) {
            if (pressed) pictures?.hold(canvas)
            picturesShown = false
            return false
        }
        val p = pictures ?: KeyPictures(picturesReach(skin)).also { pictures = it }
        drawInParts(canvas, skin, b) { part, draw -> p.lay(canvas, part, b, draw) }
        picturesShown = true
        return true
    }

    private fun takesPictures() = hasPictures && depth <= 0f && shadow <= 0f

    /** The cap in [b] as it is now: [lay] draws each part that stays as it is, between them goes what the press changes. */
    private inline fun drawInParts(canvas: Canvas, skin: SkinCapPainter, b: android.graphics.Rect, lay: (Int, (Canvas) -> Unit) -> Unit) {
        rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        face.set(b.left + inset, b.top + topInset, b.right - inset, b.bottom.toFloat())
        if (skin.drawsUnder) lay(KeyPictures.UNDER) { c ->
            skin.drawBehind(c, skin.outline.at(CapOutline.SIDE, rect, cornerRatio))
            skin.drawUnder(c, skin.outline.at(CapOutline.FACE, face, cornerRatio))
        }
        fill.shader = null
        fill.color = faceColor(press)
        part(canvas, CapOutline.FACE, face, radius(face), fill)
        val dark = skin.followsPress == SkinCapPainter.Press.DARK
        lay(KeyPictures.OVER) { c -> drawFaceBelow(c, 0f); if (!dark) drawFaceAbove(c, plainLip) }
        if (dark) {
            skin.drawPressed(canvas, skin.outline.at(CapOutline.FACE, face, cornerRatio), face, press)
            lay(KeyPictures.TOP) { c -> drawFaceAbove(c, plainLip) }
        }
        drawCapLights(canvas)
    }

    /** Draws the cap in its parts straight on [canvas], for a test: the same as [draw]. False when it has no pictures. */
    @VisibleForTesting
    internal fun drawInParts(canvas: Canvas): Boolean {
        val skin = skinCap ?: return false
        if (!takesPictures()) return false
        keyWide()
        drawInParts(canvas, skin, capBox()) { _, draw -> draw(canvas) }
        return true
    }

    /** Whether this cap's effects are worth pictures and can be taken apart from its press. */
    private val hasPictures: Boolean =
        skinCap != null && newYear == null && !morph && !shape.rimmed && !mechanical && skinCap.followsPress != SkinCapPainter.Press.OWN

    private var pictures: KeyPictures? = null

    /** How far a picture reaches past the cap's box: the glow and the halo round it, and their soft edge. */
    private fun picturesReach(skin: SkinCapPainter): Int =
        skin.haloPx + ceil(capsReachDp(look?.caps.orEmpty()) * density).toInt() + PICTURE_MARGIN_PX

    /** Whether the screen shows the key from its pictures, for a test: never at rest nor held. */
    @VisibleForTesting
    internal var picturesShown = false
        private set

    /** Whether the key asks to be drawn because of its press or its light alone, which its pictures do not hold. */
    private var onlyPress = false

    override fun invalidateSelf() {
        if (!onlyPress && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) pictures?.forget()
        super.invalidateSelf()
    }

    private fun invalidatePress() {
        onlyPress = true
        try { invalidateSelf() } finally { onlyPress = false }
    }

    /** The cap's own color, pressed [p] of the way. */
    private fun faceColor(p: Float): Int = faded(ColorUtils.blendARGB(palette.top, palette.side, PRESS_DARKEN * p))

    /**
     * Whether the key pressed [a] and [b] of the way is the same picture, to the pixel (#1143). A keycap without a side
     * ([KeyShape.FLAT], most skins) does not move, it only gets a little darker, in a few steps: between them every
     * frame of the press would draw all of a skin's effects again for nothing.
     */
    private fun pressedAlike(a: Float, b: Float): Boolean {
        if (a == b) return true
        if (morph || shape.rimmed || mechanical || depth > 0f) return false
        return faceColor(a) == faceColor(b) && skinCap?.pressedAlike(a, b) != false
    }

    /** [on]'s legends, on the top [top], moved to where they are on the [face] laid out for it ([drawScaledSkinFace]). */
    private fun onFace(on: NewYearLegends, top: RectF): NewYearLegends {
        val sx = face.width() / top.width()
        val sy = face.height() / top.height()
        fun x(v: Float) = face.left + (v - top.left) * sx
        fun y(v: Float) = face.top + (v - top.top) * sy
        faceLegends.clear()
        faceLegends.takeTop(y(on.top))
        faceLegends.takeHint(x(on.hintLeft), y(on.hintTop), x(on.hintRight))
        return faceLegends
    }

    private val faceLegends = NewYearLegends()

    /** Over the cap in [face], where its legends are: the key light and the LED. */
    private fun drawCapLights(canvas: Canvas) {
        val r = radius(face)
        drawLight(canvas, r)
        drawLed(canvas)
    }

    /** [color] as a skin's clear cap draws it (#494); as it is otherwise. */
    private fun faded(color: Int): Int = skinCap?.faded(color) ?: color

    /**
     * Fills or strokes part [slot] of the cap in [r]: the rounded rectangle with corners [rad] as always, or a
     * skin's outline (#494).
     */
    private fun part(canvas: Canvas, slot: Int, r: RectF, rad: Float, paint: Paint) {
        val skin = skinCap
        if (skin == null) canvas.drawRoundRect(r, rad, rad, paint) else canvas.drawPath(skin.outline.at(slot, r, cornerRatio), paint)
    }

    /**
     * The top surface of the key at rest, in the drawable's bounds: where legends and corner hints
     * belong so they never stick out over the edge of the keycap.
     */
    fun restingFace(out: RectF, keepToCurve: Boolean = true) {
        val saved = press
        press = 0f
        if (morph) {
            val b = bounds
            val m = MORPH_MARGIN_DP * density
            face.set(b.left + m, b.top + m, b.right - m, b.bottom - m) // as drawMorph draws it
        } else if (shape.rimmed) {
            typewriterGeometry()
        } else if (mechanical) {
            mechanicalGeometry()
        } else {
            val b = capBox()
            face.set(b.left + inset, b.top + topInset, b.right - inset, b.bottom - shadow - depth)
        }
        out.set(face)
        val o = outline
        if (keepToCurve && o != null) {
            // A skin's outline (#494): the box inside it, where a legend and a corner symbol stay on the key.
            val wide = keyWide() ?: OutlineGeometry.wide(o, face.width(), face.height())
            OutlineGeometry.innerBox(o, face.left, face.top, face.right, face.bottom, innerBox, look?.seed ?: 0, wide)
            out.set(innerBox[0], innerBox[1], innerBox[2], innerBox[3])
        } else if (keepToCurve) {
            // Rounded corners: keep to the rectangle whose corners touch the curve (the point at 45 degrees),
            // so a corner hint stays on the key. On a pill or round key the rectangle's own corner is outside it.
            val r = typeCap?.faceRadius ?: if (shape.rimmed) face.height() / 2f * roundness() else radius(face)
            val k = r * (1f - SQRT_HALF)
            out.inset(k, k)
        }
        press = saved
    }

    private val innerBox = FloatArray(4)
    private val cap = RectF()
    /** Where the metal wall of a rimmed key meets the plate. */
    private var foot = 0f
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var haloRgb = -1

    /**
     * How round a rimmed key's cap is, 0 (square) to 1 (round, or a pill on a wide key): the corner
     * setting over fully round (#434). Exactly 1 at the shapes' own 0.5, so they draw as they always did.
     */
    private fun roundness() = (cornerRatio / FULL_ROUND).coerceIn(0f, 1f)

    /** The corner radius of a rimmed key's cap, wall and shadow. */
    private fun capRadius() = cap.height() / 2f * roundness()

    /**
     * The metal wall of a rimmed key: the 3D height (#434), or, as realistic mechanical keycaps, a taller
     * stem like a real typewriter key's; either way kept to a share of the key's height.
     */
    private val rimWall: Float
        get() = min(if (mechanical) max(depthDp, MIN_WALL_DP) * density * WALL_SCALE else depth, bounds.height() * MAX_WALL_SHARE)

    /** Lays out [cap] (the outside of the rim), [face] (the top inside the rim) and [foot] for the current press. */
    private fun typewriterGeometry() {
        val b = bounds
        typeCap?.let { foot = it.layout(b, press, cap, face); return }
        val m = TYPE_MARGIN_DP * density
        val width = b.width() - 2 * m
        val wall = rimWall
        // Round on keys taller than wide; wide keys keep the full height and become pills.
        val d = min(width, b.height() - 2 * m - wall - SHADOW_DP * density).coerceAtLeast(density)
        val top = b.exactCenterY() - (d + wall) / 2f
        val sink = wall * TYPE_TRAVEL * press.coerceAtLeast(-0.3f)
        cap.set(b.exactCenterX() - width / 2f, top + sink, b.exactCenterX() + width / 2f, top + sink + d)
        foot = top + d + wall
        // At most 30% of the cap, so a very small key (e.g. while the keyboard collapses) keeps a face.
        val rim = min(max(RIM_MIN_DP * density, d * RIM_SHARE), d * 0.3f)
        face.set(cap)
        face.inset(rim, rim)
    }

    /**
     * A typewriter key: the key light glowing on the plate around the foot, a shadow, the metal wall,
     * the metal rim and the face inside it.
     */
    private fun drawTypewriter(canvas: Canvas) {
        typewriterGeometry()
        typeCap?.let { drawTypeCap(canvas, it); return }
        val painter = rimPainter ?: return
        val p = press.coerceIn(0f, 1f)
        // The glow keeps to the key's size; only the metal takes the corner setting (#434).
        val half = cap.height() / 2f
        val r = capRadius()
        drawHalo(canvas, half)

        fill.shader = null
        fill.color = ColorUtils.setAlphaComponent(0xFF000000.toInt(), ((if (darkTheme) 0x88 else 0x44) * (1f - p * 0.4f)).toInt())
        // The shadow and the wall start at the cap's top, so they are at least as tall as the cap and
        // their bottom corners are the same curve as the cap's (a shorter rect would get its radii scaled down).
        rect.set(cap.left + density, cap.top, cap.right - density, foot + SHADOW_DP * density)
        canvas.drawRoundRect(rect, r, r, fill)

        // The wall, then the rim, in the chosen metal and finish (#435).
        rect.set(cap.left, cap.top, cap.right, foot)
        painter.drawWall(canvas, rect, r)
        painter.drawRim(canvas, cap, r, half)

        val fr = radius(face)
        fill.color = palette.rimmedFace(PRESS_DARKEN * p)
        canvas.drawRoundRect(face, fr, fr, fill)
        drawSurface(canvas, fr)
        decor?.draw(canvas, face, fr)
        if (shape.surface == Surface.GLASS && !palette.glass) drawGlass(canvas)
        roundGlint?.draw(canvas, face)
        drawReflections(canvas, fr)
        lip.strokeWidth = density
        lip.color = ColorUtils.setAlphaComponent(painter.dark, 0x99)
        canvas.drawRoundRect(face, fr, fr, lip)
        drawLight(canvas, fr)
        drawLed(canvas)
    }

    /**
     * A skin's typewriter cap (#522): the key light on the plate round it, the cap [painter] lays out and paints
     * (shadow, stem, ring and top), then what every face carries.
     */
    private fun drawTypeCap(canvas: Canvas, painter: TypeCapPainter) {
        drawHalo(canvas, cap.height() / 2f)
        painter.draw(canvas, cap, face, foot, press.coerceIn(0f, 1f))
        val fr = painter.faceRadius
        decor?.draw(canvas, face, fr)
        roundGlint?.draw(canvas, face)
        drawReflections(canvas, fr)
        drawLight(canvas, fr)
        drawLed(canvas)
    }

    /** The key light (or, while it is dark, a skin's light, #494) spilling onto the plate around the foot of a rimmed key. */
    private fun drawHalo(canvas: Canvas, r: Float) {
        val glow = if (light ushr 24 != 0) light else roundLight
        val a = glow ushr 24
        if (a == 0) return
        val rgb = glow and 0x00FFFFFF
        if (rgb != haloRgb) {
            // A unit circle at full strength, built once per colour; the paint's alpha carries the intensity
            // and the canvas scales it to the key on each draw.
            haloRgb = rgb
            haloPaint.shader = RadialGradient(0f, 0f, 1f,
                intArrayOf(rgb or (0xCC shl 24), rgb or (0x59 shl 24), rgb),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        }
        haloPaint.alpha = a
        val b = bounds
        val cx = cap.centerX()
        val cy = (cap.centerY() + foot) / 2f
        // A glow stretched to the key's width (pills get an oval one), kept inside the key's own cell:
        // past it, the keyboard would cut the glow off in a straight line.
        val rx = min(cap.width() / 2f + r * (HALO_REACH - 1f), min(cx - b.left, b.right - cx))
        val ry = min(r * HALO_REACH, min(cy - b.top, b.bottom - cy))
        if (rx <= 0f || ry <= 0f) return
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(rx, ry)
        canvas.drawCircle(0f, 0f, 1f, haloPaint)
        canvas.restore()
    }

    /** A reflection on a glass dome: a soft bright crescent across the upper part of the face. */
    private fun drawGlass(canvas: Canvas) {
        val w = face.width(); val h = face.height()
        rect.set(face.left + w * 0.16f, face.top + h * 0.07f, face.right - w * 0.16f, face.top + h * 0.45f)
        fill.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, 0x99FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawOval(rect, fill)
        fill.shader = null
    }

    /** Wall height of a mechanical keycap: taller than the flat style so the body reads as 3D. */
    private val wall get() = max(depthDp, MIN_WALL_DP) * density * WALL_SCALE

    /**
     * Lays out [body] (the keycap's footprint) and [face] (its top) for the current press, in the cap's box
     * (the bounds, or less a skin's halo and moved by a honeycomb's interlock, #623).
     */
    private fun mechanicalGeometry() {
        val b = capBox()
        // A deep wall on a small key (narrow keys, short rows, #138) must leave the top some room: the
        // wall is at most a share of the key's height and each side at most a share of its width.
        val w = min(wall, b.height() * MAX_WALL_SHARE)
        val shift = w * MECH_TRAVEL * press.coerceAtLeast(-0.3f)
        body.set(b.left + density, b.top + density + shift * 0.35f, b.right - density, b.bottom - SHADOW_DP * density)
        val side = min(w * 0.42f + inset * 0.5f, body.width() * MAX_SIDE_SHARE)
        val top = body.top + w * 0.2f + shift * 0.65f
        val bottom = body.bottom - w + shift * 0.65f
        face.set(body.left + side, top, body.right - side, bottom)
        restTopHeight = (body.bottom - w) - (b.top + density + w * 0.2f)
    }

    /** The height of a mechanical key's top at rest ([mechanicalGeometry]): a press makes it shorter (#663). */
    private var restTopHeight = 0f

    /**
     * A mechanical keycap: its contact shadow, the body with four walls lit from above and a little to the
     * left, and its face on top. Under a skin (#623) the shadow and body take the skin's outline (a circle,
     * a pill, a crystal's octagon) and the walls its side colour, and the face is the skin's own cap with all
     * its effects: the mechanical keycap only adds the 3D body and the long press.
     */
    private fun drawMechanical(canvas: Canvas) {
        val b = capBox()
        mechanicalGeometry()
        val p = press.coerceIn(0f, 1f)
        val rest = 1f - p * 0.6f
        val skin = skinCap

        // Contact shadow on the plate: wide when the key is up, tight when it bottoms out. Under a skin's clear
        // face (Aqua gel's) the flat key shows the deck, so the shadow stays round the face, not under it (#623).
        fill.shader = null
        canvas.save()
        if (skin != null) canvas.clipPath(shadowClipFor(skin, b))
        val shadowAlpha = ((if (darkTheme) 0x90 else 0x48) * rest).toInt()
        for (i in 2 downTo 0) {
            val spread = i * density * rest
            rect.set(body.left - spread, body.top + wall * 0.4f, body.right + spread, b.bottom + spread * 0.3f)
            fill.color = faded(ColorUtils.setAlphaComponent(0xFF000000.toInt(), shadowAlpha / (i + 1)))
            part(canvas, CapOutline.SHADOW, rect, radius(rect), fill)
        }
        canvas.restore()
        // A skin's face with a 3D height has the flat key's own shadow under it, as on the flat key.
        if (skin != null && depth > 0f) {
            fill.color = faded(plainShadow)
            canvas.drawPath(skin.outline.at(CapOutline.FACE, face, cornerRatio), fill)
        }

        // Body: the walls, each lit as if from above and slightly to the left.
        val outlined = skin?.outline?.at(CapOutline.SIDE, body, cornerRatio)
        if (skin != null && outlined != null) skin.drawBehind(canvas, outlined)
        bodyPath.reset()
        if (outlined != null) bodyPath.set(outlined) else radius(body).let { br -> bodyPath.addRoundRect(body, br, br, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(bodyPath)
        // Under a skin's face the body shows what the flat key shows through a clear cap (#623): its side
        // when it has a 3D height, else the deck; never the walls' seams.
        val walls = skin?.let { wallClipFor(it) }
        if (walls != null && depth <= 0f) canvas.clipPath(walls)
        fill.color = faded(palette.side)
        canvas.drawRect(body, fill)
        if (walls != null) canvas.clipPath(walls)
        // Under a skin's outline each wall also reaches under the face to its middle, so the corners of the
        // face's box outside its outline (a round face's) show the wall, not the body's flat colour.
        val cx = if (skin != null) face.centerX() else Float.NaN
        val cy = face.centerY()
        // A neighbour's light falls on the wall facing it, the wall nearest to it.
        wallPath(body.left, body.top, face.left, face.top, face.left, face.bottom, body.left, body.bottom, cx, cy)
        fill.color = faded(ThemeColors.lighten(palette.side, 0.10f)); canvas.drawPath(wallShape, fill)
        tintWall(canvas, Reflections.LEFT)
        wallPath(body.right, body.top, face.right, face.top, face.right, face.bottom, body.right, body.bottom, cx, cy)
        fill.color = faded(ThemeColors.darken(palette.side, 0.10f)); canvas.drawPath(wallShape, fill)
        tintWall(canvas, Reflections.RIGHT)
        wallPath(body.left, body.bottom, face.left, face.bottom, face.right, face.bottom, body.right, body.bottom, cx, cy)
        fill.color = faded(ThemeColors.darken(palette.side, 0.22f)); canvas.drawPath(wallShape, fill)
        tintWall(canvas, Reflections.BOTTOM)
        wallPath(body.left, body.top, face.left, face.top, face.right, face.top, body.right, body.top, cx, cy)
        fill.color = faded(ThemeColors.lighten(palette.side, 0.18f)); canvas.drawPath(wallShape, fill)
        tintWall(canvas, Reflections.TOP)
        canvas.restore()

        // Top face: its dish and gloss, a lit edge, the light and the LED; or the skin's own cap, scaled onto it.
        if (skin != null) drawScaledSkinFace(canvas, p) else drawCapFace(canvas, p, if (darkTheme) 0x22FFFFFF else 0x99FFFFFF.toInt())
    }

    /**
     * A worn skin's face on a mechanical keycap's smaller top (#623): the flat key's whole face, with its picture,
     * texture, rim, gradients, plate and lit edge, drawn as the flat key lays it out ([flatFaceAtRest]) and
     * scaled into the top [face], so nothing of it is cut off or drawn anew at another size. Its outline (a
     * circle, a hexagon, a gem's octagon) is scaled with it, as the walls round it take it ([wallClipFor]); so is
     * a New Year skin's picture and snow, kept above the legends where they are on the top. The key light and the
     * LED keep to the top itself.
     *
     * The scale fills the top on each axis on its own ([Matrix.ScaleToFit.FILL]): the top is a little squarer than
     * the flat face, so one scale for both axes would leave a strip of the top bare or cut the face off. A round
     * picture on a wide key (a radial sunburst on the space bar) stretches by the difference, about 13%.
     */
    private fun drawScaledSkinFace(canvas: Canvas, p: Float) {
        flatFaceAtRest(skinFace)
        topFace.set(face)
        toTop.setRectToRect(skinFace, topFace, Matrix.ScaleToFit.FILL)
        face.set(skinFace)
        // The key's view reports its label on the top it is drawn on: here it is told on the face laid out for it (#598),
        // and on the top at rest for what is built round it, which then stays as the key goes down (#663).
        val sx = skinFace.width() / topFace.width()
        val restY = if (restTopHeight > 0f) skinFace.height() / restTopHeight else skinFace.height() / topFace.height()
        skinCap?.scaleLabel(sx, skinFace.height() / topFace.height(), restY)
        decor?.labelHalf = legendHalfWidth * sx
        canvas.save()
        canvas.concat(toTop)
        drawCapPicture(canvas, p, plainLip, legendsOn = topFace)
        canvas.restore()
        face.set(topFace)
        drawCapLights(canvas)
    }

    /**
     * Where the flat keycap of this skin has its face at rest (#623): the cap's box less its inset, and its
     * sculpted row's room above the face and lip (#494) or the shape's height. A mechanical keycap lays its
     * skin's face out here, then scales it onto its own top ([drawScaledSkinFace]).
     */
    private fun flatFaceAtRest(out: RectF) {
        val b = capBox()
        val h = b.height().toFloat()
        val s = flatSculpt
        val inset = s?.let { it.side * h } ?: (shape.insetDp * density)
        val depth = s?.let { it.lip * h } ?: (depthDp * density)
        val top = s?.let { it.top * h } ?: (inset * 0.5f)
        val shadow = if (depthDp > 0f || s != null) SHADOW_DP * density else 0f
        out.set(b.left + inset, b.top + top, b.right - inset, b.bottom - shadow - depth)
    }

    /**
     * Where a skinned mechanical key's contact shadow may fall (#623): round the cap's box [box] ([SHADOW_ROOM_DP]
     * wider, so a honeycomb's staggered key keeps its whole shadow), less the skin's face. Made again only when
     * the box or the face moves: a redraw of a key at rest (a press light, a neighbour's reflection) reuses it.
     */
    private fun shadowClipFor(skin: SkinCapPainter, box: android.graphics.Rect): Path {
        val room = SHADOW_ROOM_DP * density
        rect.set(box)
        rect.inset(-room, -room)
        if (rect != shadowClipBox || face != shadowClipFace) {
            shadowClip.reset()
            shadowClip.addRect(rect, Path.Direction.CW)
            shadowClip.op(skin.outline.at(CapOutline.FACE, face, cornerRatio), Path.Op.DIFFERENCE)
            shadowClipBox.set(rect)
            shadowClipFace.set(face)
        }
        return shadowClip
    }

    /**
     * A skinned mechanical body less the skin's face (#623): where its walls show, kept like [shadowClipFor]
     * while the body ([bodyPath], laid on [body]) and the face stay where they are.
     */
    private fun wallClipFor(skin: SkinCapPainter): Path {
        if (body != wallClipBody || face != wallClipFace) {
            wallClip.op(bodyPath, skin.outline.at(CapOutline.FACE, face, cornerRatio), Path.Op.DIFFERENCE)
            wallClipBody.set(body)
            wallClipFace.set(face)
        }
        return wallClip
    }

    /**
     * A wall from the body's edge ([x0], [y0] to [x3], [y3]) to the face's ([x1], [y1] to [x2], [y2]); when
     * [cx] is a number, it goes on under the face to ([cx], [cy]), its middle.
     */
    private fun wallPath(
        x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float,
        cx: Float = Float.NaN, cy: Float = Float.NaN,
    ) {
        wallShape.reset()
        wallShape.moveTo(x0, y0); wallShape.lineTo(x1, y1)
        if (!cx.isNaN()) wallShape.lineTo(cx, cy)
        wallShape.lineTo(x2, y2); wallShape.lineTo(x3, y3)
        wallShape.close()
    }

    /** The light shines up through the bottom of the face and outlines its edge. */
    private fun drawLight(canvas: Canvas, r: Float) {
        if (light ushr 24 == 0) return
        ramps.draw(canvas, ramps.glow, Reflections.BOTTOM, face.height(), light, face, facePart)
        lip.strokeWidth = 1.5f * density
        lip.color = light
        part(canvas, CapOutline.FACE, face, r, lip)
    }

    /**
     * Light from the neighbours on plastic: a soft wash of each side's color from that edge of the face,
     * fading out before it reaches the legend in the middle.
     */
    private fun drawReflections(canvas: Canvas, r: Float) {
        if (!reflectedAny) return
        val shader = ramps.wash
        for (s in 0..3) {
            val c = reflected[s]
            if (c ushr 24 == 0) continue
            // Across a wide key (the space bar) the wash keeps to about a key's height from the edge.
            ramps.draw(canvas, shader, s, Reflections.washReach(s, face.width(), face.height()), c, face, facePart)
        }
    }

    /** The shape's shading and gloss over the face (see [FaceShading]); [r] is the face's corner radius. */
    private fun drawSurface(canvas: Canvas, r: Float) =
        shading.draw(canvas, face, r, facePart, skinCap?.outline?.at(CapOutline.FACE, face, cornerRatio), fill.alpha)

    /**
     * How much of each side's wash (left, top, right, bottom) reaches a symbol in the box [l], [t], [r], [b] on
     * this key at rest, [w] x [h] px, as a share of the wash at the face's edge, as [drawReflections] draws it
     * (see [Reflections.shares]). Written to [out].
     */
    fun washShares(w: Int, h: Int, l: Float, t: Float, r: Float, b: Float, out: FloatArray) {
        val bd = bounds
        val saved = android.graphics.Rect(bd)
        bd.set(0, 0, w, h) // a drawable gets its bounds only when drawn: measure the face for this size
        restingFace(washFace, keepToCurve = false)
        bd.set(saved)
        val f = washFace
        Reflections.shares(f.left, f.top, f.right, f.bottom, l, t, r, b, out)
    }

    private val washFace = RectF()

    /** The face at rest of this key drawn [w] x [h] px from 0, 0: where a skin's light under the key lies (#479). */
    fun restingFaceIn(w: Int, h: Int, out: RectF) {
        val bd = bounds
        val saved = android.graphics.Rect(bd)
        bd.set(0, 0, w, h)
        restingFace(out, keepToCurve = false)
        bd.set(saved)
    }

    /**
     * Holds a plain or mechanical key [p] of the way down, with no animation, and writes where its face is
     * then, the key drawn [w] x [h] px from 0, 0 (#623: a skin's face on a pressed mechanical key, for tests).
     */
    @VisibleForTesting
    internal fun holdPressed(p: Float, w: Int, h: Int, out: RectF) {
        check(!morph && !shape.rimmed) { "only the plain and the mechanical keycap" }
        animator?.cancel()
        press = p
        val bd = bounds
        val saved = android.graphics.Rect(bd)
        bd.set(0, 0, w, h)
        if (mechanical) {
            mechanicalGeometry()
        } else {
            val b = capBox()
            val shift = depth * PRESS_TRAVEL * press
            face.set(b.left + inset, b.top + shift + topInset, b.right - inset, b.bottom - shadow - (depth - shift))
        }
        out.set(face)
        bd.set(saved)
    }

    /**
     * Where the key's cap stands at rest, the key drawn [w] x [h] px from 0, 0: [restingFaceIn], cut to the
     * circle of a [KeyOutline.CIRCLE] key (#612), so a bed's shadow under a tall round key is round, not as tall
     * as its face's box. Every other outline (a wide round key is a pill) keeps the face's box.
     */
    fun restingCapIn(w: Int, h: Int, out: RectF) {
        restingFaceIn(w, h, out)
        if (outline != KeyOutline.CIRCLE) return
        val circle = OutlineGeometry.shape(KeyOutline.CIRCLE, out.left, out.top, out.right, out.bottom, cornerRatio, 0)
        if (circle is OutlineShape.RoundBox) out.set(circle.left, circle.top, circle.right, circle.bottom)
    }

    /**
     * A skin's halo drawn by the deck under all keys (#478, [SkinCapPainter.haloUnder]): the light round this
     * key's outline at rest, the key drawn [w] x [h] px from 0, 0. Nothing for a key without one.
     */
    fun drawHaloUnder(canvas: Canvas, w: Int, h: Int) {
        val skin = skinCap?.takeIf { it.haloUnder } ?: return
        val bd = bounds
        val saved = android.graphics.Rect(bd)
        bd.set(0, 0, w, h) // a drawable gets its bounds only when drawn: lay the key out for this size
        if (mechanical) {
            // Round the mechanical body at rest, whose outline the key's own light follows (#623).
            val savedPress = press
            press = 0f
            mechanicalGeometry()
            haloKey.set(body)
            press = savedPress
        } else {
            val b = capBox()
            haloKey.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom - shadow)
        }
        skin.drawHaloUnder(canvas, skin.outline.at(CapOutline.SIDE, haloKey, cornerRatio))
        bd.set(saved)
    }

    private val haloKey = RectF()

    /** A mechanical keycap's wall facing [side] (the current [wallShape]) in that side's reflected color. */
    private fun tintWall(canvas: Canvas, side: Int) {
        val c = tint(reflected[side], WALL_SHARE)
        if (c == 0) return
        fill.color = c
        canvas.drawPath(wallShape, fill)
    }

    /** [color] with its alpha scaled by [share]; 0 when nothing would show (a plain Int: no boxing while drawing). */
    private fun tint(color: Int, share: Float): Int {
        val a = ((color ushr 24) * share).toInt()
        return if (a == 0) 0 else (color and 0x00FFFFFF) or (a shl 24)
    }

    private fun drawLed(canvas: Canvas) {
        val color = led ?: return
        val rad = LED_DP * density
        val cx = face.right - rad * 3.2f; val cy = face.top + rad * 3.2f
        fill.shader = null
        fill.color = ColorUtils.setAlphaComponent(color, 0x55)
        canvas.drawCircle(cx, cy, rad * 2f, fill)
        fill.color = color
        canvas.drawCircle(cx, cy, rad, fill)
    }

    /**
     * Soft UI: a light glow up-left and a shadow down-right, faked with a few widening translucent
     * outlines (blur filters need a software layer). Pressing flattens the key into the deck.
     */
    private fun drawMorph(canvas: Canvas) {
        val b = bounds
        val m = MORPH_MARGIN_DP * density
        face.set(b.left + m, b.top + m, b.right - m, b.bottom - m)
        val r = radius(face)
        val raise = 1f - press
        fill.shader = null
        for (i in MORPH_LAYERS downTo 1) {
            val spread = i * density * raise
            val alpha = (MORPH_ALPHA * raise / i).toInt()
            fill.color = ColorUtils.setAlphaComponent(0xFFFFFFFF.toInt(), if (darkTheme) alpha / 3 else alpha * 2)
            rect.set(face); rect.offset(-spread, -spread); rect.inset(-spread * 0.5f, -spread * 0.5f)
            canvas.drawRoundRect(rect, r + spread, r + spread, fill)
            fill.color = ColorUtils.setAlphaComponent(0xFF000000.toInt(), if (darkTheme) alpha * 2 else alpha)
            rect.set(face); rect.offset(spread, spread); rect.inset(-spread * 0.5f, -spread * 0.5f)
            canvas.drawRoundRect(rect, r + spread, r + spread, fill)
        }
        fill.color = ColorUtils.blendARGB(palette.top, palette.side, PRESS_DARKEN * press)
        canvas.drawRoundRect(face, r, r, fill)
        if (press > 0f) {
            // Pressed: the face looks sunk, shaded from the top-left edge.
            shade.shader = LinearGradient(face.left, face.top, face.centerX(), face.centerY(),
                ColorUtils.setAlphaComponent(palette.side, (0x60 * press).toInt()), 0, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(face, r, r, shade)
        }
        decor?.draw(canvas, face, r)
        drawReflections(canvas, r)
        drawLight(canvas, r)
        drawLed(canvas)
    }

    private fun radius(r: RectF) = cornerRatio * min(r.width(), r.height())

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        shading.reset()
        rimPainter?.reset()
        skinCap?.outline?.reset()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) pictures?.forget()
        forgetClips()
        reportFace()
    }

    private fun reportFace() {
        faceOffset()?.let { onFaceMoved?.invoke(it) }
        val shifted = onFaceShifted
        if (interlock != null && shifted != null) { interlockShift(shiftOut); shifted(shiftOut[0]) }
    }

    /** How far the center of the top surface is from the center of the bounds now; null without bounds. */
    private fun faceOffset(): Float? {
        val b = bounds
        if (b.isEmpty) return null
        if (morph) return press * density
        if (shape.rimmed) { typewriterGeometry(); return face.centerY() - b.exactCenterY() }
        if (mechanical) { mechanicalGeometry(); return face.centerY() - b.exactCenterY() }
        val c = capBox()
        val shift = depth * PRESS_TRAVEL * press
        val top = c.top + shift + topInset
        val bottom = c.bottom - shadow - (depth - shift)
        return (top + bottom) / 2f - b.exactCenterY()
    }

    /**
     * What [onFaceMoved] reports while the key is up. A view already placed on the resting face
     * (see [restingFace]) moves only by the difference, i.e. by the press travel.
     */
    fun restingFaceOffset(): Float {
        val saved = press
        press = 0f
        val offset = faceOffset() ?: 0f
        press = saved
        return offset
    }

    /** [restingFaceOffset] were the key [w] x [h] px: a view laid out before the keycap is drawn there. */
    fun restingFaceOffset(w: Int, h: Int): Float {
        val b = bounds
        val saved = android.graphics.Rect(b)
        b.set(0, 0, w, h)
        try {
            return restingFaceOffset()
        } finally {
            b.set(saved)
        }
    }

    /**
     * The face inside a rimmed key's rim at rest, were the key [w] x [h] px, from the face's centre (#598): a
     * label kept on it stays off the metal. Null for the other shapes.
     */
    fun restingRoundFace(w: Int, h: Int): RoundFace? {
        if (!shape.rimmed || morph || w <= 0 || h <= 0) return null
        val b = bounds
        val saved = android.graphics.Rect(b)
        b.set(0, 0, w, h)
        try {
            val out = RectF()
            restingFace(out, keepToCurve = false)
            return RoundFace(out.width() / 2f, out.height() / 2f, faceCorner(out), out.centerX() - w / 2f, out.centerY() - h / 2f)
        } finally {
            b.set(saved)
        }
    }

    /**
     * How far a label centred on the resting face may reach below the face's middle, px, were the key [w] x [h]
     * px (#598): the room down to a skin's light bar ([DecorPainter.barTop]), then the room up to the face's top
     * (half its height). Null without a bar.
     */
    fun legendRoom(w: Int, h: Int): Pair<Float, Float>? {
        val d = decor ?: return null
        if (morph || w <= 0 || h <= 0) return null
        val b = bounds
        val saved = android.graphics.Rect(b)
        b.set(0, 0, w, h)
        try {
            val out = RectF()
            restingFace(out, keepToCurve = false)
            // A mechanical key's bar is laid out on the flat key's face and scaled onto the top with it (#623).
            val laid = if (mechanical && skinCap != null) RectF().also(::flatFaceAtRest).height() else out.height()
            val top = (d.barTop(laid) ?: return null) * out.height() / laid
            return (out.top + top - out.centerY()) to out.height() / 2f
        } finally {
            b.set(saved)
        }
    }

    /**
     * The face a skin draws at rest, in its own outline, were the key [w] x [h] px (#598): a large key's label
     * is fitted to it, so its letters stay on the key, off its edge and the plate. Null without a skin, and for
     * a rimmed key (its round face is fitted as such, [restingRoundFace]) or one drawn morphing.
     * With [offLights], less where the skin's gloss or glint would fade a light legend (#768,
     * [SkinCapPainter.keepLabelOffLights]).
     * A honeycomb's hexagon ([interlock]) is drawn past its cell, staggered and reaching into the gaps between the
     * rows, and its label moves with it: it is taken as drawn (#778). Cut at the cell, only a sliver of it was left
     * to hold the label, and its large letters were held to a normal key's size. Any other face is taken inside the cell.
     */
    fun restingSkinFace(w: Int, h: Int, offLights: Boolean = false): FaceArea? {
        val skin = skinCap ?: return null
        if (shape.rimmed || morph || w <= 0 || h <= 0) return null
        val b = bounds
        val saved = android.graphics.Rect(b)
        b.set(0, 0, w, h)
        try {
            keyWide()
            val out = RectF()
            restingFace(out, keepToCurve = false)
            val clip = if (interlock != null) {
                Region(floor(out.left).toInt() - 1, floor(out.top).toInt() - 1, ceil(out.right).toInt() + 1, ceil(out.bottom).toInt() + 1)
            } else {
                Region(0, 0, w, h)
            }
            val region = Region().apply { setPath(Path(skin.outline.at(CapOutline.FACE, out, cornerRatio)), clip) }
            if (offLights) skin.keepLabelOffLights(region, out, ThemeColors.luminance(palette.legend) > ThemeColors.luminance(palette.top))
            return OutlineFace(region, out.centerX(), out.centerY())
        } finally {
            b.set(saved)
        }
    }

    /**
     * A face at rest and where its centre is from the key's, px. [movedX] and [movedY]: how far the key's padding
     * moves its label onto a honeycomb's staggered face (#482), which it does only once the key is laid out.
     */
    class LabelFace(val area: FaceArea, val centerDx: Float, val centerDy: Float, val movedX: Float = 0f, val movedY: Float = 0f)

    /**
     * The face a key's label stands on at rest, were the key [w] x [h] px (#874): inside a rimmed key's rim, a
     * skin's outline, or else the box of the keycap's top.
     */
    fun restingLabelFace(w: Int, h: Int): LabelFace? {
        if (w <= 0 || h <= 0) return null
        restingRoundFace(w, h)?.let { return LabelFace(it, it.centerDx, it.centerDy) }
        restingSkinFace(w, h)?.let {
            it as OutlineFace
            val moved = FloatArray(2)
            val drawn = android.graphics.Rect(bounds)
            bounds.set(0, 0, w, h)
            try { interlockShift(moved) } finally { bounds.set(drawn) }
            return LabelFace(it, it.centerX - w / 2f, it.centerY - h / 2f, moved[0], moved[1])
        }
        val b = bounds
        val saved = android.graphics.Rect(b)
        b.set(0, 0, w, h)
        try {
            val out = RectF()
            restingFace(out, keepToCurve = false)
            val box = RoundFace(out.width() / 2f, out.height() / 2f, 0f, out.centerX() - w / 2f, out.centerY() - h / 2f)
            return LabelFace(box, box.centerDx, box.centerDy)
        } finally {
            b.set(saved)
        }
    }

    /**
     * The face inside a rimmed key's rim as it is drawn now, pressed or not, from the bounds' centre (#598);
     * null for the other shapes or without bounds.
     */
    @VisibleForTesting
    internal fun roundFaceNow(): RoundFace? {
        val b = bounds
        if (!shape.rimmed || morph || b.isEmpty) return null
        typewriterGeometry()
        return RoundFace(face.width() / 2f, face.height() / 2f, faceCorner(face), face.centerX() - b.exactCenterX(), face.centerY() - b.exactCenterY())
    }

    /** The corner radius of a rimmed key's [face] as drawn: a steampunk cap's own (#522, a plate's is not half its height), or the shape's. */
    private fun faceCorner(face: RectF): Float = typeCap?.faceRadius ?: radius(face)

    /**
     * A rimmed key at rest as it is drawn: the corner radius of its cap and the height of its metal wall
     * under the cap, in px (#434). Null for the other shapes or without bounds.
     */
    @VisibleForTesting
    internal fun restingRim(): Pair<Float, Float>? {
        if (!shape.rimmed || morph || bounds.isEmpty) return null
        val saved = press
        press = 0f
        typewriterGeometry()
        val rim = capRadius() to foot - cap.bottom
        press = saved
        return rim
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val now = state.contains(android.R.attr.state_pressed)
        if (now == pressed) return false
        pressed = now
        onLightPress?.invoke(now)
        onPressChange?.invoke(now)
        animateTo(if (now) 1f else 0f, if (now) PRESS_MS else releaseMs)
        return true
    }

    private fun animateTo(target: Float, durationMs: Long) {
        animator?.cancel()
        val release = target < press
        animator = ValueAnimator.ofFloat(press, target).apply {
            duration = if (mechanical && release) (durationMs * BOUNCE_STRETCH).toLong() else durationMs
            interpolator = when {
                !release -> LinearInterpolator()
                // The switch spring overshoots: the cap pops a little above rest and settles.
                mechanical -> TimeInterpolator { t -> if (t >= 1f) 1f else 1f - exp(-6f * t) * cos(3.5f * PI.toFloat() * t) }
                else -> DecelerateInterpolator(1.6f)
            }
            addUpdateListener {
                val last = press
                press = it.animatedValue as Float
                reportFace()
                if (!pressedAlike(last, press)) invalidatePress()
            }
            // The key at rest or held is drawn itself, not from its pictures.
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { if (picturesShown) invalidatePress() }
            })
            start()
        }
    }

    override fun setAlpha(alpha: Int) { fill.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { fill.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val SHADOW_DP = 1.5f
        /** Share of the depth the top surface sinks when pressed. */
        const val PRESS_TRAVEL = 0.75f
        /** The legend colors count on it (see [KeyLights.litFace]). */
        const val PRESS_DARKEN = KeyLights.PRESS_DARKEN
        const val PRESS_MS = 35L
        /** Room round a key's pictures for the soft edge of what it draws. */
        const val PICTURE_MARGIN_PX = 2
        const val MORPH_MARGIN_DP = 3f
        const val LED_DP = 2f
        const val MIN_WALL_DP = 3f
        /** How far past the bounds a mechanical key's contact shadow may spread (#623: the clip round it). */
        const val SHADOW_ROOM_DP = 4f
        const val WALL_SCALE = 1.7f
        /** The most of a mechanical key's height its front wall may take. */
        const val MAX_WALL_SHARE = 0.35f
        /** The most of a mechanical key's width each side wall may take, so the top stays wider than zero. */
        const val MAX_SIDE_SHARE = 0.3f
        /** Share of the wall height a mechanical key travels down when pressed. */
        const val MECH_TRAVEL = 0.6f
        const val BOUNCE_STRETCH = 1.8f
        const val MORPH_LAYERS = 4
        const val MORPH_ALPHA = 0x28
        /** Gap around a rimmed key inside its cell. */
        const val TYPE_MARGIN_DP = 1f
        /** Share of the wall height a rimmed key travels down when pressed. */
        const val TYPE_TRAVEL = 0.7f
        const val RIM_MIN_DP = 1.5f
        /** A corner share that is fully round (see [roundness]). */
        const val FULL_ROUND = 0.5f
        /** Rim width as a share of the cap height. */
        const val RIM_SHARE = 0.085f
        /** How far the light around a rimmed key reaches, in cap radii from its center. */
        const val HALO_REACH = 1.45f
        const val SQRT_HALF = 0.70710677f
        /** Walls and the skirt face the neighbour: they take this share of its reflection (more than the face's edge). */
        const val WALL_SHARE = 0.9f
    }
}

/**
 * How far a stone or metal block (#516) reaches above and below its cell into a [gap] px high: a [fitted] stone to a
 * hairline joint, any other up to a dp. The room under the last row counts it too ([com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize.bottomMarginPx], #624).
 */
internal fun blockReachPx(gap: Int, fitted: Boolean, density: Float): Int =
    if (fitted) (gap - 1).coerceIn(0, (2f * density).roundToInt() + 2) else min(gap, density.roundToInt())
