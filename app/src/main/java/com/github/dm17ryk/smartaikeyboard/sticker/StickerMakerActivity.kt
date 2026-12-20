package com.github.dm17ryk.smartaikeyboard.sticker

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.annotation.VisibleForTesting
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropPhoto
import com.github.dm17ryk.smartaikeyboard.ui.theme.PhotoEffects
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.slider.Slider
import com.google.android.material.slider.TickVisibilityMode
import java.io.IOException
import java.util.concurrent.Executors

/**
 * The sticker maker (#541): pick a picture, cut out what to keep ([StickerCutView]), give it an edge
 * and a shadow, and save it to My stickers ([StickerStore]). The picture is read into memory only and
 * never leaves the phone; only the finished sticker is saved, in the app's private files.
 */
class StickerMakerActivity : AppCompatActivity() {

    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> picked(uri) }

    private var picture: Bitmap? = null
    private var session: CutSession? = null
    private var pixels: IntArray? = null
    private var look = StickerLook()
    private var styling = false
    private var renderTurn = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = if (styling) showCut() else finish()
        })
        // Rebuilt after Android stopped the app: the picture and the cut were in memory only.
        if (savedInstanceState != null && !savedInstanceState.getBoolean(STATE_PICKING)) {
            finish()
            return
        }
        if (savedInstanceState != null) return // the picker is open, and its result comes here
        try {
            picker.launch(PickVisualMediaRequest.Builder().setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly).build())
        } catch (e: ActivityNotFoundException) {
            DebugLog.event("sticker_pick_failed", "error" to e.javaClass.simpleName)
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_PICKING, picture == null)
    }

    private fun picked(uri: Uri?) {
        if (uri == null) {
            finish()
            return
        }
        val app = applicationContext
        worker.execute {
            val bitmap = read(app, uri)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (bitmap == null) {
                    Toast.makeText(app, R.string.sticker_unreadable, Toast.LENGTH_SHORT).show()
                    finish()
                    return@runOnUiThread
                }
                start(bitmap)
            }
        }
    }

    /** Opens the cut step on [bitmap], a picture read upright. */
    @VisibleForTesting
    internal fun start(bitmap: Bitmap) {
        val px = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        picture = bitmap
        pixels = px
        session = CutSession(px, bitmap.width, bitmap.height)
        showCut()
    }

    /** The cut being made, for tests. */
    @VisibleForTesting
    internal val cutForTests: CutSession? get() = session

    // ---- Step 1: cut it out ----

    private fun showCut() {
        styling = false
        val pic = picture ?: return
        val cut = session ?: return
        val editor = StickerCutView(this, pic, cut)
        val hint = note(getString(R.string.sticker_hint_lasso) + " " + getString(R.string.sticker_hint_zoom))
        val undo = textButton(getString(R.string.sticker_undo))
        val redo = textButton(getString(R.string.sticker_redo))
        val startOver = textButton(getString(R.string.sticker_start_over))
        fun refresh() {
            undo.isEnabled = cut.canUndo
            redo.isEnabled = cut.canRedo
        }
        editor.onChanged = ::refresh
        undo.setOnClickListener { cut.undo(); editor.invalidate(); refresh() }
        redo.setOnClickListener { cut.redo(); editor.invalidate(); refresh() }
        startOver.setOnClickListener { cut.keepAll(); editor.invalidate(); refresh() }
        refresh()

        val brush = Slider(this).apply {
            valueFrom = BRUSH_MIN_DP.toFloat()
            valueTo = BRUSH_MAX_DP.toFloat()
            stepSize = 1f
            // One tick per step is a row of dots across the whole track.
            tickVisibilityMode = TickVisibilityMode.TICK_VISIBILITY_HIDDEN
            value = BRUSH_DEFAULT_DP.toFloat()
            addOnChangeListener { _, v, _ -> editor.brushRadius = v * resources.displayMetrics.density }
        }
        editor.brushRadius = BRUSH_DEFAULT_DP * resources.displayMetrics.density
        val brushRow = labeled(getString(R.string.sticker_brush), brush).apply { visibility = View.GONE }

        val tools = listOf(
            CutTool.LASSO to R.string.sticker_tool_lasso,
            CutTool.ERASE to R.string.sticker_tool_erase,
            CutTool.RESTORE to R.string.sticker_tool_restore,
            CutTool.COLOR to R.string.sticker_tool_color,
        )
        val hints = mapOf(
            CutTool.LASSO to R.string.sticker_hint_lasso,
            CutTool.ERASE to R.string.sticker_hint_erase,
            CutTool.RESTORE to R.string.sticker_hint_restore,
            CutTool.COLOR to R.string.sticker_hint_color,
        )
        val toolRow = choices(tools.map { getString(it.second) }, tools.indexOfFirst { it.first == editor.tool }) { i ->
            val tool = tools[i].first
            editor.tool = tool
            brushRow.visibility = if (tool == CutTool.ERASE || tool == CutTool.RESTORE) View.VISIBLE else View.GONE
            hint.text = getString(hints.getValue(tool)) + " " + getString(R.string.sticker_hint_zoom)
        }

        val next = MaterialButton(this).apply {
            text = getString(R.string.sticker_next)
            setOnClickListener {
                if (cut.mask.bounds() == null) {
                    Toast.makeText(context, R.string.sticker_nothing_kept, Toast.LENGTH_SHORT).show()
                } else {
                    showStyle()
                }
            }
        }
        screen(getString(R.string.sticker_cut_title), "1/2") {
            addView(editor, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(column(dp(16)) {
                addView(toolRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(hint)
                addView(brushRow)
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(undo)
                    addView(redo)
                    addView(startOver)
                })
                addView(next, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            })
        }
    }

    // ---- Step 2: edge and shadow ----

    private fun showStyle() {
        styling = true
        val preview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = Checkers(dp(12))
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        fun redraw() = render(preview)

        val swatches = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = if (look.edge == Edge.COLOR) View.VISIBLE else View.GONE
            EDGE_COLORS.forEach { color ->
                addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                        setStroke(dp(1), 0x60888888)
                    }
                    contentDescription = String.format("#%06X", color and 0xFFFFFF)
                    setOnClickListener { look = look.copy(edgeColor = color); redraw() }
                }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10); topMargin = dp(8) })
            }
        }
        val width = Slider(this).apply {
            valueFrom = EDGE_MIN.toFloat()
            valueTo = EDGE_MAX.toFloat()
            stepSize = 1f
            // One tick per step is a row of dots across the whole track.
            tickVisibilityMode = TickVisibilityMode.TICK_VISIBILITY_HIDDEN
            value = look.edgePx.coerceIn(EDGE_MIN, EDGE_MAX).toFloat()
            addOnChangeListener { _, v, fromUser -> if (fromUser) { look = look.copy(edgePx = v.toInt()); redraw() } }
        }
        val widthRow = labeled(getString(R.string.sticker_edge_width), width).apply {
            visibility = if (look.edge == Edge.NONE) View.GONE else View.VISIBLE
        }
        val edges = listOf(Edge.NONE, Edge.WHITE, Edge.COLOR)
        val edgeRow = choices(
            listOf(R.string.sticker_edge_none, R.string.sticker_edge_white, R.string.sticker_edge_color).map(::getString),
            edges.indexOf(look.edge),
        ) { i ->
            look = look.copy(edge = edges[i])
            swatches.visibility = if (look.edge == Edge.COLOR) View.VISIBLE else View.GONE
            widthRow.visibility = if (look.edge == Edge.NONE) View.GONE else View.VISIBLE
            redraw()
        }
        val shadow = Slider(this).apply {
            valueFrom = 0f
            valueTo = 100f
            stepSize = 1f
            // One tick per step is a row of dots across the whole track.
            tickVisibilityMode = TickVisibilityMode.TICK_VISIBILITY_HIDDEN
            value = (look.shadow * 100).coerceIn(0f, 100f)
            addOnChangeListener { _, v, fromUser -> if (fromUser) { look = look.copy(shadow = v / 100f); redraw() } }
        }
        val save = MaterialButton(this).apply {
            text = getString(R.string.sticker_save)
            setOnClickListener { isEnabled = false; save() }
        }
        screen(getString(R.string.sticker_style_title), "2/2") {
            addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(column(dp(16)) {
                addView(heading(getString(R.string.sticker_edge)))
                addView(edgeRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(swatches)
                addView(widthRow)
                addView(labeled(getString(R.string.sticker_shadow), shadow))
                addView(save, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            })
        }
        redraw()
    }

    /** Draws the sticker for [into] off the main thread, at preview size; only the latest one shows. */
    private fun render(into: ImageView) {
        val px = pixels ?: return
        val cut = session ?: return
        val turn = ++renderTurn
        val currentLook = look
        val maskCopy = CutMask(cut.mask.width, cut.mask.height, cut.mask.bits.copyOf())
        worker.execute {
            val sticker = StickerRender.render(px, maskCopy, currentLook) ?: return@execute
            val bitmap = sticker.toBitmap()
            runOnUiThread { if (turn == renderTurn && !isDestroyed) into.setImageBitmap(bitmap) }
        }
    }

    private fun save() {
        val px = pixels ?: return
        val cut = session ?: return
        val currentLook = look
        val maskCopy = CutMask(cut.mask.width, cut.mask.height, cut.mask.bits.copyOf())
        val app = applicationContext
        worker.execute {
            val id = try {
                StickerRender.render(px, maskCopy, currentLook)?.toBitmap()?.let { full ->
                    val (w, h) = PhotoEffects.fitWithin(full.width, full.height, STICKER_SIDE)
                    val small = if (w == full.width && h == full.height) full else Bitmap.createScaledBitmap(full, w, h, true)
                    StickerStore.save(app, small)
                }
            } catch (e: OutOfMemoryError) {
                DebugLog.event("sticker_save_failed", "error" to e.javaClass.simpleName)
                null
            }
            runOnUiThread {
                Toast.makeText(app, if (id != null) R.string.sticker_saved else R.string.sticker_save_failed, Toast.LENGTH_SHORT).show()
                if (id != null) {
                    setResult(RESULT_OK)
                    finish()
                } else if (!isDestroyed) {
                    showStyle()
                }
            }
        }
    }

    // ---- Small view builders ----

    private fun screen(title: String, step: String, body: LinearLayout.() -> Unit) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                addView(TextView(context).apply {
                    text = title
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(TextView(context).apply {
                    text = step
                    alpha = 0.6f
                })
            })
            body()
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
    }

    private fun column(side: Int, build: LinearLayout.() -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(side, dp(8), side, dp(12))
        build()
    }

    private fun heading(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(0, dp(6), 0, dp(4))
    }

    private fun note(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        alpha = 0.75f
        setPadding(0, dp(6), 0, dp(4))
    }

    private fun labeled(label: String, slider: Slider) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(TextView(context).apply { text = label }, LinearLayout.LayoutParams(dp(110), WRAP_CONTENT))
        addView(slider, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    private fun textButton(text: String) =
        MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            this.text = text
            isAllCaps = false
        }

    private fun choices(labels: List<String>, selected: Int, onPick: (Int) -> Unit) = MaterialButtonToggleGroup(this).apply {
        isSingleSelection = true
        isSelectionRequired = true
        labels.forEachIndexed { i, label ->
            val b = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                id = View.generateViewId()
                text = label
                isAllCaps = false
                setPadding(dp(4), paddingTop, dp(4), paddingBottom)
            }
            addView(b, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (i == selected) check(b.id)
        }
        addOnButtonCheckedListener { _, id, checked -> if (checked) onPick(indexOfChild(findViewById(id))) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val STATE_PICKING = "picking"
        /** The longest side the picture is cut at: fine edges, and quick to redraw. */
        private const val EDIT_SIDE = 1024
        /** The longest side a saved sticker keeps: sharp on a key or in a chat, still a small file. */
        const val STICKER_SIDE = 512
        private const val BRUSH_MIN_DP = 6
        private const val BRUSH_MAX_DP = 60
        private const val BRUSH_DEFAULT_DP = 20
        private const val EDGE_MIN = 2
        private const val EDGE_MAX = 24
        private val EDGE_COLORS = intArrayOf(
            0xFF111111.toInt(), 0xFFE53935.toInt(), 0xFFFB8C00.toInt(), 0xFFFDD835.toInt(),
            0xFF43A047.toInt(), 0xFF1E88E5.toInt(), 0xFF8E24AA.toInt(),
        )

        private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "sticker-maker").apply { isDaemon = true } }

        /** The picture at [uri], or null when it cannot be read. Slow: off the main thread. */
        private fun read(ctx: Context, uri: Uri): Bitmap? = try {
            BackdropPhoto.decode(ctx, uri, EDIT_SIDE)
        } catch (e: IOException) {
            fail(e)
        } catch (e: RuntimeException) { // a damaged or unsupported picture, or no access to it
            fail(e)
        } catch (e: OutOfMemoryError) {
            fail(e)
        }

        /** Notes the kind of error only, never the picture or where it came from. */
        private fun fail(e: Throwable): Bitmap? {
            DebugLog.event("sticker_pick_failed", "error" to e.javaClass.simpleName)
            return null
        }
    }
}

internal fun Sticker.toBitmap(): Bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)

/** A grey checkerboard: the usual sign that what lies on it is see-through. */
internal class Checkers(private val cell: Int) : android.graphics.drawable.Drawable() {
    private val light = android.graphics.Paint().apply { color = 0xFF3A3D44.toInt() }
    private val dark = android.graphics.Paint().apply { color = 0xFF2C2F35.toInt() }

    override fun draw(canvas: android.graphics.Canvas) {
        val b = bounds
        var row = 0
        var y = b.top
        while (y < b.bottom) {
            var x = b.left
            var col = row
            while (x < b.right) {
                canvas.drawRect(x.toFloat(), y.toFloat(), (x + cell).toFloat(), (y + cell).toFloat(), if (col % 2 == 0) light else dark)
                x += cell
                col++
            }
            y += cell
            row++
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
}
