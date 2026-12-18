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
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.settings.SoundPrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import java.io.File
import java.util.concurrent.Executors
import kotlin.random.Random

/**
 * Plays the key sounds (#20), one player for the whole app (the keyboard and the settings preview).
 *
 * The sound is the user's pack, or with Follow the skin the pack of the skin worn (#529, [SoundChoice]). A
 * built-in pack is rendered once by [BuiltInPacks] on a background thread into the cache (WAV files and
 * their manifest); the user's own packs (#542, [UserPacks]) are already in their folders. Every pack is
 * read through its manifest and preloaded into a [SoundPool], so a key
 * sounds within milliseconds of the touch and the main thread never waits. Each press plays one of several
 * takes at a slightly different pitch and loudness ([SoundRules.press]). The settings and the skin are
 * followed as they change; all state lives on the main thread.
 */
class KeySoundPlayer private constructor(private val app: Context) {

    private val prefs = SoundPrefs(app)
    private val stylePrefs = app.getSharedPreferences(StylePrefs.FILE, Context.MODE_PRIVATE)
    private val audio: AudioManager? = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "key-sounds").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    private val random = Random.Default

    /** The sound chosen in the settings: Follow the skin or a pack id. */
    var choice = prefs.choice
        private set
    /** The skin worn now (its id), or null. */
    var skin: String? = wornSkin()
        private set
    /** The user's own pack that plays (#542), by its id; null when a built-in sound plays ([profile]). */
    var mine: String? = SoundChoice.mine(choice)
        private set
    /** What plays of the built-in sounds: the chosen pack, or the worn skin's; None while [mine] plays. */
    var profile = if (mine != null) SoundProfile.NONE else SoundChoice.resolve(choice, skin)
        private set
    /** Bumped when an own pack is saved again ([packChanged]), so its new sounds are loaded. */
    private var mineRev = 0
    private var volumePct = prefs.volumePct
    private var muteWhenSilent = prefs.muteWhenSilent

    private var pool: SoundPool? = null
    /** The audio usage [pool] plays with (see [usageFor]). */
    private var poolUsage = 0
    /** The pack in [pool] (see [packKey]): set only once it was made and handed to it. */
    private var loadedKey: String? = null
    /** The pack in [pool]: its gains and spreads shape each press. */
    private var loadedPack: SoundPack? = null
    /** The pack and usage being made on the worker now, so a second request does not start it again. */
    private var making: Pair<String, Int>? = null
    /** Bumped on each new request, so a late load of an older one is dropped. */
    private var generation = 0
    /** Sound ids of the loaded pack, by kind: one per take (a kind the pack leaves out shares the letter's). */
    private var ids: Map<KeySound, IntArray> = emptyMap()
    private val ready = HashSet<Int>()
    private val lastTake = IntArray(KeySound.entries.size) { -1 }
    /** A sound the settings asked to hear before it was loaded: played as soon as it is. */
    private var pending: KeySound? = null

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> reload() }
    /** The skin or its theme changed: with Follow the skin, so may the sound. */
    private val styleListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == KeyboardStyle.SKIN || key == KeyboardStyle.THEME) reload()
    }

    init {
        prefs.listen(listener)
        stylePrefs.registerOnSharedPreferenceChangeListener(styleListener)
        prepare()
    }

    /** A [kind] key went [down] or came back up. */
    fun key(kind: KeySound, down: Boolean) {
        // An own pack (#542) sounds as a key goes down only: it has no key-up sound.
        val sound = if (mine != null) kind.takeIf { down } else SoundRules.soundFor(profile, kind, down)
        sound?.let { play(it) }
    }

    /** Plays [kind] at [gain] of the volume, if the settings and the phone's ringer allow. */
    fun play(kind: KeySound, gain: Float = 1f) {
        val chosen = mine != null || profile != SoundProfile.NONE
        if (!SoundRules.mayPlay(chosen, volumePct, muteWhenSilent, muteWhenSilent && phoneSilent())) return
        val volume = SoundRules.volume(volumePct) * gain
        if (mine == null && profile == SoundProfile.SYSTEM) {
            // The phone's click plays on the system stream, which silent and vibrate mode always mute
            // (see quietReason): skip the call that could not be heard.
            if (phoneSilent()) return
            audio?.playSoundEffect(systemEffect(kind), volume)
            return
        }
        val pack = loadedPack
        val takes = ids[kind]
        if (pack == null || takes == null) {
            if (pack == null) prepare() // the sounds could not be made before (e.g. a full disk): try again
            return
        }
        val sound = pack.soundFor(kind) ?: return
        val press = SoundRules.press(random, pack, sound, lastTake[kind.ordinal], volume)
        lastTake[kind.ordinal] = press.take
        val id = takes[press.take]
        if (id !in ready) return
        pool?.play(id, press.volume, press.volume, 1, 0, press.rate)
    }

    /** For the settings: plays [kind] of the chosen sound, waiting for it to load if it is new. */
    fun preview(kind: KeySound) {
        reload()
        val takes = ids[kind]
        val fromPack = mine != null || profile.synthesized
        if (fromPack && (takes == null || takes.any { it !in ready })) pending = kind else play(kind)
    }

    /**
     * One of the user's own packs (#542) was saved, renamed or deleted: the one that plays is read again
     * (the keyboard and the settings share this player, so the keys play the new sounds at once).
     */
    fun packChanged() {
        mineRev++
        reload()
    }

    /** Why a key would make no sound now, as a string of the settings; null when it would sound. */
    @StringRes
    fun quietReason(): Int? = when {
        mine == null && profile == SoundProfile.NONE && choice == SoundChoice.FOLLOW_SKIN -> R.string.sound_quiet_no_skin
        mine == null && profile == SoundProfile.NONE -> R.string.sound_quiet_choose
        volumePct == 0 -> R.string.sound_quiet_volume
        muteWhenSilent && phoneSilent() -> R.string.sound_quiet_silent
        // The phone's own click plays on the system stream, which silent mode always mutes.
        mine == null && profile == SoundProfile.SYSTEM && phoneSilent() -> R.string.sound_quiet_phone_click
        else -> null
    }

    private fun phoneSilent(): Boolean = audio?.ringerMode?.let { it != AudioManager.RINGER_MODE_NORMAL } ?: false

    private fun wornSkin(): String? =
        SoundChoice.wornSkin(stylePrefs.getString(KeyboardStyle.SKIN, null), stylePrefs.getString(KeyboardStyle.THEME, null))

    private fun reload() {
        choice = prefs.choice
        skin = wornSkin()
        mine = SoundChoice.mine(choice)
        profile = if (mine != null) SoundProfile.NONE else SoundChoice.resolve(choice, skin)
        volumePct = prefs.volumePct
        muteWhenSilent = prefs.muteWhenSilent
        prepare()
    }

    /**
     * Makes and loads the pack that plays ([mine], or [profile]'s), with the usage the silent-mode setting
     * needs, if it is not loaded or on its way yet; frees the sounds when none are needed.
     */
    private fun prepare() {
        val own = mine
        val builtIn = profile.takeIf { own == null && it.synthesized }
        // A pack is known by its id; an own pack also by how often packs were saved since, so a pack saved
        // again under the same id is loaded again.
        val key = own?.let { "$it#$mineRev" } ?: builtIn?.let(BuiltInPacks::id)
        if (key == null) {
            generation++
            making = null
            freeAll()
            return
        }
        val usage = usageFor(muteWhenSilent)
        val request = key to usage
        if ((key == loadedKey && usage == poolUsage && pool != null) || request == making) return
        // Another pack: its old sounds stop at once rather than play for the new one meanwhile.
        if (key != loadedKey) {
            unloadAll()
            loadedKey = null
            loadedPack = null
        }
        val gen = ++generation
        making = request
        worker.execute {
            val dir = if (own != null) UserPacks.dir(UserPacks.root(app), own) else packDir(builtIn!!)
            val pack = when {
                dir == null -> null
                own != null -> SoundPack.read(dir)
                else -> BuiltInPacks.write(dir, builtIn!!)?.let { SoundPack.read(dir) }
            }
            if (pack == null) Log.w(TAG, "key sounds of $key not written")
            main.post {
                if (gen != generation) return@post
                making = null
                if (pack != null && dir != null) load(key, usage, dir, pack) // else the next key press tries again
            }
        }
    }

    private fun freeAll() {
        unloadAll()
        loadedKey = null
        loadedPack = null
        pool?.release()
        pool = null
    }

    private fun unloadAll() {
        pool?.let { p -> ids.values.flatMap { it.asList() }.toSet().forEach { p.unload(it) } }
        ids = emptyMap()
        ready.clear()
        lastTake.fill(-1)
    }

    /** Hands [pack] (its files in [dir]) to a pool playing with [usage] (a new pool when the usage changed). */
    private fun load(key: String, usage: Int, dir: File, pack: SoundPack) {
        unloadAll()
        if (pool == null || poolUsage != usage) {
            pool?.release()
            pool = newPool(usage)
            poolUsage = usage
        }
        val sp = pool ?: return
        // A file several kinds play (a pack that leaves Space to the letters) is loaded once.
        val byFile = HashMap<String, Int>()
        ids = KeySound.entries.mapNotNull { kind ->
            val sound = pack.soundFor(kind) ?: return@mapNotNull null
            kind to IntArray(sound.files.size) { take ->
                val path = File(dir, sound.files[take]).path
                byFile.getOrPut(path) { sp.load(path, 1) }
            }
        }.toMap()
        loadedKey = key
        loadedPack = pack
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

    /** The cache folder of [p]'s built-in pack (on the worker thread); null when the cache cannot be used. */
    private fun packDir(p: SoundProfile): File? {
        val root = File(app.cacheDir, CACHE_DIR)
        // Sounds of an older version of the code are made again: drop them.
        root.listFiles()?.filter { it.name != "v$SYNTH_VERSION" }?.forEach { it.deleteRecursively() }
        return File(root, "v$SYNTH_VERSION/${BuiltInPacks.id(p)}")
    }

    /** Stops following the settings and frees the sounds; for a player replaced by a new one. */
    private fun close() {
        prefs.unlisten(listener)
        stylePrefs.unregisterOnSharedPreferenceChangeListener(styleListener)
        main.post {
            generation++
            making = null
            freeAll()
        }
        worker.shutdown()
    }

    companion object {
        private const val TAG = "KeySounds"
        private const val MAX_STREAMS = 8
        private const val CACHE_DIR = "key_sounds"
        /** Raise when [SoundSynth] changes, so the cached files are made again. */
        private const val SYNTH_VERSION = 1

        @SuppressLint("StaticFieldLeak") // the application context only
        @Volatile private var instance: KeySoundPlayer? = null

        /**
         * The app's player; call it on the main thread. A process has one application, so one player; a
         * player of another application (a test's earlier one) is closed and replaced.
         */
        fun get(context: Context): KeySoundPlayer {
            val app = context.applicationContext
            instance?.takeIf { it.app === app }?.let { return it }
            return synchronized(this) {
                val current = instance
                if (current != null && current.app === app) {
                    current
                } else {
                    current?.close()
                    KeySoundPlayer(app).also { instance = it }
                }
            }
        }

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
