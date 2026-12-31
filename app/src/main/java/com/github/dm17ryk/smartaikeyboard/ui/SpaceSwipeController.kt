package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Свайп по пробелу с подтверждением на отпускании:
 * - MOVE: только визуальное превью (никакой смены языка)
 * - UP/CANCEL: финально решаем -1/0/+1 и вызываем onSwitchLang один раз
 *
 * Бабл показывается ТОЛЬКО после того, как движение стало свайпом (превысило порог и доминирует по X).
 *
 * Направление:
 *  - ВПРАВО  => prev (step = -1)
 *  - ВЛЕВО   => next (step = +1)
 */
class SpaceSwipeController(
    private val spaceView: View,
    private val langBubble: LangSwipeBubble,
    private val peekProvider: () -> Triple<String, String, String>?,
    private val onSwitchLang: (Int) -> Unit,
    /**
     * Types a space. A plain tap passes where it went down ([tapTouch], #304) and how long it was held
     * (ms); a hold that types a space on release passes neither.
     */
    private val onSendSpace: (touch: Touch?, holdMs: Long?) -> Unit,
    /**
     * The width of a letter key's cell in px (a full row's width over its letters, as KeyGeometry
     * counts key widths): the unit of the tap's touch point; 0 when not known.
     */
    private val letterWidthPx: () -> Int = { 0 },
    /** Plays a gesture vibration ([HapticFeedbackConstants]); the keyboard decides whether it may. */
    private val feedback: (View, Int) -> Unit = { v, kind -> v.performHapticFeedback(kind) },
    /** One arrow per step after a hold. Null turns off both axes. */
    private val onMoveCursor: ((SpecialKey) -> Unit)? = null,
    /** The slide that moves the cursor one line: about one key row. */
    private val cursorLinePx: Int,
    /** Read when the hold starts: the field has lines, so a vertical slide moves between them. */
    private val cursorLines: () -> Boolean = { true },
    /** How long a press is held before it is a hold (#39), in ms; read when each press starts. */
    private val longPressMs: () -> Long = { KeyboardStyle.DEFAULT_LONG_PRESS_MS.toLong() },
    /** A finger went down on the space bar: a space may follow (#1177). */
    private val onDown: () -> Unit = {},
    private val onSpaceLabelOffset: (Float) -> Unit,
    private val onSpaceLabelReset: () -> Unit,
    private val startSwipeThresholdPx: Int = dp(spaceView, 6f),
    private val switchThresholdPx: Int = dp(spaceView, 48f),
    private val cursorStepPx: Int = dp(spaceView, 11f),
) {
    private var cursor: SpaceCursor? = null
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var totalDx = 0f
    /** Where the press went down on the space bar ([tapTouch]) and when (MotionEvent.eventTime). */
    private var downTouch: Touch? = null
    private var downAt = 0L
    private var swiping = false
    private var finished = false // гарантируем 1 завершение на жест

    // Добавлены поля для управления тактильной отдачей
    private var longTriggered = false
    private val longPressRunnable = Runnable {
        longTriggered = true
        feedback(spaceView, HapticFeedbackConstants.LONG_PRESS)
        if (onMoveCursor != null && !swiping) {
            cursor = SpaceCursor(lastX, lastY, cursorStepPx, cursorLinePx, lines = cursorLines())
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attach() {
        spaceView.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    finished = false
                    v.isPressed = true // sinks the keycap
                    onDown()
                    downX = e.rawX
                    downY = e.rawY
                    downTouch = tapTouch(e.x, e.y, v.width, v.height, letterWidthPx())
                    downAt = e.eventTime
                    lastX = e.rawX
                    lastY = e.rawY
                    cursor = null
                    totalDx = 0f
                    swiping = false
                    // Сброс флага и вибрация при коротком нажатии
                    longTriggered = false
                    // The press vibration comes from the keycap (KeyHaptics).
                    // Запуск таймера для вибрации долгого нажатия
                    spaceView.postDelayed(longPressRunnable, longPressMs())
                    // ВАЖНО: на DOWN бабл НЕ показываем
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (finished) return@setOnTouchListener true

                    lastX = e.rawX
                    lastY = e.rawY

                    cursor?.let { held ->
                        held.move(lastX, lastY) { key ->
                            feedback(v, HapticFeedbackConstants.CLOCK_TICK)
                            onMoveCursor?.invoke(key)
                        }
                        return@setOnTouchListener true
                    }

                    // Решаем, это "наш" горизонтальный свайп?
                    val dx = lastX - downX
                    val dy = lastY - downY
                    if (!swiping && abs(dx) > abs(dy) && abs(dx) >= startSwipeThresholdPx) {
                        swiping = true
                        if (!longTriggered) {
                            // Отменяем вибрацию долгого нажатия, т.к. жест стал свайпом
                            spaceView.removeCallbacks(longPressRunnable)
                        }
                        // Теперь, когда жест стал свайпом — показываем бабл и заполняем его
                        peekProvider.invoke()?.let { (prev, cur, next) ->
                            langBubble.setLabels(prev, cur, next) // без стрелок
                        } ?: langBubble.setLabels("", "", "")
                        langBubble.showAboveCentered(v)
                    }

                    if (swiping) {
                        totalDx = dx

                        // 1) Сдвиг подписи языка на пробеле (безопасно)
                        try { onSpaceLabelOffset(dx) } catch (_: Throwable) { /* no-op */ }

                        // 2) "Прокрутка" в бабле — визуально доводим соседний язык к центру у порога
                        val bubbleWidth = v.rootView.width.takeIf { it > 0 }?.toFloat()
                            ?: v.resources.displayMetrics.widthPixels.toFloat()
                        val slotWidth = bubbleWidth / 3f
                        val progress = (dx / switchThresholdPx).coerceIn(-1f, 1f)
                        val translatePx = progress * slotWidth
                        langBubble.offsetCenter(translatePx)
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    if (finished) return@setOnTouchListener true
                    finished = true
                    // Отменяем отложенную вибрацию (если ещё не сработала)
                    spaceView.removeCallbacks(longPressRunnable)

                    if (langBubble.isShowing) langBubble.dismiss()
                    try { onSpaceLabelReset() } catch (_: Throwable) { /* no-op */ }

                    val held = cursor
                    if (held != null) {
                        // A hold without sliding is still a space.
                        if (held.spaceOnRelease && e.actionMasked == MotionEvent.ACTION_UP) onSendSpace(null, null)
                    } else if (swiping) {
                        val step = when {
                            totalDx >= switchThresholdPx -> -1   // вправо => prev
                            totalDx <= -switchThresholdPx -> +1  // влево => next
                            else -> 0
                        }
                        if (step != 0 && !longTriggered) {
                            // Короткая вибрация на отпускании после свайпа
                            feedback(v, HapticFeedbackConstants.KEYBOARD_TAP)
                        }
                        if (step != 0) {
                            // ВАЖНО: откладываем смену языка в очередь UI, чтобы не ребилдить layout в середине dispatch'а
                            spaceView.post { onSwitchLang(step) }
                        }
                        // step == 0 → остались на текущем, ничего не делаем
                    } else if (longTriggered || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                        // A long hold with the cursor slide turned off, or a gesture the system took
                        // over, is still a space, but not a tap: keep it out of the tap measurements (#304).
                        onSendSpace(null, null)
                    } else {
                        // Не было свайпа → обычный пробел
                        onSendSpace(downTouch, e.eventTime - downAt)
                    }
                    true
                }

                else -> false
            }
        }
    }

    companion object {
        /**
         * Where a press at ([x], [y]) on a space bar [width] x [height] px landed, from the bar's centre,
         * in letter-key widths ([letterWidth] px): x to the right, y down, as a letter key's touch
         * (#304). Null when a size is not known yet.
         */
        fun tapTouch(x: Float, y: Float, width: Int, height: Int, letterWidth: Int): Touch? {
            if (width <= 0 || height <= 0 || letterWidth <= 0) return null
            return Touch((x - width / 2f) / letterWidth, (y - height / 2f) / letterWidth)
        }

        private fun dp(view: View, value: Float): Int =
            (value * view.resources.displayMetrics.density).roundToInt()
    }
}
