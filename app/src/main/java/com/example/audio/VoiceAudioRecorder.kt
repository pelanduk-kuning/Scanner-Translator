package com.example.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.io.File
import java.util.UUID

private const val TAG = "VoiceAudioRecorder"

class VoiceAudioRecorder(private val appContext: Context) {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var isRecordingActive: Boolean = false

    fun startRecording(): Result<File> = runCatching {
        stopAndDiscard()

        val dir = File(appContext.cacheDir, "voice_recordings").apply { mkdirs() }
        val file = File(dir, "voice_${UUID.randomUUID().toString().take(8)}.m4a")

        val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(appContext)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        try {
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(16_000)
                setAudioEncodingBitRate(32_000)
                setAudioChannels(1)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = mediaRecorder
            outputFile = file
            isRecordingActive = true
            file
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start MediaRecorder", e)
            runCatching { mediaRecorder.reset() }
            runCatching { mediaRecorder.release() }
            runCatching { file.delete() }
            throw IllegalStateException("Gagal mengakses mikrofon perangkat: ${e.localizedMessage ?: "tidak tersedia"}")
        }
    }

    fun getNormalizedAmplitude(): Float {
        if (!isRecordingActive) return 0f
        val raw = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        // Map typical speech amplitude (0..22000) into smooth 0.08..1.0 bar height
        return (raw.toFloat() / 18_000f).coerceIn(0.08f, 1.0f)
    }

    fun stopAndReadBytes(): Result<ByteArray> = runCatching {
        val currentRecorder = recorder
        val currentFile = outputFile
        recorder = null
        outputFile = null
        isRecordingActive = false

        if (currentRecorder == null || currentFile == null) {
            throw IllegalStateException("Tidak ada rekaman aktif.")
        }

        try {
            currentRecorder.stop()
        } catch (e: RuntimeException) {
            // Occurs if recording was stopped immediately (< 250ms) with no audio frames
            Log.w(TAG, "MediaRecorder stop threw (recording too short)", e)
            runCatching { currentFile.delete() }
            throw IllegalStateException("Rekaman terlalu singkat. Tekan dan bicara minimal 1 detik.")
        } finally {
            runCatching { currentRecorder.reset() }
            runCatching { currentRecorder.release() }
        }

        val bytes = try {
            if (!currentFile.exists() || currentFile.length() == 0L) {
                throw IllegalStateException("File rekaman audio kosong.")
            }
            currentFile.readBytes()
        } finally {
            runCatching { currentFile.delete() }
        }
        bytes
    }

    fun stopAndDiscard() {
        val currentRecorder = recorder
        val currentFile = outputFile
        recorder = null
        outputFile = null
        isRecordingActive = false

        if (currentRecorder != null) {
            runCatching { currentRecorder.stop() }
            runCatching { currentRecorder.reset() }
            runCatching { currentRecorder.release() }
        }
        if (currentFile != null) {
            runCatching { currentFile.delete() }
        }
    }
}
