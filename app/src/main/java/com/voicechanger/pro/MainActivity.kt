package com.voicechanger.pro

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.AudioManager
import android.os.Bundle
import android.widget.*
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

class MainActivity : Activity() {
    private var running = false
    private var recorder: AudioRecord? = null
    private var track: AudioTrack? = null
    @Volatile private var effect = Effect.NORMAL
    @Volatile private var intensity = 0.55f

    enum class Effect { NORMAL, ROBOT, MONSTER, RADIO, CHIPMUNK }

    private lateinit var status: TextView
    private lateinit var startButton: Button
    private lateinit var effectLabel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(13, 12, 24)
        window.navigationBarColor = Color.rgb(13, 12, 24)
        buildUi()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 10)
        }
    }

    private fun buildUi() {
        val bg = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 34, 24, 24)
            setBackgroundColor(Color.rgb(13, 12, 24))
        }
        val title = TextView(this).apply {
            text = "VOICE CHANGER PRO"
            textSize = 25f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "REAL-TIME AUDIO LAB"
            textSize = 11f
            letterSpacing = 0.22f
            setTextColor(Color.rgb(166, 126, 255))
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            text = "● ГОТОВ К РАБОТЕ"
            textSize = 14f
            setTextColor(Color.rgb(120, 220, 170))
            gravity = Gravity.CENTER
            setPadding(0, 30, 0, 22)
        }
        effectLabel = TextView(this).apply {
            text = "ЭФФЕКТ: ОБЫЧНЫЙ"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 12)
        }
        val effects = listOf(
            "Обычный" to Effect.NORMAL,
            "Робот" to Effect.ROBOT,
            "Монстр" to Effect.MONSTER,
            "Рация" to Effect.RADIO,
            "Мультяшный*" to Effect.CHIPMUNK
        )
        effects.forEach { (name, value) ->
            val b = Button(this).apply {
                text = name
                isAllCaps = false
                setTextColor(Color.WHITE)
                setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(48, 37, 76)))
                setOnClickListener {
                    effect = value
                    effectLabel.text = "ЭФФЕКТ: ${name.uppercase()}"
                }
            }
            bg.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 48).apply {
                bottomMargin = 7
            })
        }
        val sliderTitle = TextView(this).apply {
            text = "ИНТЕНСИВНОСТЬ ЭФФЕКТА"
            setTextColor(Color.LTGRAY)
            textSize = 12f
            setPadding(2, 18, 0, 0)
        }
        val slider = SeekBar(this).apply {
            max = 100
            progress = 55
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { intensity = p / 100f }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        startButton = Button(this).apply {
            text = "▶  ЗАПУСТИТЬ МИКРОФОН"
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(126, 72, 220)))
            setOnClickListener { if (running) stopAudio() else startAudio() }
        }
        val note = TextView(this).apply {
            text = "* Мультяшный эффект экспериментальный. Звук воспроизводится внутри приложения и не подменяет микрофон Telegram, Discord или игр."
            setTextColor(Color.rgb(165, 165, 180))
            textSize = 11f
            setPadding(4, 20, 4, 0)
        }
        bg.addView(title)
        bg.addView(subtitle)
        bg.addView(status)
        bg.addView(effectLabel)
        bg.addView(sliderTitle)
        bg.addView(slider)
        bg.addView(Space(this), LinearLayout.LayoutParams(1, 10))
        bg.addView(startButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 58).apply {
            topMargin = 20
        })
        bg.addView(note)
        setContentView(bg)
    }

    private fun startAudio() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 10)
            return
        }
        val sampleRate = 44100
        val minIn = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val minOut = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minIn <= 0 || minOut <= 0) {
            status.text = "ОШИБКА АУДИОУСТРОЙСТВА"
            return
        }
        try {
            val input = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minIn, 4096) * 2
            )
            val output = AudioTrack(
                AudioManager.STREAM_MUSIC, sampleRate,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minOut, 4096) * 2, AudioTrack.MODE_STREAM
            )
            recorder = input
            track = output
            input.startRecording()
            output.play()
            running = true
            startButton.text = "■  ОСТАНОВИТЬ"
            status.text = "● МИКРОФОН АКТИВЕН"
            thread(name = "VoiceDSP") {
                val inData = ShortArray(1024)
                val outData = ShortArray(1024)
                var phase = 0.0
                var previous = 0f
                while (running) {
                    val count = try { input.read(inData, 0, inData.size) } catch (_: Exception) { break }
                    if (count <= 0) continue
                    for (i in 0 until count) {
                        val x = inData[i] / 32768f
                        val amount = intensity
                        val y = when (effect) {
                            Effect.NORMAL -> x
                            Effect.ROBOT -> {
                                phase += 2.0 * PI * (65.0 + 90.0 * amount) / sampleRate
                                val carrier = sin(phase).toFloat()
                                x * (1f - amount) + x * carrier * amount
                            }
                            Effect.MONSTER -> {
                                val driven = (x * (1f + amount * 7f)).coerceIn(-1f, 1f)
                                val shaped = driven * 0.75f + previous * 0.25f
                                previous = driven
                                shaped * (1f - amount * 0.35f)
                            }
                            Effect.RADIO -> {
                                val band = x - previous * 0.88f
                                previous = x
                                (x * (1f - amount) + band * amount) * 0.85f
                            }
                            Effect.CHIPMUNK -> {
                                val bright = x - previous * 0.65f
                                previous = x
                                (x * (1f - amount) + bright * amount * 2f).coerceIn(-1f, 1f)
                            }
                        }
                        outData[i] = (y * 0.85f).coerceIn(-1f, 1f).times(32767f).toInt().toShort()
                    }
                    try { output.write(outData, 0, count) } catch (_: Exception) { break }
                }
            }
        } catch (_: Exception) {
            stopAudio()
            status.text = "НЕ УДАЛОСЬ ЗАПУСТИТЬ АУДИО"
        }
    }

    private fun stopAudio() {
        running = false
        try { recorder?.stop() } catch (_: Exception) {}
        try { track?.pause(); track?.flush(); track?.stop() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        recorder = null
        track = null
        if (::startButton.isInitialized) startButton.text = "▶  ЗАПУСТИТЬ МИКРОФОН"
        if (::status.isInitialized) status.text = "● ГОТОВ К РАБОТЕ"
    }

    override fun onDestroy() {
        stopAudio()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 10 && grantResults.isNotEmpty() && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
            status.text = "НУЖНО РАЗРЕШЕНИЕ НА МИКРОФОН"
        }
    }
}
