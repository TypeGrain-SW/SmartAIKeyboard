package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sticker.Checkers
import com.github.dm17ryk.smartaikeyboard.sticker.StickerMakerActivity
import com.github.dm17ryk.smartaikeyboard.sticker.StickerStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executors

// My stickers (#541): the stickers the user cut out of their own pictures, newest first. New sticker
// opens the sticker maker; tapping a sticker offers to delete it. Putting stickers on keys, on the skin
// and in chats comes next.

fun stickersPage(host: SettingsHost): PageContent {
    val page = StickersScreen(host.activity)
    // Back from the sticker maker: there may be a new sticker.
    return PageContent(page.root, onStart = page::render)
}

private class StickersScreen(private val ctx: Context) {
    private val grid = ctx.column()
    private val main = Handler(Looper.getMainLooper())
    private var turn = 0

    val root: View = ctx.column {
        addView(ctx.button("+ " + ctx.getString(R.string.sticker_new)) {
            ctx.startActivity(Intent(ctx, StickerMakerActivity::class.java))
        })
        addView(grid, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
        addView(ctx.note(ctx.getString(R.string.sticker_private)))
    }

    init {
        render()
    }

    fun render() {
        val ids = StickerStore.list(ctx)
        grid.removeAllViews()
        if (ids.isEmpty()) {
            turn++
            grid.addView(ctx.note(ctx.getString(R.string.sticker_empty)))
            return
        }
        val cells = ids.mapIndexed { i, id -> cell(id, i + 1) }
        cells.chunked(COLUMNS).forEach { rowCells ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            rowCells.forEach { row.addView(it, cellParams()) }
            repeat(COLUMNS - rowCells.size) { row.addView(View(ctx), cellParams()) }
            grid.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        load(ids, cells)
    }

    private fun cellParams() = LinearLayout.LayoutParams(0, ctx.dp(CELL_DP), 1f).apply {
        setMargins(ctx.dp(4), ctx.dp(4), ctx.dp(4), ctx.dp(4))
    }

    private fun cell(id: String, number: Int) = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        background = Checkers(ctx.dp(8))
        setPadding(ctx.dp(6), ctx.dp(6), ctx.dp(6), ctx.dp(6))
        contentDescription = ctx.getString(R.string.sticker_item, number)
        setOnClickListener { askToDelete(id) }
    }

    /** Reads the stickers small, off the main thread; a newer render drops the older one's pictures. */
    private fun load(ids: List<String>, cells: List<ImageView>) {
        val mine = ++turn
        val side = ctx.dp(CELL_DP)
        val app = ctx.applicationContext
        worker.execute {
            ids.forEachIndexed { i, id ->
                val bitmap: Bitmap? = try {
                    StickerStore.load(app, id, side)
                } catch (e: OutOfMemoryError) {
                    null
                }
                main.post { if (mine == turn) cells[i].setImageBitmap(bitmap) }
            }
        }
    }

    private fun askToDelete(id: String) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.sticker_delete_title)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.sticker_delete) { _, _ ->
                StickerStore.delete(ctx, id)
                render()
            }
            .show()
    }

    companion object {
        private const val COLUMNS = 3
        private const val CELL_DP = 104
        private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "stickers-page").apply { isDaemon = true } }
    }
}
