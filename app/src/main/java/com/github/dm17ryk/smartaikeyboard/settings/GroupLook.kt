package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.PieceGroup

/**
 * How the keys a sound plays on are shown (#702): a color of their own, and always a sign too, as colors alone do not
 * tell them apart for everyone. Each color is dark enough by day, and light enough by night, for the sign and the number
 * drawn on it ([on]).
 */
internal enum class GroupLook(val group: PieceGroup, private val day: Int, private val night: Int, @DrawableRes val sign: Int, @StringRes val label: Int) {
    LETTERS(PieceGroup.LETTERS, 0xFF5B4FC7.toInt(), 0xFFCFBCFF.toInt(), R.drawable.ic_group_letters, R.string.my_sounds_group_letters),
    SPACE(PieceGroup.SPACE, 0xFF00796B.toInt(), 0xFF6FD8C8.toInt(), R.drawable.ic_key_space, R.string.my_sounds_group_space),
    ENTER(PieceGroup.ENTER, 0xFF8F6200.toInt(), 0xFFF2C14E.toInt(), R.drawable.ic_key_enter, R.string.my_sounds_group_enter),
    DELETE(PieceGroup.DELETE, 0xFFB0246A.toInt(), 0xFFFF9DC4.toInt(), R.drawable.ic_key_backspace, R.string.my_sounds_group_delete);

    fun color(dark: Boolean): Int = if (dark) night else day

    fun icon(ctx: Context): Drawable = checkNotNull(ctx.getDrawable(sign)).mutate()

    companion object {
        fun of(group: PieceGroup): GroupLook = entries.first { it.group == group }

        /** What is drawn on a group's color. */
        fun on(dark: Boolean): Int = if (dark) 0xFF1B1B1F.toInt() else 0xFFFFFFFF.toInt()

        /** Whether [ink], a page's text color, is that of a dark page. */
        fun dark(ink: Int): Boolean = ColorUtils.calculateLuminance(ink) > 0.5
    }
}
