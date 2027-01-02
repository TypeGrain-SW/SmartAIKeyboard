package com.github.dm17ryk.smartaikeyboard.voice.own

import android.content.Context
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.settings.SettingsHost
import com.github.dm17ryk.smartaikeyboard.settings.button
import com.github.dm17ryk.smartaikeyboard.settings.choiceRow
import com.github.dm17ryk.smartaikeyboard.settings.column
import com.github.dm17ryk.smartaikeyboard.settings.note
import com.github.dm17ryk.smartaikeyboard.settings.section
import com.github.dm17ryk.smartaikeyboard.settings.statusLine
import com.github.dm17ryk.smartaikeyboard.voice.SpeechService
import java.util.concurrent.Executors

/**
 * Own speech recognition, to be tried on a phone (#998). Only the debug build has this file; the release and
 * Play builds have the stand-in of src/notDebug, where only the choice in Settings > Voice typing counts ([OwnVoice]).
 * A choice made here goes before that one, and its numbers go to the log. Its text is English, like the rest of the
 * Debug page.
 */
object OwnSpeechTry {
    internal enum class Choice(val label: String, val model: SpeechModel?) {
        OFF("Off", null),
        RUSSIAN_ENGLISH("Russian and English", SpeechModel.RUSSIAN_ENGLISH),
        RUSSIAN_ENGLISH_LIGHT("Russian and English, light", SpeechModel.RUSSIAN_ENGLISH_LIGHT),
        HEBREW("Hebrew", SpeechModel.HEBREW),
    }

    private const val KEY = "own_speech"
    private val main = Handler(Looper.getMainLooper())

    /** Reads the files' checksums for the row. */
    private val looks = Executors.newSingleThreadExecutor { r -> Thread(r, "own-speech-look").apply { isDaemon = true } }

    /** Where the numbers go: the keyboard's debug log. On the main thread. */
    private var log: (List<Pair<String, Any?>>) -> Unit = {}

    @Volatile
    private var last: RunNumbers? = null

    @Volatile
    private var unloadedMb: Long? = null

    private val meter = object : RunMeter {
        override fun memoryMb() = Debug.getPss() / 1024
        override fun now() = SystemClock.elapsedRealtime()

        override fun ran(numbers: RunNumbers) {
            last = numbers
            unloadedMb = null
            main.post { log(OwnSpeechReport.fields(numbers)) }
        }

        override fun unloaded(memoryMb: Long) {
            unloadedMb = memoryMb
            main.post { log(listOf("what" to "own_unloaded", "memory_mb" to memoryMb)) }
        }
    }

    init {
        OwnVoice.meter = meter
    }

    private fun prefs(context: Context) = context.getSharedPreferences(DebugPrefs.FILE, Context.MODE_PRIVATE)

    internal fun choice(context: Context): Choice =
        Choice.entries.firstOrNull { it.name == prefs(context).getString(KEY, null) } ?: Choice.OFF

    internal fun choose(context: Context, choice: Choice) {
        prefs(context).edit().putString(KEY, choice.name).apply()
        OwnVoice.release()
    }

    private fun model(context: Context, choice: Choice): OwnModel? = choice.model?.files(OwnVoice.folder(context))

    /** The model for [language] ("ru-RU"), when it was chosen. */
    internal fun modelFor(context: Context, language: String): OwnModel? =
        choice(context).takeIf { it.model in SpeechModel.of(language) }?.let { model(context, it) }

    /** Whether own recognition listens to [language]: chosen here, or in the settings with its model on the phone. */
    fun listensTo(context: Context, language: String): Boolean =
        modelFor(context, language) != null || OwnVoice.listensTo(context, language)

    /** The keyboard's speech service: [phone]'s own, with ours in front for the languages chosen. */
    fun service(
        context: Context,
        phone: SpeechService,
        hints: (language: String) -> Hints,
        log: (List<Pair<String, Any?>>) -> Unit,
    ): SpeechService {
        this.log = log
        return OwnVoice.service(context, phone, hints) { modelFor(context, it) ?: OwnVoice.modelFor(context, it) }
    }

    /** The keyboard is gone, and its log with it. */
    fun onDestroy() {
        log = {}
    }

    /** The row on the Debug page. */
    fun section(host: SettingsHost): View? {
        val ctx = host.activity
        val status = ctx.statusLine("")
        fun look() {
            val model = model(ctx, choice(ctx))
            if (model == null) {
                status.text = OwnSpeechReport.OFF
                return
            }
            status.text = OwnSpeechReport.LOOKING
            looks.execute {
                val text = OwnSpeechReport.text(OwnVoice.look(model), OwnVoice.engine(ctx).refusal(model), last, unloadedMb)
                ctx.runOnUiThread { if (model(ctx, choice(ctx)) == model) status.text = text }
            }
        }
        return ctx.column {
            addView(ctx.section(OwnSpeechReport.TITLE))
            addView(ctx.note(OwnSpeechReport.NOTE))
            addView(ctx.choiceRow(Choice.entries.map { it.label }, choice(ctx).ordinal) {
                choose(ctx, Choice.entries[it])
                look()
            })
            addView(status)
            addView(ctx.button("Look again") { look() })
            look()
        }
    }
}
