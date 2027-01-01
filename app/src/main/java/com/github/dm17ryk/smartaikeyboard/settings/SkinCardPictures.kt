package com.github.dm17ryk.smartaikeyboard.settings

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTextures
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.abs

/** A skin card's deck [look], drawn from the picture [SkinCardPictures] makes for it. */
internal class CardDeck(val look: DeckLook, private val density: Float) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** The deck at its present size; null for a flat one, and while there is none. */
    var picture: Bitmap? = null
        set(value) {
            if (field === value) return
            field = value
            invalidateSelf()
        }

    /** A deck of one color needs no picture. */
    val flat: Boolean = DeckTextures.isFlat(look)

    fun render(w: Int, h: Int): Bitmap = DeckDrawable.render(look, w, h, density)

    override fun draw(canvas: Canvas) {
        val bmp = picture
        when {
            flat -> canvas.drawColor(look.top)
            bmp == null -> canvas.drawColor(look.middle)
            else -> canvas.drawBitmap(bmp, bounds.left.toFloat(), bounds.top.toFloat(), paint)
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}

/**
 * A card's sample keys on their deck. Laid out from the start, so a card never changes its size, but drawn only
 * once [shown]: until then it is one plain [base] color.
 */
internal class SampleRow(context: Context, private val base: Int) : LinearLayout(context) {
    private val paint = Paint().apply { color = base }

    /** The deck to make a picture of; null when the row has a plain color for a deck. */
    var deck: CardDeck? = null

    /** What shows this row, in a gallery. */
    var pictures: SkinCardPictures? = null

    /** Draws the keys on the deck. Outside a gallery (one sample alone) that is always so. */
    var shown = true
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Makes the keys' keycaps, which have textures of their own: at once in a shown row, else when it is shown. */
    var caps: (() -> Unit)? = null
        set(value) {
            field = value
            if (shown) makeCaps()
        }

    fun makeCaps() {
        val make = caps ?: return
        caps = null
        make()
    }

    override fun draw(canvas: Canvas) {
        if (shown) super.draw(canvas) else canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }
}

/**
 * Shows the skin cards that are on the screen or close to it, and only them (#632). All the cards are views of one
 * page, and Android records the drawing of every view of a page at its first frame, seen or not: the decks and key
 * textures of all the skins held the page back for seconds.
 *
 * Decks are rendered on one worker thread, the card nearest to the screen first, and a card is shown once its deck
 * is there; its keycaps are made then, one card at a time. The decks rendered last are kept, at most [CACHE_BYTES]
 * of them; the cards near the screen hold theirs, which are mostly the same ones. No deck is held while the screen
 * is not visible: the keyboard lives in this process too. When memory runs low, only the cards on the screen keep
 * their decks.
 */
internal class SkinCardPictures(private val list: View, private val rows: List<SampleRow>, private val lifecycle: Lifecycle) :
    ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener, DefaultLifecycleObserver, ComponentCallbacks2 {

    private data class Key(val look: DeckLook, val w: Int, val h: Int)

    /** What the rows' places on the screen follow from. */
    private data class Place(val scrollY: Int, val screen: Int, val w: Int, val h: Int)

    private val cache = object : LruCache<Key, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: Key, value: Bitmap) = value.byteCount
    }
    private val main = Handler(Looper.getMainLooper())
    private var observer: ViewTreeObserver? = null
    private var scroll: ScrollView? = null
    private var seen: Place? = null
    private var visible = false

    /** How far each row is from the screen, in px: 0 on it, [FAR] when it is not wanted. */
    private val distance = IntArray(rows.size) { FAR }
    /** Whether a deck is being rendered: one at a time, so the next is always the nearest one now. */
    private var rendering = false
    /** Decks that could not be rendered: their cards are shown on the deck's plain color. */
    private val failed = HashSet<Key>()
    private val place = Rect()

    init {
        rows.forEach { it.pictures = this }
        list.addOnAttachStateChangeListener(this)
    }

    override fun onViewAttachedToWindow(v: View) {
        scroll = generateSequence(list.parent) { it.parent }.filterIsInstance<ScrollView>().firstOrNull()
        observer = v.viewTreeObserver.also { it.addOnPreDrawListener(this) }
        v.context.applicationContext.registerComponentCallbacks(this)
        lifecycle.addObserver(this)
    }

    override fun onViewDetachedFromWindow(v: View) {
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
        observer = null
        v.context.applicationContext.unregisterComponentCallbacks(this)
        lifecycle.removeObserver(this)
        letGo()
        scroll = null
    }

    override fun onStart(owner: LifecycleOwner) {
        visible = true
        seen = null
        list.invalidate()
    }

    override fun onStop(owner: LifecycleOwner) = letGo()

    /** The page is not seen now: no deck is held, and none is rendered until it is seen again. */
    private fun letGo() {
        visible = false
        seen = null
        distance.fill(FAR)
        rows.forEach(::hide)
        cache.evictAll()
    }

    override fun onPreDraw(): Boolean {
        if (!visible || list.height == 0) return true
        val now = Place(scroll?.scrollY ?: 0, scroll?.height ?: list.rootView.height, list.width, list.height)
        if (now != seen) {
            seen = now
            measure(now)
            var i = 0
            rows.forEach { row -> if (distance[i++] == FAR) hide(row) else show(row) }
            next()
        }
        return true
    }

    /** Works out each row's [distance] with the page scrolled as [now] says. */
    private fun measure(now: Place) {
        val page = scroll?.getChildAt(0) as? ViewGroup ?: list.rootView as ViewGroup
        rows.forEachIndexed { i, row ->
            place.set(0, 0, row.width, row.height)
            page.offsetDescendantRectToMyCoords(row, place)
            val away = maxOf(place.top - (now.scrollY + now.screen), now.scrollY - place.bottom, 0)
            distance[i] = if (row.width == 0 || away > now.screen * AHEAD) FAR else away
        }
    }

    /** Gives [row] its deck if that is there or needs no picture: whether it is. */
    private fun hasDeck(row: SampleRow): Boolean {
        val deck = row.deck
        if (deck == null || deck.flat) return true
        val key = Key(deck.look, row.width, row.height)
        val had = deck.picture?.takeIf { it.width == row.width && it.height == row.height }
        deck.picture = had ?: cache.get(key)
        return deck.picture != null || key in failed
    }

    /** Shows [row] in this frame if all it needs is there already; the others come one by one ([next]). */
    private fun show(row: SampleRow) {
        row.shown = hasDeck(row) && row.caps == null
    }

    private fun hide(row: SampleRow) {
        row.shown = false
        row.deck?.picture = null
    }

    /** Gets the nearest card that waits ready: its deck on the worker, then its keycaps here. */
    private fun next() {
        if (rendering || !visible) return
        val i = rows.indices.filter { distance[it] != FAR && !rows[it].shown }.minByOrNull { distance[it] } ?: return
        val row = rows[i]
        rendering = true
        if (hasDeck(row)) {
            main.post { ready(i) }
            return
        }
        val deck = row.deck ?: return
        val key = Key(deck.look, row.width, row.height)
        worker.execute {
            val picture = try {
                deck.render(key.w, key.h)
            } catch (e: OutOfMemoryError) {
                DebugLog.event("skin_card_failed", "error" to e.javaClass.simpleName); null
            } catch (e: RuntimeException) {
                DebugLog.event("skin_card_failed", "error" to e.javaClass.simpleName); null
            }
            main.post {
                if (visible) { if (picture == null) failed += key else cache.put(key, picture) }
                ready(i)
            }
        }
    }

    /** The deck of row [i] is there: it is shown, unless the page was scrolled away or its size changed meanwhile. */
    private fun ready(i: Int) {
        rendering = false
        if (!visible) return
        val row = rows[i]
        if (distance[i] != FAR && hasDeck(row)) {
            row.makeCaps()
            row.shown = true
        }
        next()
    }

    /** Whether every card near the screen is shown (a picture of the page waits for it). */
    @VisibleForTesting
    internal val settled: Boolean get() = seen != null && rows.indices.none { distance[it] != FAR && !rows[it].shown }

    /** The bytes of all decks held now, by the cards and by the cache. */
    @VisibleForTesting
    internal val heldBytes: Int
        get() = (cache.snapshot().values + rows.mapNotNull { it.deck?.picture }).distinctBy { System.identityHashCode(it) }.sumOf { it.byteCount }

    @Suppress("DEPRECATION") // Android 14 and later still send RUNNING_LOW and RUNNING_CRITICAL.
    override fun onTrimMemory(level: Int) {
        if (level < ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) return
        cache.evictAll()
        rows.forEachIndexed { i, row -> if (distance[i] != 0) { distance[i] = FAR; hide(row) } }
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() = onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    companion object {
        /** The most the kept decks take: near 40 cards on a phone. The decks of all the cards took about 18 MB there. */
        const val CACHE_BYTES = 10 * 1024 * 1024
        /** Cards up to this share of a screen away are made ready before they are scrolled to. */
        private const val AHEAD = 0.75f
        private const val FAR = Int.MAX_VALUE

        /** What shows [row], or null for a sample alone. */
        @VisibleForTesting
        internal fun of(row: SampleRow): SkinCardPictures? = row.pictures

        /** Renders the cards' decks, one at a time. Not at a low priority: on a busy phone it got no processor for seconds. */
        @VisibleForTesting
        internal var worker: Executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "skin-cards").apply { isDaemon = true; priority = Thread.NORM_PRIORITY }
        }
    }
}
