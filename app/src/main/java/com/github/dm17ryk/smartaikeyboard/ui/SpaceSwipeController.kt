package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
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
    private val onSendSpace: () -> Unit,
    /** Plays a gesture vibration ([HapticFeedbackConstants]); the keyboard decides whether it may. */
    private val feedback: (View, Int) -> Unit = { v, kind -> v.performHapticFeedback(kind) },
    /** One arrow per step after a hold. Null turns off both axes. */
    private val onMoveCursor: ((SpecialKey) -> Unit)? = null,
    /** The slide that moves the cursor one line: about one key row. */
    private val cursorLinePx: Int,
    /** Read when the hold starts: the field has lines, so a vertical slide moves between them. */
    private val cursorLines: () -> Boolean = { true },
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
    private var swiping = false
    private var finished = false // гарантируем 1 завершение на жест

    // Добавлены поля для управления тактильной отдачей
    private val longPressDelay = 300L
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
                    downX = e.rawX
                    downY = e.rawY
                    lastX = e.rawX
                    lastY = e.rawY
                    cursor = null
                    totalDx = 0f
                    swiping = false
                    // Сброс флага и вибрация при коротком нажатии
                    longTriggered = false
                    // The press vibration comes from the keycap (KeyHaptics).
                    // Запуск таймера для вибрации долгого нажатия
                    spaceView.postDelayed(longPressRunnable, longPressDelay)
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
                        if (held.spaceOnRelease && e.actionMasked == MotionEvent.ACTION_UP) onSendSpace()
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
                    } else {
                        // Не было свайпа → обычный пробел
                        onSendSpace()
                    }
                    true
                }

                else -> false
            }
        }
    }

    companion object {
        private fun dp(view: View, value: Float): Int =
            (value * view.resources.displayMetrics.density).roundToInt()
    }
}
