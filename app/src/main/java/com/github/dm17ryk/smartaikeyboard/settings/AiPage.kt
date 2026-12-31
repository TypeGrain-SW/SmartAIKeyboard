package com.github.dm17ryk.smartaikeyboard.settings

import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.LlmModel
import com.github.dm17ryk.smartaikeyboard.llm.ModelCheck
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.ModelStore
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.llm.StylePrompt

/**
 * On-device AI (#131): whether this phone can run the model, the model in use (#341: the default or one
 * of the user's own, chosen on Models), and a Try it box that runs a style or translation on it exactly
 * as the keyboard panel will (#127): the same file, chat format and context ([ModelRegistry.runOf]).
 * The default's Download and Delete are on its card on Models.
 */
fun aiPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val store = ModelStore(ctx)
    val registry = ModelRegistry(ctx)
    val client = LlmClient(ctx)

    val phone = ctx.note(R.string.ai_checking_phone)
    val modelTitle = TextView(ctx).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f) }
    // English data with numbers: kept left to right on a right-to-left screen, as on the Models cards.
    val modelInfo = ctx.dataLine("")
    /** The backend the model process last loaded the model [deviceOf] on ("HTP0"); empty until it is known. */
    var lastDevice = ""
    var deviceOf: String? = null
    var requestId = 0
    var running = false

    val input = EditText(ctx).typedText().apply {
        setText(ctx.getString(R.string.ai_try_sample))
        minLines = 2
    }
    val styles = Style.entries
    val styleSpinner = Spinner(ctx).apply {
        adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, styles.map { it.label(ctx) })
        setSelection(styles.indexOf(Style.GEN_Z))
    }
    // The language names the model's prompt is given (always English, whatever the screen's language);
    // the first, "Same language", is not sent. The spinner shows them in the screen's language.
    val targets = listOf("Same language", "English", "Russian", "Hebrew")
    val targetLabels = intArrayOf(R.string.ai_lang_same, R.string.ai_lang_english, R.string.ai_lang_russian, R.string.ai_lang_hebrew)
    val targetSpinner = Spinner(ctx).apply {
        adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, targetLabels.map { ctx.getString(it) })
    }
    var device = NativeLlm.Device.AUTO
    val deviceRow = ctx.choiceRow(
        intArrayOf(R.string.ai_device_auto, R.string.ai_device_npu, R.string.ai_device_gpu, R.string.ai_device_cpu), 0,
    ) { device = NativeLlm.Device.entries[it] }
    val output = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setTextIsSelectable(true)
        setPadding(0, ctx.dp(8), 0, ctx.dp(4))
    }
    val info = ctx.note("")
    val run = ctx.button(R.string.ai_run) {}
    val stop = ctx.button(R.string.ai_stop) { client.cancel(requestId) }

    fun showModel() {
        // The model the keyboard runs now: the chosen one while its file is there, else the default.
        val entry = registry.active()
        val ready = registry.ready(entry)
        val defaultState = store.state(LlmModel.GEMMA4_E4B)
        val lines = modelInUseLines(ctx, entry, modelReadiness(ctx, entry, ready, defaultState), if (deviceOf == entry.id) lastDevice else "")
        modelTitle.text = lines.first()
        modelInfo.text = lines.drop(1).joinToString("\n")
        run.isEnabled = ready && !running
        stop.isEnabled = running
        // The default's download ended while it shows here: the one check Models and Downloads share,
        // never two reads of the gigabytes at once.
        if (entry.builtIn) {
            ModelCheck.whenChecking(store, defaultState, LlmModel.GEMMA4_E4B) { ok ->
                ctx.runOnUiThread { if (ok) showModel() else modelInfo.text = ctx.getString(R.string.models_damaged_default) }
            }
        }
    }

    run.setOnClickListener {
        val text = input.text.toString()
        if (text.isBlank()) return@setOnClickListener
        val style = styles[styleSpinner.selectedItemPosition]
        val target = targetSpinner.selectedItemPosition.takeIf { it > 0 }?.let { targets[it] }
        // Read once per run, as the panel does: the file, chat format and context it would use.
        val model = registry.activeRun()
        val runOn = device
        val prompt = StylePrompt.prompt(model.format, style, target, text)
        val answer = StringBuilder()
        var loadNote = ""
        output.text = ""
        info.text = ctx.getString(R.string.ai_starting, model.entry.displayName)
        running = true
        showModel()
        requestId = client.generate(model.path, runOn, prompt, maxTokens = 256, temperature = 0.7f, contextTokens = model.contextTokens,
            listener = object : LlmClient.Listener {
                override fun onLoading() { info.text = ctx.getString(R.string.ai_loading, model.entry.displayName) }
                override fun onLoaded(device: String, millis: Long) {
                    lastDevice = device
                    deviceOf = model.entry.id
                    loadNote = " · " + ctx.getString(R.string.ai_loaded_in, millis / 1000.0)
                    info.text = tryItInfo(ctx, model.entry, device, loadNote)
                }
                override fun onPiece(text: String) {
                    answer.append(text)
                    output.text = model.format.clean(answer.toString())
                }
                override fun onDone(stats: NativeLlm.Stats?) {
                    running = false
                    showModel()
                    client.status { s ->
                        if (s.loadedDevice.isNotEmpty()) {
                            lastDevice = s.loadedDevice
                            deviceOf = model.entry.id
                        }
                        val answerNote = stats?.let {
                            " · " + ctx.getString(R.string.ai_answer_in, (it.promptMs + it.outputMs) / 1000.0, it.outputPerSecond)
                        }.orEmpty()
                        info.text = tryItInfo(ctx, model.entry, s.loadedDevice, loadNote + answerNote)
                        showModel()
                    }
                }
                override fun onError(message: String) {
                    running = false
                    showModel()
                    info.text = message
                }

                /** Why there is no answer, in the page's language (#775). */
                override fun onError(failure: LlmFailure) = onError(failure.text(ctx))

                /**
                 * An experiment's failure stays here (#342 review): the keyboard's model is left as it is.
                 * The panel asks for Auto with its own limits and falls back on its own failures.
                 */
                override fun onModelFailed(failure: LlmFailure) = onError(tryItFailure(ctx, model.entry, runOn, failure.text(ctx)))

                override fun onHot() = onError(ctx.getString(R.string.ai_error_hot))
            })
    }

    val root = ctx.column {
        addView(ctx.section(R.string.page_ai))
        addView(ctx.note(R.string.ai_intro))
        addView(phone)
        addView(ctx.section(R.string.page_model))
        addView(modelTitle)
        addView(modelInfo)
        // Models (#327, #341): the default (its Download and Delete), your own, the catalogue, and Use.
        addView(
            ctx.navRow(SettingsPage.MODELS.glyph, ctx.getString(R.string.ai_change_model), ctx.getString(R.string.ai_change_model_desc)) {
                host.open(SettingsPage.MODELS)
            },
            navRowParams(ctx),
        )
        addView(ctx.section(R.string.ai_try_it))
        addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.subheading(R.string.ai_style))
        addView(styleSpinner)
        addView(ctx.subheading(R.string.ai_language))
        addView(targetSpinner)
        addView(ctx.subheading(R.string.ai_run_on))
        addView(deviceRow)
        addView(ctx.row(run, stop))
        addView(output)
        addView(info)
        addView(ctx.translatePacksSection())
    }

    val poll = object : Runnable {
        override fun run() {
            showModel()
            root.postDelayed(this, POLL_MS)
        }
    }
    root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            poll.run()
            client.status { s ->
                // What the model process holds now: the model in use, as Use on Models unloads the one before.
                if (s.loadedDevice.isNotEmpty()) {
                    lastDevice = s.loadedDevice
                    deviceOf = registry.active().id
                    showModel()
                }
                phone.text = if (s.available) {
                    ctx.getString(R.string.ai_this_phone, describeDevices(s.devices))
                } else {
                    cannotRunText(ctx) ?: ctx.getString(R.string.ai_cannot_run)
                }
            }
        }

        override fun onViewDetachedFromWindow(v: View) {
            root.removeCallbacks(poll)
            if (running) client.cancel(requestId)
            client.close()
        }
    })
    return PageContent(root)
}

/** "NPU (HTP0), GPU (GPUOpenCL), CPU" from the backend list "name<TAB>description". */
internal fun describeDevices(devices: List<String>): String {
    val names = devices.map { it.substringBefore('\t') }
    val parts = mutableListOf<String>()
    names.filter { it.startsWith("HTP") }.takeIf { it.isNotEmpty() }?.let { parts += "NPU (${it.joinToString()})" }
    names.filter { !it.startsWith("HTP") && it != "CPU" }.takeIf { it.isNotEmpty() }?.let { parts += "GPU (${it.joinToString()})" }
    parts += "CPU"
    return parts.joinToString(", ")
}

private const val POLL_MS = 1000L
