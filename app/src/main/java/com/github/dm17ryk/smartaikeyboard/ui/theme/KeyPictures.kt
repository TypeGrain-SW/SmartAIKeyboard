package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.graphics.Canvas
import android.graphics.RecordingCanvas
import android.graphics.Rect
import android.graphics.RenderNode
import android.os.Build
import androidx.annotation.RequiresApi

/** The parts of a key that stay as they are while it goes down and up; what the press changes lies between them. */
internal enum class KeyPart {
    /** Under the key's own color. */
    UNDER,
    /** Over it. */
    OVER,
    /** Over the dark of the press, where that lies over [OVER]. */
    TOP,
}

/**
 * Parts of a key that stay as they are while it goes down and up (#1143), each drawn once into a small picture of the
 * graphics chip's own. A frame of the press then lays the pictures down instead of drawing a skin's twenty lights and
 * lines again. They reach [margin] px past the key. The chip gives their memory back once the key no longer draws them.
 */
@RequiresApi(Build.VERSION_CODES.Q)
internal class KeyPictures(private val margin: Int) {
    private val nodes = Array(KeyPart.entries.size) { RenderNode("key part").apply { setUseCompositingLayer(true, null) } }
    private val fresh = BooleanArray(KeyPart.entries.size)

    /** The key looks another way: each picture is drawn anew when it is next asked for. */
    fun forget() = fresh.fill(false)

    /** Lays picture [part] of the key in [bounds] on [canvas]; [draw] draws it when there is none. */
    inline fun lay(canvas: RecordingCanvas, part: KeyPart, bounds: Rect, draw: (Canvas) -> Unit) {
        val node = node(part)
        if (!isFresh(part)) {
            val to = record(node, bounds)
            try { draw(to) } finally { node.endRecording() }
            made(part)
        }
        canvas.drawRenderNode(node)
    }

    /** Keeps the pictures for the way up while the key is held: the chip drops what no view draws. Nothing of them shows. */
    fun hold(canvas: RecordingCanvas) {
        canvas.save()
        canvas.clipRect(0, 0, 0, 0)
        for (part in KeyPart.entries) if (isFresh(part)) canvas.drawRenderNode(node(part))
        canvas.restore()
    }

    fun node(part: KeyPart): RenderNode = nodes[part.ordinal]
    fun isFresh(part: KeyPart): Boolean = fresh[part.ordinal] && node(part).hasDisplayList()
    fun made(part: KeyPart) { fresh[part.ordinal] = true }

    fun record(node: RenderNode, bounds: Rect): RecordingCanvas {
        node.setPosition(bounds.left - margin, bounds.top - margin, bounds.right + margin, bounds.bottom + margin)
        return node.beginRecording().apply { translate((margin - bounds.left).toFloat(), (margin - bounds.top).toFloat()) }
    }
}
