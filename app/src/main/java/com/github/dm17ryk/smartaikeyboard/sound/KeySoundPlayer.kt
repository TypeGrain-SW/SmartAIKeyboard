package com.github.dm17ryk.smartaikeyboard.sound

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.settings.SoundPrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.random.Random

/**
 * Plays the key sounds (#20), one player for the whole app (the keyboard and the settings preview).
 *
 * [SoundSynth] makes small WAV files in the cache on a background thread. Recorded packs load from
 * resources. Both preload into [SoundPool], so a key sounds within milliseconds of the touch
 * and the main thread never waits. Each press plays one of several takes at a slightly different pitch
 * and loudness. The settings are followed as they change; all state lives on the main thread.
 */
class KeySoundPlayer private constructor(context: Context) {

    private val app = context.applicationContext
    private val prefs = SoundPrefs(app)
    private val audio: AudioManager? = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "key-sounds").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    private val random = Random.Default

    /** The chosen sound profile. */
    var profile = prefs.effectiveProfile()
        private set
    private var volumePct = prefs.volumePct
    private var muteWhenSilent = prefs.muteWhenSilent

    private var pool: SoundPool? = null
    /** The audio usage [pool] plays with (see [usageFor]). */
    private var poolUsage = 0
    /** The profile whose sounds are in [pool]: set only once they were made and handed to it. */
    private var loadedProfile: SoundProfile? = null
    /** The profile and usage being made on the worker now, so a second request does not start it again. */
    private var making: Pair<SoundProfile, Int>? = null
    /** Bumped on each new request, so a late load of an older one is dropped. */
    private var generation = 0
    /** Sound ids of the loaded profile, by kind: one per take. */
    private var ids: Map<KeySound, IntArray> = emptyMap()
    private val ready = HashSet<Int>()
    private val lastTake = IntArray(KeySound.entries.size) { -1 }
    /** A sound the settings asked to hear before it was loaded: played as soon as it is. */
    private var pending: KeySound? = null

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            null, SoundPrefs.KEY_PROFILE, SoundPrefs.KEY_VOLUME, SoundPrefs.KEY_MUTE_SILENT,
            KeyboardStyle.SKIN, KeyboardStyle.THEME -> reload()
        }
    }

    init {
        prefs.listen(listener)
        prepare()
    }

    /** A [kind] key went [down] or came back up. */
    fun key(kind: KeySound, down: Boolean) {
        SoundRules.soundFor(profile, kind, down)?.let { play(it) }
    }

    /** Plays [kind] at [gain] of the volume, if the settings and the phone's ringer allow. */
    fun play(kind: KeySound, gain: Float = 1f) {
        if (!SoundRules.mayPlay(profile, volumePct, muteWhenSilent, muteWhenSilent && phoneSilent())) return
        val volume = SoundRules.volume(volumePct) * gain
        if (profile == SoundProfile.SYSTEM) {
            // The phone's click plays on the system stream, which silent and vibrate mode always mute
            // (see quietReason): skip the call that could not be heard.
            if (phoneSilent()) return
            audio?.playSoundEffect(systemEffect(kind), volume)
            return
        }
        val sample = if (profile == SoundProfile.PIGGY) PiggyPack.sample(kind) ?: return else kind
        val takes = ids[sample]
        if (takes == null) {
            prepare() // the sounds could not be made before (e.g. a full disk): try again
            return
        }
        val take = SoundRules.variant(random, takes.size, lastTake[sample.ordinal])
        lastTake[sample.ordinal] = take
        val id = takes[take]
        if (id !in ready) return
        val v = volume * SoundRules.gain(random)
        val rate = if (profile == SoundProfile.PIGGY) SoundRules.piggyRate(random) else SoundRules.rate(random)
        pool?.play(id, v, v, 1, 0, rate)
    }

    /** For the settings: plays [kind] of the chosen profile, waiting for it to load if it is new. */
    fun preview(kind: KeySound) {
        reload()
        val sample = if (profile == SoundProfile.PIGGY) PiggyPack.sample(kind) ?: return else kind
        val takes = ids[sample]
        if (profile.usesPool && (takes == null || takes.any { it !in ready })) pending = sample else play(sample)
    }

    /** Why a key would make no sound now, in the settings' words; null when it would sound. */
    fun quietReason(): String? = when {
        profile == SoundProfile.NONE && prefs.profile == null -> null // the Follow card explains the fallback
        profile == SoundProfile.NONE -> "Choose a sound above."
        volumePct == 0 -> "The volume is at 0%."
        muteWhenSilent && phoneSilent() -> "The phone is on silent or vibrate, so the keys are quiet."
        // The phone's own click plays on the system stream, which silent mode always mutes.
        profile == SoundProfile.SYSTEM && phoneSilent() -> "The phone click is quiet on silent or vibrate."
        else -> null
    }

    private fun phoneSilent(): Boolean = audio?.ringerMode?.let { it != AudioManager.RINGER_MODE_NORMAL } ?: false

    private fun reload() {
        val next = prefs.effectiveProfile()
        if (next != profile) {
            pending = null
            profile = next
        }
        volumePct = prefs.volumePct
        muteWhenSilent = prefs.muteWhenSilent
        prepare()
    }

    /**
     * Makes and loads the chosen profile's sounds, with the usage the silent-mode setting needs, if they
     * are not loaded or on their way yet; frees them when no sounds are needed.
     */
    private fun prepare() {
        val wanted = profile.takeIf { it.usesPool }
        if (wanted == null) {
            pending = null
            generation++
            making = null
            unloadAll()
            loadedProfile = null
            pool?.release()
            pool = null
            return
        }
        val usage = usageFor(muteWhenSilent)
        val request = wanted to usage
        if ((wanted == loadedProfile && usage == poolUsage && pool != null) || request == making) return
        // Another profile: its old sounds stop at once rather than play for the new one meanwhile.
        if (wanted != loadedProfile) {
            unloadAll()
            loadedProfile = null
        }
        val gen = ++generation
        if (wanted == SoundProfile.PIGGY) {
            making = null
            load(wanted, usage) { sp ->
                PiggyPack.takes.mapValues { (_, takes) -> IntArray(takes.size) { sp.load(app, takes[it], 1) } }
            }
            return
        }
        making = request
        worker.execute {
            val files = writeFiles(wanted)
            main.post {
                if (gen != generation) return@post
                making = null
                if (files.isNotEmpty()) load(wanted, usage) { sp ->
                    files.mapValues { (_, list) -> IntArray(list.size) { sp.load(list[it].path, 1) } }
                }
            }
        }
    }

    private fun unloadAll() {
        pool?.let { p -> ids.values.forEach { takes -> takes.forEach { p.unload(it) } } }
        ids = emptyMap()
        ready.clear()
        lastTake.fill(-1)
    }

    /** Hands the takes of [p] to a pool playing with [usage] (a new pool when the usage changed). */
    private inline fun load(p: SoundProfile, usage: Int, submit: (SoundPool) -> Map<KeySound, IntArray>) {
        unloadAll()
        if (pool == null || poolUsage != usage) {
            pool?.release()
            pool = newPool(usage)
            poolUsage = usage
        }
        val sp = pool ?: return
        ids = submit(sp)
        loadedProfile = p
    }

    private fun newPool(usage: Int): SoundPool = SoundPool.Builder()
        .setMaxStreams(MAX_STREAMS)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(usage)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
        .apply {
            // SoundPool calls back on the thread whose looper made it (here the main one), or on the
            // main looper; posting keeps every change to the state on the main thread either way.
            setOnLoadCompleteListener { pool, id, status -> main.post { loaded(pool, id, status) } }
        }

    private fun loaded(from: SoundPool, id: Int, status: Int) {
        if (from !== pool) return // a pool released since
        if (status != 0) {
            Log.w(TAG, "key sound $id did not load ($status)")
            return
        }
        ready += id
        val wanted = pending
        if (wanted != null && ids[wanted]?.all { it in ready } == true) {
            pending = null
            play(wanted)
        }
    }

    /** Makes the WAV files of [p] that are not in the cache yet (on the worker thread). */
    private fun writeFiles(p: SoundProfile): Map<KeySound, List<File>> {
        val root = File(app.cacheDir, CACHE_DIR)
        val dir = File(root, "v$SYNTH_VERSION/${p.name.lowercase()}")
        val out = mutableMapOf<KeySound, List<File>>()
        try {
            // Sounds of an older version of the code are made again: drop them.
            root.listFiles()?.filter { it.name != "v$SYNTH_VERSION" }?.forEach { it.deleteRecursively() }
            dir.mkdirs()
            for (kind in KeySound.entries) {
                val takes = (0 until SoundRules.VARIANTS).mapNotNull { v ->
                    val file = File(dir, "${kind.name.lowercase()}_$v.wav")
                    if (file.length() > 0) return@mapNotNull file
                    val samples = SoundSynth.render(p, kind, v) ?: return@mapNotNull null
                    val tmp = File(dir, file.name + ".tmp")
                    tmp.writeBytes(Wav.encode(samples))
                    if (tmp.renameTo(file)) file else null
                }
                if (takes.isNotEmpty()) out[kind] = takes
            }
        } catch (e: IOException) {
            Log.w(TAG, "key sounds of $p not written", e)
        }
        return out
    }

    companion object {
        private const val TAG = "KeySounds"
        private const val MAX_STREAMS = 8
        private const val CACHE_DIR = "key_sounds"
        /** Raise when [SoundSynth] changes, so the cached files are made again. */
        private const val SYNTH_VERSION = 1

        @SuppressLint("StaticFieldLeak") // the application context only
        @Volatile private var instance: KeySoundPlayer? = null

        /** The app's player; call it on the main thread. */
        fun get(context: Context): KeySoundPlayer =
            instance ?: synchronized(this) { instance ?: KeySoundPlayer(context).also { instance = it } }

        /** A player of its own, for tests: the app's one may still follow an earlier test's application. */
        @VisibleForTesting
        internal fun detached(context: Context): KeySoundPlayer = KeySoundPlayer(context)

        /**
         * The audio usage of the key sounds. With "Mute when the phone is silent" on: assistance
         * sonification, which Android plays on the system stream (the touch sounds' volume); silent and
         * vibrate mode mute that stream, and [play] checks the ringer too. With it off the user wants the
         * keys heard on silent as well, so they play as a game sound, on the media stream, which the
         * ringer mode does not mute (at the media volume).
         */
        fun usageFor(muteWhenSilent: Boolean): Int =
            if (muteWhenSilent) AudioAttributes.USAGE_ASSISTANCE_SONIFICATION else AudioAttributes.USAGE_GAME

        /** The phone's own click for [kind] (the "Phone click" profile). */
        fun systemEffect(kind: KeySound): Int = when (kind) {
            KeySound.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
            KeySound.DELETE -> AudioManager.FX_KEYPRESS_DELETE
            KeySound.ENTER -> AudioManager.FX_KEYPRESS_RETURN
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }
    }
}
