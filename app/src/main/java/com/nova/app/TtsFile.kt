package com.nova.app

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Generates audio files for WhatsApp / offline voice playback using ElevenLabs (when enabled) or VoiceEngine offline voices.
 */
object TtsFile {
    private fun dir(ctx: Context): File = File(ctx.filesDir, "nova_voice").apply {
        mkdirs()
        val cutoff = System.currentTimeMillis() - 3600_000L
        try { listFiles()?.forEach { if (it.isFile && it.lastModified() < cutoff) it.delete() } } catch (_: Throwable) {}
    }

    fun synth(ctx: Context, text: String, timeoutMs: Long = 25000L, preferWavForSpeaker: Boolean = false): File? {
        if (text.isBlank()) return null
        val stamp = System.currentTimeMillis() % 1000000
        if (CloudVoice.enabled(ctx) && Net.online(ctx)) {
            val mp3Out = File(dir(ctx), "voice_$stamp.mp3")
            val f = CloudVoice.synthToFile(ctx, text, mp3Out)
            if (f != null) {
                try { Backup.sub("voices")?.let { f.copyTo(File(it, f.name), true) } } catch (_: Exception) {}
                return f
            }
        }
        if (Net.online(ctx) && Keys.active(ctx).isNotEmpty()) {
            val effTimeout = timeoutMs.coerceIn(5_000L, 85_000L)
            val onlineFile = if (preferWavForSpeaker) {
                GeminiVoiceSynth.synthWav(
                    ctx,
                    text,
                    File(dir(ctx), "voice_$stamp.wav"),
                    timeoutMs = effTimeout,
                    boostForSpeaker = true
                )
            } else {
                GeminiVoiceSynth.synthM4a(ctx, text, File(dir(ctx), "voice_$stamp"), timeoutMs = effTimeout)
            }
            if (onlineFile != null && onlineFile.exists() && onlineFile.length() > 200) {
                if (!preferWavForSpeaker) {
                    try { Backup.sub("voices")?.let { onlineFile.copyTo(File(it, onlineFile.name), true) } } catch (_: Exception) {}
                }
                return onlineFile
            }
        }
        val localOut = File(dir(ctx), "voice_$stamp.wav")
        return synthLocal(ctx, text, localOut, timeoutMs)
    }

    private fun synthLocal(ctx: Context, text: String, out: File, timeoutMs: Long): File? {
        val latch = CountDownLatch(1)
        var ok = false
        var tts: TextToSpeech? = null
        tts = TextToSpeech(ctx.applicationContext) { st ->
            val e = tts
            if (st == TextToSpeech.SUCCESS && e != null) {
                VoiceEngine.configureTts(ctx, e)
                e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { ok = true; latch.countDown() }
                    @Deprecated("old api") override fun onError(id: String?) { latch.countDown() }
                    override fun onError(id: String?, code: Int) { latch.countDown() }
                })
                val params = android.os.Bundle()
                e.synthesizeToFile(text, params, out, "nova_voice")
            } else latch.countDown()
        }
        try { latch.await(timeoutMs, TimeUnit.MILLISECONDS) } catch (_: Exception) {}
        try { tts?.shutdown() } catch (_: Exception) {}
        return if (ok && out.exists() && out.length() > 200) out else null
    }
}
