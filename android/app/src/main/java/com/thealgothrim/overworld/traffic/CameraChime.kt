package com.thealgothrim.overworld.traffic

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * The camera warning: two quick rising notes, like Radarbot's. Played on the navigation-guidance
 * channel, so Android Auto treats it like a turn prompt (car speakers, music ducked for a moment)
 * and the phone's ringer mode doesn't silence it, which a notification beep would.
 *
 * Also the over-limit warning: three short, low, level notes, so the two can't be mistaken for each
 * other without looking.
 */
object CameraChime {
  private const val RATE = 44_100

  private class Sound(val name: String, tune: List<Pair<Double, Int>>) {
    val pcm: ShortArray by lazy { notes(tune, 0.55) }
    /** Settings > Navigation > Guidance volume, Louder: the same notes near full scale. */
    val loud: ShortArray by lazy { notes(tune, 0.95) }
  }

  private val camera = Sound("camera chime", listOf(1046.5 to 110, 0.0 to 45, 1318.5 to 150))
  private val overLimit = Sound("over-limit sound", listOf(659.3 to 90, 0.0 to 60, 659.3 to 90, 0.0 to 60, 659.3 to 130))

  fun play(context: Context) = play(context, camera)

  /** The over-limit warning (see [OverLimit]). */
  fun playOverLimit(context: Context) = play(context, overLimit)

  private fun play(context: Context, sound: Sound) {
    Log.i("CameraChime", sound.name)
    val volume = runCatching { com.thealgothrim.overworld.AppModule.prefs.volume.value }.getOrDefault(com.thealgothrim.overworld.prefs.GuidanceVolume.NORMAL)
    val pcm = if (volume == com.thealgothrim.overworld.prefs.GuidanceVolume.LOUDER) sound.loud else sound.pcm
    val attributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    val audio = context.getSystemService(AudioManager::class.java) ?: return
    val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build()
    try {
      val track =
          AudioTrack.Builder()
              .setAudioAttributes(attributes)
              .setAudioFormat(
                  AudioFormat.Builder()
                      .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                      .setSampleRate(RATE)
                      .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                      .build()
              )
              .setBufferSizeInBytes(pcm.size * 2)
              .setTransferMode(AudioTrack.MODE_STATIC)
              .build()
      track.write(pcm, 0, pcm.size)
      if (volume == com.thealgothrim.overworld.prefs.GuidanceVolume.SOFTER) track.setVolume(0.45f)
      audio.requestAudioFocus(focus)
      track.play()
      Handler(Looper.getMainLooper()).postDelayed(
          {
            track.release()
            audio.abandonAudioFocusRequest(focus)
          },
          pcm.size * 1000L / RATE + 250,
      )
    } catch (e: Exception) {
      Log.w("CameraChime", "could not play the ${sound.name}", e)
      audio.abandonAudioFocusRequest(focus)
    }
  }

  /** Sine notes (Hz, ms; 0 Hz is a pause), each faded in and out over 8 ms so they don't click. */
  private fun notes(spec: List<Pair<Double, Int>>, amplitude: Double): ShortArray {
    val out = ArrayList<Short>()
    for ((hz, ms) in spec) {
      val n = RATE * ms / 1000
      val fade = RATE * 8 / 1000
      for (i in 0 until n) {
        val envelope = min(1.0, min(i, n - 1 - i).toDouble() / fade)
        val v = if (hz == 0.0) 0.0 else sin(2 * PI * hz * i / RATE) * amplitude * envelope
        out += (v * Short.MAX_VALUE).toInt().toShort()
      }
    }
    return out.toShortArray()
  }
}
