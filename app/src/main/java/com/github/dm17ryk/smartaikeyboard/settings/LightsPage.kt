package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.PressColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.PressFrom

// The Lights page (#161): the legend backlight, the RGB effects, and reflections with the pressed-key color (#48).

fun lightsPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val start = host.style
    fun set(change: (LightingStyle) -> LightingStyle) = host.update(host.style.copy(lighting = change(host.style.lighting)))

    val previews = mutableListOf<Pair<LightPreviewView, LightEffect>>()
    val cards = LightEffect.entries.map { effect -> ctx.lightCard(effect, host, previews) }
    val backlightSlider = ctx.slider(R.string.lights_backlight_brightness, LightingStyle.PCT_RANGE, start.lighting.backlightPct, "%") { v ->
        set { it.copy(backlightPct = v) }
    }
    val functionSlider = ctx.slider(R.string.lights_function_legends, LightingStyle.PCT_RANGE, start.lighting.functionLegendPct, "%") { v ->
        set { it.copy(functionLegendPct = v) }
    }
    val lightSlider = ctx.slider(R.string.lights_light_brightness, KeyboardStyle.LIGHT_RANGE, start.lightPct, "%") {
        host.update(host.style.copy(lightPct = it))
    }
    // Only for an effect that moves (#51); the cards above show the speed at once.
    val speedSlider = ctx.slider(R.string.lights_effect_speed, KeyboardStyle.LIGHT_SPEED_RANGE, start.lightSpeedPct, "%", step = KeyboardStyle.LIGHT_SPEED_STEP) {
        host.update(host.style.copy(lightSpeedPct = it))
    }

    val strength = ctx.slider(R.string.lights_reflection_strength, LightingStyle.PCT_RANGE, start.lighting.reflectionPct, "%") { v -> set { it.copy(reflectionPct = v) } }
    val swatches = SwatchGridView(ctx, PressColors.SWATCHES, PressColors.SWATCH_NAMES) { i -> set { it.copy(pressSwatch = i, pressFrom = PressFrom.SWATCH) } }
    // The accent and the app color are alternatives to the swatches: turning one on turns the other off,
    // and turning it off goes back to the swatch.
    fun from(source: PressFrom, on: Boolean) = set {
        when {
            on -> it.copy(pressFrom = source)
            it.pressFrom == source -> it.copy(pressFrom = PressFrom.SWATCH)
            else -> it
        }
    }
    val accentSwitch = ctx.switch(R.string.lights_use_accent, start.lighting.pressFrom == PressFrom.ACCENT) { from(PressFrom.ACCENT, it) }
    val appSwitch = ctx.switch(R.string.lights_use_app_color, start.lighting.pressFrom == PressFrom.APP) { from(PressFrom.APP, it) }
    val shiftSwitch = ctx.switch(R.string.lights_keep_shift, start.lighting.keepShiftLit) { on -> set { it.copy(keepShiftLit = on) } }
    val pressGroup = listOf<View>(swatches, accentSwitch, appSwitch, shiftSwitch)

    val root = ctx.column {
        addView(ctx.section(R.string.lights_section_backlight))
        addView(backlightSlider)
        addView(ctx.note(R.string.lights_backlight_note))
        addView(functionSlider)
        addView(ctx.note(R.string.lights_function_note))

        addView(ctx.section(R.string.lights_section_rgb))
        addView(ctx.twoColumns(cards))
        addView(lightSlider)
        addView(speedSlider)

        addView(ctx.section(R.string.lights_section_reflections))
        addView(ctx.switch(R.string.lights_reflections, start.lighting.reflections) { on -> set { it.copy(reflections = on) } })
        addView(strength)
        addView(ctx.switch(R.string.lights_color_pressed, start.lighting.pressColor) { on -> set { it.copy(pressColor = on) } })
        addView(ctx.subheading(R.string.lights_pressed_color_heading))
        addView(swatches, LinearLayout.LayoutParams(MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(accentSwitch)
        addView(appSwitch)
        addView(shiftSwitch)
        addView(ctx.note(R.string.lights_reflections_note))
    }

    // The sliders follow the style too, so they stay true if it changes from elsewhere.
    fun sync(s: KeyboardStyle) {
        val l = s.lighting
        previews.forEach { (v, e) -> v.theme = s.theme; v.chosen = e == s.lights; v.speedPct = s.lightSpeedPct }
        backlightSlider.setSlider(l.backlightPct)
        functionSlider.setSlider(l.functionLegendPct)
        lightSlider.setSlider(s.lightPct)
        speedSlider.setSlider(s.lightSpeedPct)
        speedSlider.visibility = if (s.lights.moves) View.VISIBLE else View.GONE
        strength.setSlider(l.reflectionPct)
        strength.setEnabledAll(l.reflections)
        pressGroup.forEach { it.setEnabledAll(l.pressColor) }
        swatches.ringColor = s.theme.accent.top
        swatches.chosen = if (l.pressFrom == PressFrom.SWATCH) l.pressSwatch else -1
        // A switch calls its listener only on a real change, so this does not loop back.
        accentSwitch.isChecked = l.pressFrom == PressFrom.ACCENT
        appSwitch.isChecked = l.pressFrom == PressFrom.APP
    }
    sync(host.style)
    return PageContent(root) { s -> sync(s) }
}

/** Enables or greys out a setting together with everything inside it. */
private fun View.setEnabledAll(on: Boolean) {
    isEnabled = on
    alpha = if (on) 1f else DISABLED_ALPHA
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).isEnabled = on
}

private const val DISABLED_ALPHA = 0.45f

/** An effect card animating its own effect. */
private fun Context.lightCard(effect: LightEffect, host: SettingsHost, previews: MutableList<Pair<LightPreviewView, LightEffect>>): View {
    val preview = LightPreviewView(this, effect).apply {
        theme = host.style.theme
        chosen = effect == host.style.lights
    }
    previews += preview to effect
    return column {
        addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, dp(64)))
        addView(TextView(context).apply {
            text = effect.label(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPaddingRelative(dp(4), dp(4), 0, dp(6))
        })
        contentDescription = effect.label(context)
        setOnClickListener { host.update(host.style.copy(lights = effect)) }
    }
}
