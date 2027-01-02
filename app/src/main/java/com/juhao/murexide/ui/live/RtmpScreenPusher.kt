package com.juhao.murexide.ui.live

import android.net.Uri
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import javax.net.ssl.SSLSocketFactory

/**
 * 轻量级纯 Kotlin RTMP 1.0 H.264 推流客户端（零外部依赖，控制安装包体积）：
 * 支持 rtmp:// 与 rtmps://，将 MediaCodec 输出的 Annex-B H.264 帧实时封装为 FLV AVC 包推流。
 */
internal class RtmpScreenPusher(
    private val rtmpBaseUrl: String,
    private val streamKey: String,
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val bitrateBps: Int
) {
    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: BufferedOutputStream? = null
    @Volatile private var connected = false
    private var chunkSizeOut = 4096
    private var startTimeMs = 0L
    private var sequenceHeaderSent = false
    private var cachedSps: ByteArray? = null
    private var cachedPps: ByteArray? = null

    fun connect(): Result<Unit> = runCatching {
        val parsed = parseRtmpEndpoint(rtmpBaseUrl, streamKey)
        val rawSocket = if (parsed.isTls) {
            SSLSocketFactory.getDefault().createSocket()
        } else {
            Socket()
        }
        rawSocket.tcpNoDelay = true
        rawSocket.soTimeout = 10_000
        rawSocket.connect(InetSocketAddress(parsed.host, parsed.port), 8_000)
        socket = rawSocket
        val inStream = DataInputStream(BufferedInputStream(rawSocket.getInputStream()))
        val outStream = BufferedOutputStream(rawSocket.getOutputStream())
        input = inStream
        output = outStream

        performHandshake(inStream, outStream)
        sendSetChunkSize(outStream, chunkSizeOut)
        sendConnectCommand(outStream, parsed.app, parsed.tcUrl)
        drainServerAck(inStream, timeoutMs = 1500)
        sendReleaseAndFcPublish(outStream, parsed.streamName)
        sendCreateStream(outStream)
        drainServerAck(inStream, timeoutMs = 800)
        sendPublish(outStream, parsed.streamName)
        drainServerAck(inStream, timeoutMs = 800)
        sendMetadata(outStream)

        startTimeMs = System.currentTimeMillis()
        connected = true
    }.onFailure {
        close()
    }

    @Synchronized
    fun sendH264Frame(annexB: ByteArray, isKeyFrame: Boolean) {
        val out = output ?: return
        if (!connected || annexB.isEmpty()) return

        val nalus = splitAnnexBNalus(annexB)
        if (nalus.isEmpty()) return

        val frameNalus = ArrayList<ByteArray>(nalus.size)
        for (nalu in nalus) {
            if (nalu.isEmpty()) continue
            val nalType = nalu[0].toInt() and 0x1F
            when (nalType) {
                7 -> cachedSps = nalu
                8 -> cachedPps = nalu
                else -> frameNalus.add(nalu)
            }
        }

        val sps = cachedSps
        val pps = cachedPps
        if (!sequenceHeaderSent && sps != null && pps != null) {
            val avcConfig = buildAvcSequenceHeaderTag(sps, pps)
            writeRtmpMessage(out, csid = 6, timestamp = 0, typeId = 9, streamId = 1, payload = avcConfig)
            sequenceHeaderSent = true
        }

        if (frameNalus.isEmpty() || !sequenceHeaderSent) return

        val ts = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(0L).toInt()
        val flvVideo = buildAvcVideoFrameTag(frameNalus, isKeyFrame)
        writeRtmpMessage(out, csid = 6, timestamp = ts, typeId = 9, streamId = 1, payload = flvVideo)
    }

    fun close() {
        connected = false
        runCatching { output?.flush() }
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null
        output = null
        socket = null
    }

    private data class RtmpEndpoint(
        val isTls: Boolean,
        val host: String,
        val port: Int,
        val app: String,
        val tcUrl: String,
        val streamName: String
    )

    private fun parseRtmpEndpoint(rawUrl: String, rawKey: String): RtmpEndpoint {
        val cleanedUrl = rawUrl.trim().trimEnd('/')
        val cleanedKey = rawKey.trim().trimStart('/')
        require(cleanedUrl.startsWith("rtmp://", ignoreCase = true) || cleanedUrl.startsWith("rtmps://", ignoreCase = true)) {
            "推流地址必须以 rtmp:// 或 rtmps:// 开头"
        }
        val uri = Uri.parse(cleanedUrl)
        val isTls = uri.scheme.equals("rtmps", ignoreCase = true)
        val host = uri.host?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("无效的推流服务器地址")
        val port = if (uri.port > 0) uri.port else if (isTls) 443 else 1935
        val pathSegments = uri.pathSegments.orEmpty().filter { it.isNotBlank() }
        val app: String
        val streamName: String
        if (cleanedKey.isNotBlank()) {
            app = pathSegments.joinToString("/").ifBlank { "live" }
            streamName = cleanedKey
        } else {
            require(pathSegments.size >= 2) { "请填写推流码（Stream Key）" }
            app = pathSegments.dropLast(1).joinToString("/")
            streamName = pathSegments.last()
        }
        val tcUrl = "${uri.scheme?.lowercase()}://$host:$port/$app"
        return RtmpEndpoint(isTls, host, port, app, tcUrl, streamName)
    }

    private fun performHandshake(inStream: DataInputStream, outStream: BufferedOutputStream) {
        val c1 = ByteArray(1536)
        SecureRandom().nextBytes(c1)
        for (i in 0 until 8) c1[i] = 0
        outStream.write(0x03) // C0
        outStream.write(c1)   // C1
        outStream.flush()

        val s0 = inStream.readByte().toInt()
        if (s0 != 0x03) throw IOException("不支持的 RTMP 版本: $s0")
        val s1 = ByteArray(1536)
        inStream.readFully(s1)
        val s2 = ByteArray(1536)
        inStream.readFully(s2)

        // C2 echoes S1
        outStream.write(s1)
        outStream.flush()
    }

    private fun drainServerAck(inStream: DataInputStream, timeoutMs: Int) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val buf = ByteArray(2048)
        while (System.currentTimeMillis() < deadline) {
            val avail = inStream.available()
            if (avail > 0) {
                inStream.read(buf, 0, minOf(avail, buf.size))
                Thread.sleep(40)
            } else {
                Thread.sleep(50)
                if (inStream.available() == 0) break
            }
        }
    }

    private fun sendSetChunkSize(out: OutputStream, size: Int) {
        val payload = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(size).array()
        writeRtmpMessage(out, csid = 2, timestamp = 0, typeId = 1, streamId = 0, payload = payload)
    }

    private fun sendConnectCommand(out: OutputStream, app: String, tcUrl: String) {
        val body = ByteArrayOutputStream().apply {
            writeAmfString(this, "connect")
            writeAmfNumber(this, 1.0)
            write(0x03) // AMF0 Object start
            writeAmfPropString(this, "app", app)
            writeAmfPropString(this, "type", "nonprivate")
            writeAmfPropString(this, "tcUrl", tcUrl)
            writeAmfPropNumber(this, "fpad", 0.0)
            writeAmfPropNumber(this, "capabilities", 15.0)
            writeAmfPropNumber(this, "audioCodecs", 0x0400.toDouble())
            writeAmfPropNumber(this, "videoCodecs", 0x0080.toDouble())
            writeAmfObjectEnd(this)
        }.toByteArray()
        writeRtmpMessage(out, csid = 3, timestamp = 0, typeId = 20, streamId = 0, payload = body)
    }

    private fun sendReleaseAndFcPublish(out: OutputStream, streamName: String) {
        val release = ByteArrayOutputStream().apply {
            writeAmfString(this, "releaseStream")
            writeAmfNumber(this, 2.0)
            write(0x05) // null
            writeAmfString(this, streamName)
        }.toByteArray()
        writeRtmpMessage(out, csid = 3, timestamp = 0, typeId = 20, streamId = 0, payload = release)

        val fcPublish = ByteArrayOutputStream().apply {
            writeAmfString(this, "FCPublish")
            writeAmfNumber(this, 3.0)
            write(0x05)
            writeAmfString(this, streamName)
        }.toByteArray()
        writeRtmpMessage(out, csid = 3, timestamp = 0, typeId = 20, streamId = 0, payload = fcPublish)
    }

    private fun sendCreateStream(out: OutputStream) {
        val body = ByteArrayOutputStream().apply {
            writeAmfString(this, "createStream")
            writeAmfNumber(this, 4.0)
            write(0x05)
        }.toByteArray()
        writeRtmpMessage(out, csid = 3, timestamp = 0, typeId = 20, streamId = 0, payload = body)
    }

    private fun sendPublish(out: OutputStream, streamName: String) {
        val body = ByteArrayOutputStream().apply {
            writeAmfString(this, "publish")
            writeAmfNumber(this, 5.0)
            write(0x05)
            writeAmfString(this, streamName)
            writeAmfString(this, "live")
        }.toByteArray()
        writeRtmpMessage(out, csid = 8, timestamp = 0, typeId = 20, streamId = 1, payload = body)
    }

    private fun sendMetadata(out: OutputStream) {
        val body = ByteArrayOutputStream().apply {
            writeAmfString(this, "@setDataFrame")
            writeAmfString(this, "onMetaData")
            write(0x08) // ECMA Array
            writeIntBE(this, 5)
            writeAmfPropNumber(this, "width", width.toDouble())
            writeAmfPropNumber(this, "height", height.toDouble())
            writeAmfPropNumber(this, "framerate", fps.toDouble())
            writeAmfPropNumber(this, "videodatarate", (bitrateBps / 1000).toDouble())
            writeAmfPropNumber(this, "videocodecid", 7.0)
            writeAmfObjectEnd(this)
        }.toByteArray()
        writeRtmpMessage(out, csid = 4, timestamp = 0, typeId = 18, streamId = 1, payload = body)
    }

    private fun buildAvcSequenceHeaderTag(sps: ByteArray, pps: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0x17) // keyframe + AVC
        out.write(0x00) // AVC sequence header
        out.write(0x00); out.write(0x00); out.write(0x00) // composition time
        out.write(0x01) // configurationVersion
        out.write(if (sps.size > 1) sps[1].toInt() else 0x42)
        out.write(if (sps.size > 2) sps[2].toInt() else 0x00)
        out.write(if (sps.size > 3) sps[3].toInt() else 0x1E)
        out.write(0xFF) // lengthSizeMinusOne = 3 (4-byte length)
        out.write(0xE1) // numOfSPS = 1
        out.write((sps.size ushr 8) and 0xFF)
        out.write(sps.size and 0xFF)
        out.write(sps)
        out.write(0x01) // numOfPPS = 1
        out.write((pps.size ushr 8) and 0xFF)
        out.write(pps.size and 0xFF)
        out.write(pps)
        return out.toByteArray()
    }

    private fun buildAvcVideoFrameTag(nalus: List<ByteArray>, isKeyFrame: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(if (isKeyFrame) 0x17 else 0x27)
        out.write(0x01) // AVC NALU
        out.write(0x00); out.write(0x00); out.write(0x00)
        for (nalu in nalus) {
            writeIntBE(out, nalu.size)
            out.write(nalu)
        }
        return out.toByteArray()
    }

    private fun writeRtmpMessage(
        out: OutputStream,
        csid: Int,
        timestamp: Int,
        typeId: Int,
        streamId: Int,
        payload: ByteArray
    ) {
        val ts24 = if (timestamp >= 0xFFFFFF) 0xFFFFFF else timestamp
        val length = payload.size
        var offset = 0
        var firstChunk = true
        while (offset < length || (length == 0 && firstChunk)) {
            val chunkLen = minOf(chunkSizeOut, length - offset)
            if (firstChunk) {
                // Format 0 chunk header (12 bytes)
                out.write(csid and 0x3F)
                out.write((ts24 ushr 16) and 0xFF)
                out.write((ts24 ushr 8) and 0xFF)
                out.write(ts24 and 0xFF)
                out.write((length ushr 16) and 0xFF)
                out.write((length ushr 8) and 0xFF)
                out.write(length and 0xFF)
                out.write(typeId and 0xFF)
                // Message Stream ID is little-endian in RTMP
                out.write(streamId and 0xFF)
                out.write((streamId ushr 8) and 0xFF)
                out.write((streamId ushr 16) and 0xFF)
                out.write((streamId ushr 24) and 0xFF)
                if (ts24 == 0xFFFFFF) {
                    writeIntBE(out, timestamp)
                }
                firstChunk = false
            } else {
                // Format 3 continuation chunk header (1 byte)
                out.write(0xC0 or (csid and 0x3F))
                if (ts24 == 0xFFFFFF) {
                    writeIntBE(out, timestamp)
                }
            }
            if (chunkLen > 0) {
                out.write(payload, offset, chunkLen)
                offset += chunkLen
            } else {
                break
            }
        }
        out.flush()
    }

    private fun splitAnnexBNalus(data: ByteArray): List<ByteArray> {
        val starts = ArrayList<Pair<Int, Int>>()
        var i = 0
        while (i + 3 < data.size) {
            if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                if (data[i + 2] == 1.toByte()) {
                    starts.add(i to 3)
                    i += 3
                    continue
                } else if (i + 3 < data.size && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte()) {
                    starts.add(i to 4)
                    i += 4
                    continue
                }
            }
            i++
        }
        if (starts.isEmpty()) return listOf(data)
        val out = ArrayList<ByteArray>(starts.size)
        for (idx in starts.indices) {
            val payloadStart = starts[idx].first + starts[idx].second
            val payloadEnd = if (idx + 1 < starts.size) starts[idx + 1].first else data.size
            if (payloadEnd > payloadStart) {
                out.add(data.copyOfRange(payloadStart, payloadEnd))
            }
        }
        return out
    }

    private fun writeAmfString(out: OutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        out.write(0x02)
        out.write((bytes.size ushr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
    }

    private fun writeAmfNumber(out: OutputStream, value: Double) {
        out.write(0x00)
        val bits = java.lang.Double.doubleToRawLongBits(value)
        for (shift in 56 downTo 0 step 8) {
            out.write(((bits ushr shift) and 0xFF).toInt())
        }
    }

    private fun writeAmfPropName(out: OutputStream, name: String) {
        val bytes = name.toByteArray(Charsets.UTF_8)
        out.write((bytes.size ushr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
    }

    private fun writeAmfPropString(out: OutputStream, name: String, value: String) {
        writeAmfPropName(out, name)
        writeAmfString(out, value)
    }

    private fun writeAmfPropNumber(out: OutputStream, name: String, value: Double) {
        writeAmfPropName(out, name)
        writeAmfNumber(out, value)
    }

    private fun writeAmfObjectEnd(out: OutputStream) {
        out.write(0x00); out.write(0x00); out.write(0x09)
    }

    private fun writeIntBE(out: OutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }
}
