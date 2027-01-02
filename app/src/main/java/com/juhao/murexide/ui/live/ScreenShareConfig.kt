package com.juhao.murexide.ui.live

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.view.Display
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ScreenShareChannel(val id: String, val label: String, val subtitle: String) {
    CAMERA_CHANNEL(
        id = "camera",
        label = "摄像头通道",
        subtitle = "通过通话视频轨道实时传输，自动适配最高清晰度与流畅度，支持图片/视频叠加"
    ),
    RTMP_PUSH(
        id = "rtmp",
        label = "推流码通道",
        subtitle = "使用房间 RTMP 推流地址与推流码直推高码率 H.264 流，适合专业直播与高帧率分享"
    )
}

enum class ScreenQualityPreset(val id: String, val label: String, val maxLongEdge: Int) {
    AUTO_BEST("auto", "自动最优", 1920),
    P720("720p", "720P 流畅", 1280),
    P1080("1080p", "1080P 高清", 1920),
    P1440("1440p", "2K 超清", 2560),
    NATIVE("native", "原画质", 3840)
}

data class ScreenOverlayItem(
    val uriString: String = "",
    val isVideo: Boolean = false,
    val displayName: String = "",
    val enabled: Boolean = false,
    val xFraction: Float = 0.68f,
    val yFraction: Float = 0.08f,
    val scaleFraction: Float = 0.28f,
    val alpha: Float = 0.95f,
    val version: Long = 0L
) {
    val hasMedia: Boolean get() = uriString.isNotBlank()

    fun toJsJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled && hasMedia)
        put("isVideo", isVideo)
        put("x", xFraction.coerceIn(0f, 0.95f).toDouble())
        put("y", yFraction.coerceIn(0f, 0.95f).toDouble())
        put("scale", scaleFraction.coerceIn(0.12f, 0.90f).toDouble())
        put("alpha", alpha.coerceIn(0.15f, 1.0f).toDouble())
        put("version", version)
    }
}

data class ScreenShareConfig(
    val channel: ScreenShareChannel = ScreenShareChannel.CAMERA_CHANNEL,
    val autoOptimal: Boolean = true,
    val qualityPreset: ScreenQualityPreset = ScreenQualityPreset.AUTO_BEST,
    val fps: Int = 60,
    val bitrateMbps: Int = 8,
    val audioMode: String = "none", // "none" | "system" | "mic" | "mix"
    val rtmpUrl: String = "",
    val rtmpStreamKey: String = "",
    val overlay: ScreenOverlayItem = ScreenOverlayItem()
)

data class ResolvedScreenQuality(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrate: Int,
    val summary: String
)

object ScreenQualityCalculator {
    fun resolve(context: Context, config: ScreenShareConfig): ResolvedScreenQuality {
        val metrics = context.resources.displayMetrics
        val rawW = metrics.widthPixels.coerceAtLeast(720)
        val rawH = metrics.heightPixels.coerceAtLeast(720)
        val longEdge = max(rawW, rawH)
        val shortEdge = min(rawW, rawH)
        val isPortrait = rawH >= rawW

        val displayRefresh = runCatching {
            val dm = context.getSystemService(DisplayManager::class.java)
            dm?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f
        }.getOrDefault(60f)

        val encoderCaps = queryAvcMaxCaps()

        val targetLongEdge = if (config.autoOptimal || config.qualityPreset == ScreenQualityPreset.AUTO_BEST) {
            min(longEdge, min(1920, encoderCaps.maxLongEdge))
        } else {
            min(longEdge, min(config.qualityPreset.maxLongEdge, encoderCaps.maxLongEdge))
        }.coerceAtLeast(720)

        val scale = targetLongEdge.toDouble() / longEdge.toDouble()
        var outLong = align16((longEdge * scale).roundToInt()).coerceAtLeast(640)
        var outShort = align16((shortEdge * scale).roundToInt()).coerceAtLeast(360)

        if (outShort > encoderCaps.maxShortEdge) {
            val fixScale = encoderCaps.maxShortEdge.toDouble() / outShort.toDouble()
            outShort = align16(encoderCaps.maxShortEdge)
            outLong = align16((outLong * fixScale).roundToInt())
        }

        val width = if (isPortrait) outShort else outLong
        val height = if (isPortrait) outLong else outShort

        val targetFps = if (config.autoOptimal) {
            val preferred = if (displayRefresh >= 58f && encoderCaps.maxFps >= 60) 60 else 30
            if (config.channel == ScreenShareChannel.CAMERA_CHANNEL) {
                min(preferred, 60)
            } else {
                preferred
            }
        } else {
            config.fps.coerceIn(15, min(60, encoderCaps.maxFps))
        }

        val targetBitrate = if (config.autoOptimal) {
            val pixels = width.toDouble() * height.toDouble()
            val refPixels = 1920.0 * 1080.0
            val baseMbps = (pixels / refPixels) * (if (targetFps >= 50) 10.0 else 6.5)
            val clamped = if (config.channel == ScreenShareChannel.RTMP_PUSH) {
                baseMbps.coerceIn(4.0, 14.0)
            } else {
                baseMbps.coerceIn(3.5, 10.0)
            }
            (clamped * 1_000_000.0).roundToInt()
        } else {
            config.bitrateMbps.coerceIn(2, 20) * 1_000_000
        }

        val mbpsText = String.format("%.1f", targetBitrate / 1_000_000.0)
        return ResolvedScreenQuality(
            width = width,
            height = height,
            fps = targetFps,
            bitrate = targetBitrate,
            summary = "${width}×${height} · ${targetFps}fps · ${mbpsText}Mbps"
        )
    }

    private data class EncoderCaps(val maxLongEdge: Int, val maxShortEdge: Int, val maxFps: Int)

    private fun queryAvcMaxCaps(): EncoderCaps {
        return runCatching {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            var bestLong = 1920
            var bestShort = 1080
            var bestFps = 60
            for (info in list.codecInfos) {
                if (!info.isEncoder) continue
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && info.isSoftwareOnly) continue
                if (!info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }) continue
                val vcaps = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities ?: continue
                bestLong = max(bestLong, vcaps.supportedWidths.upper.coerceAtMost(3840))
                bestShort = max(bestShort, vcaps.supportedHeights.upper.coerceAtMost(2160))
                bestFps = max(bestFps, vcaps.supportedFrameRates.upper.coerceAtMost(60))
            }
            EncoderCaps(bestLong, bestShort, bestFps)
        }.getOrDefault(EncoderCaps(1920, 1080, 60))
    }

    private fun align16(value: Int): Int = ((value + 8) / 16 * 16).coerceAtLeast(16)
}
