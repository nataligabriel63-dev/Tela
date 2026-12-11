package com.example.recorder

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Surface
import android.view.WindowManager
import com.example.model.AudioSourceMode
import com.example.model.RecordingSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

class ScreenRecorderEngine(
    private val context: Context,
    private val onAudioLevels: (micLevel: Float, internalLevel: Float) -> Unit,
    private val onUnexpectedStop: (String?) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var inputSurface: Surface? = null
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var mediaMuxer: MediaMuxer? = null

    private var micRecord: AudioRecord? = null
    private var internalRecord: AudioRecord? = null

    private var videoDrainJob: Job? = null
    private var audioFeedJob: Job? = null
    private var audioDrainJob: Job? = null

    private val isRunning = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private val isStopping = AtomicBoolean(false)

    private val muxerLock = Any()
    private var muxerStarted = false
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var expectAudioTrack = false

    private data class QueuedSample(val data: ByteArray, val info: MediaCodec.BufferInfo)
    private val pendingVideoSamples = mutableListOf<QueuedSample>()
    private val pendingAudioSamples = mutableListOf<QueuedSample>()

    private var startTimeNs = 0L
    private var pauseStartNs = 0L
    private var totalPausedUs = 0L
    private var lastVideoPtsUs = -1L
    private var lastAudioPtsUs = -1L

    @Volatile
    private var micGain = 1.0f

    @Volatile
    private var internalGain = 1.0f

    private var outputFile: File? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (isRunning.get() && !isStopping.get()) {
                onUnexpectedStop("Sessão de captura encerrada pelo sistema.")
            }
        }
    }

    fun updateGains(internal: Float, mic: Float) {
        internalGain = internal.coerceIn(0f, 1.5f)
        micGain = mic.coerceIn(0f, 1.5f)
    }

    fun start(
        projection: MediaProjection,
        settings: RecordingSettings,
        destinationFile: File,
    ) {
        if (isRunning.get()) return
        isStopping.set(false)
        isPaused.set(false)
        muxerStarted = false
        videoTrackIndex = -1
        audioTrackIndex = -1
        pendingVideoSamples.clear()
        pendingAudioSamples.clear()
        lastVideoPtsUs = -1L
        lastAudioPtsUs = -1L
        totalPausedUs = 0L
        pauseStartNs = 0L
        internalGain = settings.internalGain
        micGain = settings.micGain
        outputFile = destinationFile
        mediaProjection = projection

        projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))

        val (rawWidth, rawHeight, densityDpi) = queryDisplayDimensions()
        val (videoWidth, videoHeight) = computeTargetSize(
            rawWidth = rawWidth,
            rawHeight = rawHeight,
            targetShortEdge = settings.resolution.shortEdgePx,
        )

        val videoFormat = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            videoWidth,
            videoHeight,
        ).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
            )
            setInteger(MediaFormat.KEY_BIT_RATE, settings.bitrate.bps)
            setInteger(MediaFormat.KEY_FRAME_RATE, settings.frameRate.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val vCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        vCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = vCodec.createInputSurface()
        vCodec.start()
        videoEncoder = vCodec

        val effectiveAudioMode = resolveEffectiveAudioMode(settings.audioMode)
        expectAudioTrack = effectiveAudioMode != AudioSourceMode.MUTE && setupAudioPipeline(
            projection = projection,
            mode = effectiveAudioMode,
        )

        mediaMuxer = MediaMuxer(
            destinationFile.absolutePath,
            MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
        )

        startTimeNs = System.nanoTime()
        isRunning.set(true)

        virtualDisplay = projection.createVirtualDisplay(
            "TelaCastCapture",
            videoWidth,
            videoHeight,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            inputSurface,
            null,
            null,
        )

        videoDrainJob = scope.launch { drainVideoEncoder() }
        if (expectAudioTrack) {
            audioFeedJob = scope.launch { feedAudioLoop(effectiveAudioMode) }
            audioDrainJob = scope.launch { drainAudioEncoder() }
        }
    }

    fun pause() {
        if (!isRunning.get() || isPaused.get()) return
        pauseStartNs = System.nanoTime()
        isPaused.set(true)
        onAudioLevels(0f, 0f)
    }

    fun resume() {
        if (!isRunning.get() || !isPaused.get()) return
        if (pauseStartNs > 0L) {
            totalPausedUs += ((System.nanoTime() - pauseStartNs) / 1000L).coerceAtLeast(0L)
            pauseStartNs = 0L
        }
        isPaused.set(false)
    }

    fun stop(): File? {
        if (!isRunning.getAndSet(false)) {
            return outputFile
        }
        isStopping.set(true)
        if (isPaused.getAndSet(false) && pauseStartNs > 0L) {
            totalPausedUs += ((System.nanoTime() - pauseStartNs) / 1000L).coerceAtLeast(0L)
            pauseStartNs = 0L
        }

        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        runCatching { videoEncoder?.signalEndOfInputStream() }

        val deadline = System.currentTimeMillis() + 2500L
        while ((videoDrainJob?.isActive == true || audioFeedJob?.isActive == true || audioDrainJob?.isActive == true) &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(30L)
        }

        videoDrainJob?.cancel()
        audioFeedJob?.cancel()
        audioDrainJob?.cancel()
        videoDrainJob = null
        audioFeedJob = null
        audioDrainJob = null

        releaseAudioRecords()

        runCatching { videoEncoder?.stop() }
        runCatching { videoEncoder?.release() }
        videoEncoder = null

        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        audioEncoder = null

        runCatching { inputSurface?.release() }
        inputSurface = null

        synchronized(muxerLock) {
            if (muxerStarted) {
                runCatching { mediaMuxer?.stop() }
            }
            runCatching { mediaMuxer?.release() }
            mediaMuxer = null
            muxerStarted = false
            pendingVideoSamples.clear()
            pendingAudioSamples.clear()
        }

        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null

        onAudioLevels(0f, 0f)
        return outputFile
    }

    fun destroy() {
        stop()
        scope.cancel()
    }

    private fun resolveEffectiveAudioMode(requested: AudioSourceMode): AudioSourceMode {
        if (requested.requiresApi29 && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return AudioSourceMode.MIC
        }
        return requested
    }

    @SuppressLint("MissingPermission")
    private fun setupAudioPipeline(
        projection: MediaProjection,
        mode: AudioSourceMode,
    ): Boolean {
        val sampleRate = 44100
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, encoding)
            .coerceAtLeast(4096)
        val bufferBytes = minBuf * 2

        val audioFormat = AudioFormat.Builder()
            .setEncoding(encoding)
            .setSampleRate(sampleRate)
            .setChannelMask(channelConfig)
            .build()

        var createdAny = false

        if (mode == AudioSourceMode.MIC || mode == AudioSourceMode.INTERNAL_AND_MIC) {
            micRecord = runCatching {
                AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(bufferBytes)
                    .build()
                    .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
            }.getOrNull()
            if (micRecord != null) {
                val started = runCatching {
                    micRecord?.startRecording()
                    micRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING
                }.getOrDefault(false)
                if (started) {
                    createdAny = true
                } else {
                    runCatching { micRecord?.release() }
                    micRecord = null
                }
            }
        }

        if ((mode == AudioSourceMode.INTERNAL || mode == AudioSourceMode.INTERNAL_AND_MIC) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        ) {
            internalRecord = runCatching {
                val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()

                AudioRecord.Builder()
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(bufferBytes)
                    .setAudioPlaybackCaptureConfig(captureConfig)
                    .build()
                    .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
            }.getOrNull()
            if (internalRecord != null) {
                val started = runCatching {
                    internalRecord?.startRecording()
                    internalRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING
                }.getOrDefault(false)
                if (started) {
                    createdAny = true
                } else {
                    runCatching { internalRecord?.release() }
                    internalRecord = null
                }
            }
        }

        if (!createdAny) {
            releaseAudioRecords()
            return false
        }

        return runCatching {
            val aFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate,
                1,
            ).apply {
                setInteger(
                    MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC,
                )
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            val aCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            aCodec.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aCodec.start()
            audioEncoder = aCodec
            true
        }.getOrElse {
            releaseAudioRecords()
            false
        }
    }

    private fun releaseAudioRecords() {
        runCatching { micRecord?.stop() }
        runCatching { micRecord?.release() }
        micRecord = null
        runCatching { internalRecord?.stop() }
        runCatching { internalRecord?.release() }
        internalRecord = null
    }

    private fun drainVideoEncoder() {
        val encoder = videoEncoder ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        var stopWaitStartMs = 0L

        while (true) {
            val outputIndex = try {
                encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
            } catch (_: Exception) {
                break
            }

            if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!isRunning.get() && !isStopping.get()) break
                if (isStopping.get() && !isRunning.get()) {
                    if (stopWaitStartMs == 0L) {
                        stopWaitStartMs = System.currentTimeMillis()
                    } else if (System.currentTimeMillis() - stopWaitStartMs > 1800L) {
                        break
                    }
                    continue
                }
            } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                synchronized(muxerLock) {
                    val muxer = mediaMuxer ?: return
                    if (videoTrackIndex < 0) {
                        videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                        tryStartMuxerLocked()
                    }
                }
            } else if (outputIndex >= 0) {
                stopWaitStartMs = 0L
                val encodedData = encoder.getOutputBuffer(outputIndex)
                val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                if (encodedData != null && bufferInfo.size > 0 && !isConfig && !isPaused.get()) {
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)

                    val adjustedPts = computeNormalizedPtsUs()
                    val safePts = if (adjustedPts <= lastVideoPtsUs) lastVideoPtsUs + 1L else adjustedPts
                    lastVideoPtsUs = safePts

                    val writeInfo = MediaCodec.BufferInfo().apply {
                        set(0, bufferInfo.size, safePts, bufferInfo.flags)
                    }

                    writeOrQueueSample(
                        isVideo = true,
                        buffer = encodedData,
                        info = writeInfo,
                    )
                }

                encoder.releaseOutputBuffer(outputIndex, false)
                if (isEos) break
            }
        }
    }

    private fun feedAudioLoop(mode: AudioSourceMode) {
        val encoder = audioEncoder ?: return
        val chunkShorts = 1024
        val micBuf = ShortArray(chunkShorts)
        val internalBuf = ShortArray(chunkShorts)
        val mixedBytes = ByteArray(chunkShorts * 2)
        var totalFramesFed = 0L
        var lastLevelUiPushMs = 0L
        var consecutiveEmptyReads = 0

        while (isRunning.get() && scope.isActive) {
            val micRead = micRecord?.read(micBuf, 0, chunkShorts) ?: 0
            val internalRead = internalRecord?.read(internalBuf, 0, chunkShorts) ?: 0

            val sampleCount = maxOf(micRead.coerceAtLeast(0), internalRead.coerceAtLeast(0))
            if (sampleCount <= 0) {
                consecutiveEmptyReads++
                if (consecutiveEmptyReads > 40 && !muxerStarted) {
                    synchronized(muxerLock) {
                        expectAudioTrack = false
                        tryStartMuxerLocked()
                    }
                    break
                }
                Thread.sleep(10L)
                continue
            }
            consecutiveEmptyReads = 0

            if (isPaused.get()) {
                Thread.sleep(10L)
                continue
            }

            var micSumSq = 0.0
            var internalSumSq = 0.0
            val curMicGain = micGain
            val curInternalGain = internalGain

            for (i in 0 until sampleCount) {
                val m = if (i < micRead) micBuf[i] else 0
                val intSample = if (i < internalRead) internalBuf[i] else 0

                micSumSq += (m * m).toDouble()
                internalSumSq += (intSample * intSample).toDouble()

                val combined = when (mode) {
                    AudioSourceMode.MIC -> (m * curMicGain).roundToInt()
                    AudioSourceMode.INTERNAL -> (intSample * curInternalGain).roundToInt()
                    AudioSourceMode.INTERNAL_AND_MIC -> {
                        val mPart = if (micRecord != null) m * curMicGain else 0f
                        val iPart = if (internalRecord != null) intSample * curInternalGain else 0f
                        (mPart + iPart).roundToInt()
                    }
                    AudioSourceMode.MUTE -> 0
                }.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

                mixedBytes[i * 2] = (combined.toInt() and 0xFF).toByte()
                mixedBytes[i * 2 + 1] = ((combined.toInt() shr 8) and 0xFF).toByte()
            }

            val nowMs = System.currentTimeMillis()
            if (nowMs - lastLevelUiPushMs >= 65L) {
                lastLevelUiPushMs = nowMs
                val micRms = if (micRead > 0) {
                    (sqrt(micSumSq / micRead) / 14000.0).toFloat().coerceIn(0f, 1f)
                } else 0f
                val intRms = if (internalRead > 0) {
                    (sqrt(internalSumSq / internalRead) / 14000.0).toFloat().coerceIn(0f, 1f)
                } else 0f
                onAudioLevels(micRms, intRms)
            }

            val inputIndex = try {
                encoder.dequeueInputBuffer(10_000L)
            } catch (_: Exception) {
                break
            }
            if (inputIndex >= 0) {
                val inputBuffer = encoder.getInputBuffer(inputIndex)
                if (inputBuffer != null) {
                    inputBuffer.clear()
                    val bytesToWrite = min(sampleCount * 2, inputBuffer.remaining())
                    inputBuffer.put(mixedBytes, 0, bytesToWrite)
                    val ptsUs = (totalFramesFed * 1_000_000L) / 44100L
                    totalFramesFed += (bytesToWrite / 2)
                    encoder.queueInputBuffer(inputIndex, 0, bytesToWrite, ptsUs, 0)
                }
            }
        }

        runCatching {
            val endIndex = encoder.dequeueInputBuffer(10_000L)
            if (endIndex >= 0) {
                val ptsUs = (totalFramesFed * 1_000_000L) / 44100L
                encoder.queueInputBuffer(
                    endIndex,
                    0,
                    0,
                    ptsUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                )
            }
        }
    }

    private fun drainAudioEncoder() {
        val encoder = audioEncoder ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        var stopWaitStartMs = 0L

        while (true) {
            val outputIndex = try {
                encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
            } catch (_: Exception) {
                break
            }

            if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!isRunning.get() && !isStopping.get()) break
                if (isStopping.get() && !isRunning.get()) {
                    if (stopWaitStartMs == 0L) {
                        stopWaitStartMs = System.currentTimeMillis()
                    } else if (System.currentTimeMillis() - stopWaitStartMs > 1800L) {
                        break
                    }
                    continue
                }
            } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                stopWaitStartMs = 0L
                synchronized(muxerLock) {
                    val muxer = mediaMuxer ?: return
                    if (audioTrackIndex < 0) {
                        audioTrackIndex = muxer.addTrack(encoder.outputFormat)
                        tryStartMuxerLocked()
                    }
                }
            } else if (outputIndex >= 0) {
                stopWaitStartMs = 0L
                val encodedData = encoder.getOutputBuffer(outputIndex)
                val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                if (encodedData != null && bufferInfo.size > 0 && !isConfig) {
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)

                    val pts = if (bufferInfo.presentationTimeUs <= lastAudioPtsUs) {
                        lastAudioPtsUs + 1L
                    } else {
                        bufferInfo.presentationTimeUs
                    }
                    lastAudioPtsUs = pts

                    val writeInfo = MediaCodec.BufferInfo().apply {
                        set(0, bufferInfo.size, pts, bufferInfo.flags)
                    }

                    writeOrQueueSample(
                        isVideo = false,
                        buffer = encodedData,
                        info = writeInfo,
                    )
                }

                encoder.releaseOutputBuffer(outputIndex, false)
                if (isEos) break
            }
        }
    }

    private fun writeOrQueueSample(
        isVideo: Boolean,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
    ) {
        synchronized(muxerLock) {
            val muxer = mediaMuxer ?: return
            if (muxerStarted) {
                val trackIndex = if (isVideo) videoTrackIndex else audioTrackIndex
                if (trackIndex >= 0) {
                    runCatching { muxer.writeSampleData(trackIndex, buffer, info) }
                }
            } else {
                val bytes = ByteArray(info.size)
                buffer.get(bytes)
                val targetList = if (isVideo) pendingVideoSamples else pendingAudioSamples
                if (targetList.size < 240) {
                    targetList.add(QueuedSample(bytes, info))
                }
            }
        }
    }

    private fun tryStartMuxerLocked() {
        val muxer = mediaMuxer ?: return
        if (muxerStarted) return
        val videoReady = videoTrackIndex >= 0
        val audioReady = !expectAudioTrack || audioTrackIndex >= 0
        if (videoReady && audioReady) {
            muxer.start()
            muxerStarted = true
            pendingVideoSamples.forEach { sample ->
                runCatching {
                    muxer.writeSampleData(
                        videoTrackIndex,
                        ByteBuffer.wrap(sample.data),
                        sample.info,
                    )
                }
            }
            pendingVideoSamples.clear()
            if (audioTrackIndex >= 0) {
                pendingAudioSamples.forEach { sample ->
                    runCatching {
                        muxer.writeSampleData(
                            audioTrackIndex,
                            ByteBuffer.wrap(sample.data),
                            sample.info,
                        )
                    }
                }
            }
            pendingAudioSamples.clear()
        }
    }

    private fun computeNormalizedPtsUs(): Long {
        val elapsedUs = (System.nanoTime() - startTimeNs) / 1000L
        return (elapsedUs - totalPausedUs).coerceAtLeast(0L)
    }

    private fun queryDisplayDimensions(): Triple<Int, Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val densityDpi = context.resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            Triple(bounds.width().coerceAtLeast(480), bounds.height().coerceAtLeast(640), densityDpi)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Triple(dm.widthPixels.coerceAtLeast(480), dm.heightPixels.coerceAtLeast(640), dm.densityDpi)
        }
    }

    private fun computeTargetSize(
        rawWidth: Int,
        rawHeight: Int,
        targetShortEdge: Int,
    ): Pair<Int, Int> {
        if (targetShortEdge <= 0) {
            return alignTo16(rawWidth) to alignTo16(rawHeight)
        }
        val shortSide = min(rawWidth, rawHeight).coerceAtLeast(1)
        val scale = if (shortSide > targetShortEdge) {
            targetShortEdge.toFloat() / shortSide.toFloat()
        } else {
            1f
        }
        val scaledW = (rawWidth * scale).roundToInt()
        val scaledH = (rawHeight * scale).roundToInt()
        return alignTo16(scaledW) to alignTo16(scaledH)
    }

    private fun alignTo16(value: Int): Int {
        val clamped = value.coerceAtLeast(256)
        return ((clamped + 8) / 16) * 16
    }
}
