package io.github.pichu124.gnavigator

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.github.pichu124.gnavigator.safety.CameraCall

/**
 * Đọc cảnh báo bằng giọng tiếng Việt có sẵn trong máy, không cần mạng nếu máy đã tải giọng. Nhạc đang phát thì nhỏ đi
 * trong lúc đọc. Máy chưa có giọng tiếng Việt thì kêu hai tiếng bíp thay cho câu nói.
 */
class Voice(context: Context) {
    enum class State { STARTING, READY, NO_VIETNAMESE, NO_ENGINE }

    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build()
    private var waiting: Pair<String, Long>? = null
    private var talking = 0
    private var closed = false
    var state = State.STARTING; private set
    private val tts: TextToSpeech = TextToSpeech(app) { status -> main.post { if (!closed) started(status) } }

    private fun started(status: Int) {
        state = if (status != TextToSpeech.SUCCESS) State.NO_ENGINE
        else if (tts.setLanguage(CameraCall.LANGUAGE) < TextToSpeech.LANG_AVAILABLE) State.NO_VIETNAMESE
        else {
            tts.setAudioAttributes(attributes)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) = ended()
                @Deprecated("Android cũ còn gọi") override fun onError(id: String?) {
                    // Máy nhận câu rồi mới hỏng (giọng cần mạng, chưa tải xong): vẫn phải có tiếng gì đó.
                    ended()
                    main.post { if (!closed) beep() }
                }
                override fun onStop(id: String?, interrupted: Boolean) = ended()
            })
            State.READY
        }
        waiting?.let { (text, at) -> if (SystemClock.elapsedRealtime() - at < LATE_MS) say(text) }
        waiting = null
    }

    private fun ended() { main.post { if (--talking <= 0) { talking = 0; audio.abandonAudioFocusRequest(focus) } } }

    /** Gọi ở luồng chính. */
    fun say(text: String) {
        if (closed || audio.mode != AudioManager.MODE_NORMAL) return // đang nghe điện thoại
        when (state) {
            State.STARTING -> waiting = text to SystemClock.elapsedRealtime()
            State.READY -> {
                audio.requestAudioFocus(focus)
                talking++
                if (tts.speak(text, TextToSpeech.QUEUE_ADD, null, "camera$talking") != TextToSpeech.SUCCESS) {
                    ended()
                    beep()
                }
            }
            else -> beep()
        }
    }

    private fun beep() {
        val tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, ToneGenerator.MAX_VOLUME) }.getOrNull() ?: return
        tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
        main.postDelayed(tone::release, 800)
    }

    fun close() {
        closed = true
        tts.shutdown()
        audio.abandonAudioFocusRequest(focus)
    }

    companion object {
        private const val LATE_MS = 4_000L
        private fun prefs(c: Context) = c.getSharedPreferences("voice", Context.MODE_PRIVATE)
        fun isOn(c: Context) = prefs(c).getBoolean("on", true)
        fun setOn(c: Context, on: Boolean) = prefs(c).edit().putBoolean("on", on).apply()
        /** Đọc cả camera chưa chắc chắn; mặc định tắt vì trong nội thành loại này dày, đọc hết thì gần 3 lần mỗi km. */
        fun readsMaybe(c: Context) = prefs(c).getBoolean("maybe", false)
        fun setReadsMaybe(c: Context, on: Boolean) = prefs(c).edit().putBoolean("maybe", on).apply()
    }
}
