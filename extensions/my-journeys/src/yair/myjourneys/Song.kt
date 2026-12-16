package yair.myjourneys

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File

/**
 * The music of a recap: one of the songs that came with My Journeys, at the phone's media volume. Main thread only.
 *
 * It must never go on by itself. It stops when the recap closes, when Kav is left, when the phone locks, when a call or
 * another app takes the sound, when headphones come out, when the extension is switched off, and after ten minutes
 * whatever happens. It doesn't begin while something else is playing.
 */
internal class Song(private val app: Context, private val core: Core) {
    class Track(val file: String, val title: String, val by: String, val link: String)

    private val main = Handler(Looper.getMainLooper())
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private var player: MediaPlayer? = null
    private var host: Activity? = null
    private var focus: AudioFocusRequest? = null
    private var began = 0L
    private var volume = 1f
    private var fading: Runnable? = null

    var on: Boolean
        get() = core.store.flag("sound") != "off"
        set(v) { core.io { core.store.setFlag("sound", if (v) "on" else "off") } }

    val playing get() = player != null

    /** Any of the songs, and not the one that played last. */
    private fun next(): Pair<Track, File>? {
        val dir = folder() ?: return null
        val here = TRACKS.map { it to File(dir, it.file) }.filter { it.second.isFile }
        val last = core.store.flag("song")
        return (here.filter { it.first.file != last }.ifEmpty { here }).randomOrNull()
    }

    /** Where Kav keeps this extension's files. No API says, so it's found by what's in it; not found, the recap is silent. */
    private fun folder(): File? = File(app.filesDir, "ext/pkgs").listFiles()?.filter { d -> TRACKS.any { File(d, it.file).isFile } }?.maxByOrNull { it.lastModified() }

    /** asked: the rider tapped for it, so it plays even over something else. Returns whether it plays. */
    fun start(activity: Activity?, asked: Boolean = false): Boolean {
        stop()
        if (activity == null || activity.isFinishing || !asked && (!on || audio?.isMusicActive == true)) return false
        if ((audio?.mode ?: 0) != AudioManager.MODE_NORMAL) return false
        val (track, file) = next() ?: return false
        val p = MediaPlayer()
        try {
            p.setAudioAttributes(SOUND)
            file.inputStream().use { p.setDataSource(it.fd) }
            p.isLooping = true
            p.setOnErrorListener { _, _, _ -> stop(); true }
            p.prepare()
            if (!takeFocus()) { p.release(); return false }
            player = p; host = activity; began = SystemClock.elapsedRealtime(); volume = 1f
            p.start()
            (app as? Application)?.registerActivityLifecycleCallbacks(leaving)
            app.registerReceiver(out, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY).apply { addAction(Intent.ACTION_SCREEN_OFF) })
            main.postDelayed(guard, 1_000)
            core.io { core.store.setFlag("song", track.file) }
            return true
        } catch (e: Exception) { core.kav.log("Song: ${e.javaClass.simpleName}: ${e.message}"); if (player == null) p.release(); stop(); return false }
    }

    /** Down to nothing, gently, then stopped. */
    fun fade(over: Long = 4_000) {
        if (player == null || fading != null) return
        val from = SystemClock.uptimeMillis()
        fading = object : Runnable {
            override fun run() {
                val left = 1f - (SystemClock.uptimeMillis() - from).toFloat() / over
                if (left <= 0f || player == null) { stop(); return }
                volume = left * left
                try { player?.setVolume(volume, volume) } catch (e: IllegalStateException) { stop(); return }
                main.postDelayed(this, 50)
            }
        }.also { main.post(it) }
    }

    /** Now. Every way out comes here, and it's safe to call again. */
    fun stop() {
        fading?.let(main::removeCallbacks); fading = null
        main.removeCallbacks(guard)
        val p = player
        player = null; host = null
        if (p != null) {
            runCatching { p.setVolume(0f, 0f) }
            runCatching { p.stop() }
            runCatching { p.release() }
            runCatching { (app as? Application)?.unregisterActivityLifecycleCallbacks(leaving) }
            runCatching { app.unregisterReceiver(out) }
        }
        focus?.let { f -> focus = null; runCatching { audio?.abandonAudioFocusRequest(f) } }
    }

    private val guard = object : Runnable {
        override fun run() {
            if (player == null) return
            if (SystemClock.elapsedRealtime() - began > MOST_MS || host?.isFinishing != false || !core.alive()) { stop(); return }
            main.postDelayed(this, 1_000)
        }
    }

    private fun takeFocus(): Boolean {
        val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(SOUND).setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener({ if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop() }, main).build()
        if (audio?.requestAudioFocus(f) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        focus = f
        return true
    }

    private val leaving = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityPaused(x: Activity) { if (x === host) stop() }
        override fun onActivityStopped(x: Activity) { if (x === host) stop() }
        override fun onActivityDestroyed(x: Activity) { if (x === host) stop() }
        override fun onActivityCreated(x: Activity, b: Bundle?) {}
        override fun onActivityStarted(x: Activity) {}
        override fun onActivityResumed(x: Activity) {}
        override fun onActivitySaveInstanceState(x: Activity, b: Bundle) {}
    }

    private val out = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) = stop() }

    companion object {
        /** Each is a part of the song, made ready to go round. A new one needs its file in music/ and its line here. */
        val TRACKS = listOf(Track("music/voyage.m4a", "Voyage", "Atch", "https://freemusicarchive.org/music/atch/single/voyage-1"))
        const val LICENSE = "https://creativecommons.org/licenses/by/4.0/"
        private const val MOST_MS = 10 * 60_000L
        private val SOUND: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }
}
