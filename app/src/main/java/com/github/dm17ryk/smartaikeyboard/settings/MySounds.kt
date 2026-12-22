package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.KeySoundPlayer
import com.github.dm17ryk.smartaikeyboard.sound.LengthLimit
import com.github.dm17ryk.smartaikeyboard.sound.MemorySource
import com.github.dm17ryk.smartaikeyboard.sound.NoSoundTrackException
import com.github.dm17ryk.smartaikeyboard.sound.PartPlayer
import com.github.dm17ryk.smartaikeyboard.sound.Pcm
import com.github.dm17ryk.smartaikeyboard.sound.PiecePlayer
import com.github.dm17ryk.smartaikeyboard.sound.Recording
import com.github.dm17ryk.smartaikeyboard.sound.RecordingCleanup
import com.github.dm17ryk.smartaikeyboard.sound.SoundDraft
import com.github.dm17ryk.smartaikeyboard.sound.SoundPack
import com.github.dm17ryk.smartaikeyboard.sound.SoundRecorder
import com.github.dm17ryk.smartaikeyboard.sound.SoundSource
import com.github.dm17ryk.smartaikeyboard.sound.TrackReader
import com.github.dm17ryk.smartaikeyboard.sound.UserPacks
import java.lang.ref.WeakReference
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The state of My sounds (#542) for as long as the app runs, so turning the phone keeps it: the sounds
 * being made ([draft]), the recording under way, the work being done and the last message. The page shows
 * it and is told of each change ([listen]); the work runs on a background thread, the state changes on
 * the main thread.
 *
 * What the sounds are cut from is kept while they are made ([part]), so another part of it can be chosen (#702).
 *
 * Privacy: the recording, the picked file's sound and the cleaned recording live only in memory, never in
 * a file or a log; only the cut sounds are written, when the user saves them ([UserPacks]).
 */
internal object MySounds {
    /** The sounds being cut from a recording or a file, with the steps taken (#702); null for a saved pack being edited. */
    var cuts: SoundCuts? = null
        private set
    /** The saved pack being edited; never while there are [cuts]. */
    private var edited: SoundDraft? = null
    /** The sounds being made, or null. */
    val draft: SoundDraft? get() = cuts?.draft ?: edited
    /** The sounds of a recording were just found: their page opens. My sounds asks once ([takeOpenCuts]). */
    private var openCuts = false
    /** What the sounds are cut from, and which part of it (#702); null when there is nothing to choose from. */
    var part: SoundPart? = null
        private set
    /** A file was just opened: its part is chosen first. The page asks once ([takeOpenPart]). */
    private var openPart = false
    /** The name typed for the sounds being made. */
    var name: String = ""
    /** How long each sound may be, for the next recording or file. */
    var limit: LengthLimit = LengthLimit.DEFAULT
    /** The seconds recorded so far, while [recording]. */
    var seconds = 0
        private set
    /** Cleaning and cutting, reading a pack or saving: the buttons wait. */
    var working = false
        private set
    /** The last message for the user (an error, or that the sounds were saved), with its [messageArg]. */
    @StringRes var message = 0
        private set
    var messageArg: String? = null
        private set

    /**
     * Grows each time the page has something new to tell: a message, work begun, a recording begun, sounds found.
     * The page brings that into view once (#691); a page drawn again for another reason stays where it is.
     */
    var news = 0
        private set

    /** The [news] shown last, on whichever page. */
    var newsShown = 0

    private var recorder: SoundRecorder? = null
    val recording: Boolean get() = recorder != null

    private val main = Handler(Looper.getMainLooper())
    /** Where the slow work runs; tests may run it in place. */
    internal var worker: Executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "own-sounds").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }
    /** Where a sound is read through to draw it; its own thread, as the part can be used meanwhile. */
    internal var reader: Executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "own-sounds-read").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }
    /** Gives back the access to the file whose part is open ([keepAccess]). */
    private var leaveFile: (() -> Unit)? = null
    /** Counts the files opened: one the user did not wait for is let go ([pageLeft]). */
    private var opening = 0
    private var opens = false
    /** How many My sounds pages are on screen: one, and two or none for a moment as the page is made anew. */
    private var shown = 0
    private var listener: WeakReference<() -> Unit>? = null

    /** [onChange] is called after each change (one listener: the page on screen; held weakly). */
    fun listen(onChange: () -> Unit) {
        listener = WeakReference(onChange)
    }

    private fun changed() {
        listener?.get()?.invoke()
    }

    /** As [changed], with something new for the user in it ([news]). */
    private fun tell() {
        news++
        changed()
    }

    private fun say(@StringRes text: Int, arg: String? = null) {
        message = text
        messageArg = arg
    }

    /** Starts recording (the microphone must be allowed); a message says why when it cannot. */
    fun record(ctx: Context) {
        if (recording || working) return
        PiecePlayer.stop()
        closePart()
        val r = SoundRecorder(onTick = ::tick, onDone = ::recorded)
        say(0)
        seconds = 0
        if (r.start(ctx)) recorder = r else say(R.string.my_sounds_mic_failed)
        tell()
    }

    private fun tick(second: Int) {
        seconds = second
        changed()
    }

    /** Ends the recording, if one is under way; its sounds follow. [touchedAt]: when the finger touched Stop ([SoundRecorder.stop]). */
    fun stopRecording(touchedAt: Long? = null) {
        recorder?.stop(touchedAt)
    }

    internal fun recorded(recording: Recording?) {
        recorder = null
        if (recording == null) {
            say(R.string.my_sounds_mic_failed)
            tell()
        } else {
            closePart()
            start()
            val limit = limit
            work(R.string.my_sounds_mic_failed) {
                val played = SoundDraft.played(recording)
                val made = played?.let { SoundCuts(SoundDraft.ofFiltered(it, limit)) }
                main.post {
                    // Cut at once; another part of the recording can still be chosen (#702).
                    if (played != null) setPart(SoundPart(MemorySource(played.samples, played.rate, filtered = true), played.rate, played.samples.size, null))
                    // Found after My sounds was left, they wait there.
                    openCuts = made != null && shown > 0
                    made(made, R.string.my_sounds_none_found)
                }
            }
        }
    }

    /** The microphone was not allowed: nothing is recorded. */
    fun noMicrophone() {
        say(R.string.my_sounds_no_mic)
        tell()
    }

    /** Opens the sound of the sound or video file at [uri]; its part is chosen next ([part]), then cut ([cutPart]). */
    fun importFile(ctx: Context, uri: Uri, open: (Context, Uri) -> SoundSource = ::TrackReader) {
        if (recording || working) return
        val app = ctx.applicationContext
        val leave = keepAccess(app, uri)
        leaveFile = null // the one before is given back by now, unless it is the same file
        closePart()
        leaveFile = leave
        start()
        val id = ++opening
        opens = true
        work(R.string.my_sounds_file_failed) {
            var failed = R.string.my_sounds_file_failed
            val source = open(app, uri)
            val rate = try {
                source.rate()
            } catch (e: NoSoundTrackException) {
                failed = R.string.my_sounds_no_track
                null
            }
            val opened = rate?.let { SoundPart(source, it, source.lengthHint(), nameOf(app, uri)) }
            main.post {
                working = false
                opens = false
                if (id != opening) {
                    closePart() // the page was left meanwhile
                } else if (opened == null) {
                    say(failed)
                    closePart()
                } else {
                    edited = null
                    cuts = null
                    setPart(opened)
                    openPart = true
                }
                tell()
            }
        }
    }

    /** The name the file's app gives it, or null. */
    private fun nameOf(ctx: Context, uri: Uri): String? = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: RuntimeException) { // a provider without names, or with trouble of its own
        null
    }

    /**
     * Keeps the access to [uri] the picker gave for as long as its part is open: the file is read again for each playing
     * and cut, also after the settings were closed and opened. Returns what gives it back, or null when the file's app
     * does not offer it: the access then lasts as long as the settings are open, and a failure is said.
     *
     * Access to any other file is given back, also one left over from a process that was stopped: nothing else in the app
     * keeps any. Not to the same file picked again: that would take the new offer away with the old one.
     */
    private fun keepAccess(app: Context, uri: Uri): (() -> Unit)? {
        app.contentResolver.persistedUriPermissions.filter { it.uri != uri }.forEach { leaveAccess(app, it.uri) }
        return try {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            fun() { leaveAccess(app, uri) }
        } catch (e: SecurityException) {
            null
        }
    }

    private fun leaveAccess(app: Context, uri: Uri) = try {
        app.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } catch (e: SecurityException) {
        // gone already
    }

    /** My sounds opens: with no file open, access left over from a process that was stopped is given back. */
    fun pageOpened(ctx: Context) {
        if (leaveFile != null) return
        val app = ctx.applicationContext
        app.contentResolver.persistedUriPermissions.toList().forEach { leaveAccess(app, it.uri) }
    }

    /** My sounds is on screen, until [pageLeft]. */
    fun pageShown() {
        shown++
    }

    /**
     * My sounds was left: a file still being opened, or opened and not shown yet, does not call the user back there, nor
     * do sounds just found. [turned]: only made anew, as the phone was turned.
     */
    fun pageLeft(turned: Boolean) {
        shown = (shown - 1).coerceAtLeast(0)
        if (turned) return
        openCuts = false
        if (opens) opening++
        if (openPart) closePart()
    }

    /** Runs [task] on the worker. Whatever it throws ends the work with the message [failed]: the buttons never wait for ever. */
    private fun work(@StringRes failed: Int, task: () -> Unit) = worker.execute {
        try {
            task()
        } catch (e: RuntimeException) {
            Log.w("MySounds", "work on the user's sounds failed", e)
            main.post {
                working = false
                opens = false
                say(failed)
                closePart()
                tell()
            }
        }
    }

    private fun setPart(p: SoundPart) {
        part?.close()
        part = p
        p.readOn(reader)
    }

    /** Lets go of what the sounds were cut from. */
    fun closePart() {
        PartPlayer.stop()
        part?.close()
        part = null
        openPart = false
        leaveFile?.invoke()
        leaveFile = null
    }

    /** Whether a file just opened waits for its part to be chosen. */
    val partWaits: Boolean get() = openPart

    /** As [partWaits], true once. */
    fun takeOpenPart(): Boolean = openPart.also { openPart = false }

    /** As [takeOpenPart], for the sounds of a recording. */
    fun takeOpenCuts(): Boolean = openCuts.also { openCuts = false }

    /**
     * Cleans the part chosen and cuts it into sounds, or leaves that to the user ([byHand]); false when it is too long or
     * something else is going on.
     */
    fun cutPart(byHand: Boolean = false): Boolean {
        val p = part ?: return false
        val edit = p.edit
        if (working || recording || !edit.fits) return false
        start()
        val limit = limit
        work(R.string.my_sounds_file_failed) {
            val x = try {
                p.source.gather(edit.parts)
            } catch (e: NoSoundTrackException) {
                null
            }
            val made = x?.takeIf { it.isNotEmpty() }?.let {
                val pcm = Pcm(it, p.rate)
                val filtered = p.source.filtered
                SoundCuts(if (byHand) SoundDraft.uncut(pcm, filtered, limit) else if (filtered) SoundDraft.ofFiltered(pcm, limit) else SoundDraft.of(pcm, limit))
            }
            main.post { made(made, R.string.my_sounds_file_failed) }
        }
        return true
    }

    /** The work ended with the sounds [made], or with none: [none] says why. */
    private fun made(made: SoundCuts?, @StringRes none: Int) {
        working = false
        if (made == null) {
            say(none)
            closePart()
        }
        edited = null
        cuts = made
        name = ""
        tell()
    }

    private fun start() {
        PiecePlayer.stop()
        working = true
        say(0)
        tell()
    }

    /** Opens the saved pack [id] to edit its sounds; not over sounds that wait to be saved. */
    fun edit(ctx: Context, id: String) {
        if (recording || working || cuts != null) return
        val root = UserPacks.root(ctx)
        closePart()
        start()
        worker.execute {
            val pack = SoundPack.read(UserPacks.dir(root, id))
            val pieces = UserPacks.pieces(root, id)
            main.post {
                working = false
                if (pack == null || pieces == null) {
                    say(R.string.my_sounds_save_failed)
                } else {
                    edited = SoundDraft.ofSaved(id, pack.name, pieces.first, pieces.second)
                    name = pack.name.orEmpty()
                }
                tell()
            }
        }
    }

    /** The draft changed on the page (a group picked, a sound removed, another length). */
    fun update(d: SoundDraft) {
        // While the sounds are saved they stay as sent (#577 review): what is saved and chosen is what was shown.
        if (working) return
        val c = cuts
        if (c != null) c.step(d) else edited = d
    }

    /** Drops the sounds being made; nothing is kept. Not while they are saved: the saved pack would be chosen anyway. */
    fun discard() {
        if (working) return
        PiecePlayer.stop()
        closePart()
        edited = null
        cuts = null
        name = ""
        say(0)
        changed()
    }

    /**
     * Saves the sounds being made as a pack named [typedName] (the default name when blank), as a new pack
     * or in place of the one edited, and makes it the sound the keys play. The draft, and with it the
     * cleaned recording, is dropped.
     */
    fun save(ctx: Context, typedName: String) {
        val d = draft ?: return
        if (working) return
        if (!d.hasLetter) {
            say(R.string.my_sounds_need_letter)
            tell()
            return
        }
        val app = ctx.applicationContext
        val root = UserPacks.root(app)
        val packName = SoundPack.cleanName(typedName) ?: app.getString(R.string.my_sounds_default_name)
        start()
        worker.execute {
            root.mkdirs()
            val id = d.editing ?: UserPacks.newId(root)
            val pack = UserPacks.write(root, id, packName, d.rate, d.pieces.map { it.samples to it.group })
            main.post {
                working = false
                if (pack == null) {
                    say(R.string.my_sounds_save_failed)
                } else {
                    edited = null
                    cuts = null
                    closePart()
                    name = ""
                    SoundPrefs(app).choice = pack.id
                    KeySoundPlayer.get(app).packChanged()
                    say(R.string.my_sounds_saved, packName)
                }
                tell()
            }
        }
    }

    /** Forgets everything; for tests. */
    internal fun reset() {
        recorder?.stop()
        recorder = null
        closePart()
        edited = null
        cuts = null
        openCuts = false
        shown = 0
        name = ""
        limit = LengthLimit.DEFAULT
        seconds = 0
        working = false
        opens = false
        say(0)
        newsShown = news
        listener = null
    }

    /** The recording under way is [second] seconds long; for tests. */
    internal fun tickForTests(second: Int) = tick(second)

    /** Puts [source] in place as a file just opened, its part being chosen; for tests and screenshots. */
    internal fun partForTests(source: SoundSource, length: Int, name: String?): SoundPart =
        SoundPart(source, checkNotNull(source.rate()), length, name).also(::setPart)

    /** Puts [d] in place as if it had just been cut; for tests and screenshots. */
    internal fun showForTests(d: SoundDraft?) {
        cuts = d?.takeIf { it.audio != null }?.let(::SoundCuts)
        edited = d?.takeIf { it.audio == null }
    }
}
