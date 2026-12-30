package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.graphics.Bitmap

/** A background that is drawn from a picture, which may be ready only later (#1084). */
interface PicturedGround {
    /** The picture drawn at the present bounds, scaled to fill them; null while there is none. */
    val picture: Bitmap?

    /** The color along the lower edge while there is no [picture]. */
    val plainEdge: Int
}
