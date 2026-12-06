package com.example.j2me.midp

import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.vm.VmArray
import com.example.j2me.vm.VmObject
import com.example.j2me.vm.VmThrownException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Modular extension helper for CLDC 1.1 I/O, GCF HttpConnection (profile-gated),
 * MMAPI ToneControl, OEM vendor APIs (Samsung, Siemens, Motorola, Sony Ericsson),
 * and non-fatal optional JSR stubs (Bluetooth, Location, PIM, SVG/M2G).
 */
internal object VendorAndCldcExtension {

    fun openGcfConnection(
        url: String,
        allowNetworking: Boolean
    ): VmObject {
        if ((url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))) {
            if (!allowNetworking) {
                DiagnosticsLogger.log("NET", "Blocked HTTP connection ($url): networking disabled in profile", DiagnosticLogLevel.WARN)
                throw VmThrownException(VmObject("java/io/IOException", hashMapOf("detailMessage" to "Networking disabled in game profile")))
            }
            val conn = runCatching {
                (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                }
            }.getOrElse { err ->
                throw VmThrownException(VmObject("java/io/IOException", hashMapOf("detailMessage" to (err.message ?: "HTTP connection failed"))))
            }
            return VmObject("javax/microedition/io/HttpConnection", nativeObj = HttpState(url, conn))
        }
        DiagnosticsLogger.log("NET", "Unsupported GCF protocol fallback: $url", DiagnosticLogLevel.WARN)
        throw VmThrownException(VmObject("java/io/IOException", hashMapOf("detailMessage" to "Unsupported protocol: $url")))
    }

    private class HttpState(
        val url: String,
        val conn: HttpURLConnection,
        var postBuffer: ByteArrayOutputStream? = null
    )

    fun handleHttpConnection(
        name: String,
        receiver: Any?,
        args: List<Any?>,
        asJavaString: (Any?) -> String?
    ): Pair<Boolean, Any?> {
        val obj = receiver as? VmObject ?: return false to null
        val state = obj.nativeObj as? HttpState
        return try {
            when (name) {
                "setRequestMethod" -> {
                    state?.conn?.requestMethod = asJavaString(args.firstOrNull()) ?: "GET"
                    true to Unit
                }
                "getRequestMethod" -> true to (state?.conn?.requestMethod ?: "GET")
                "setRequestProperty" -> {
                    val k = asJavaString(args.getOrNull(0)) ?: ""
                    val v = asJavaString(args.getOrNull(1)) ?: ""
                    if (k.isNotEmpty()) state?.conn?.setRequestProperty(k, v)
                    true to Unit
                }
                "getRequestProperty" -> true to state?.conn?.getRequestProperty(asJavaString(args.firstOrNull()) ?: "")
                "getURL" -> true to (state?.url ?: "")
                "getProtocol" -> true to (state?.conn?.url?.protocol ?: "http")
                "getHost" -> true to (state?.conn?.url?.host ?: "")
                "getPort" -> true to (state?.conn?.url?.port?.takeIf { it > 0 } ?: 80)
                "getFile" -> true to (state?.conn?.url?.file ?: "/")
                "getResponseCode" -> {
                    flushPendingPost(state)
                    true to (state?.conn?.responseCode ?: 200)
                }
                "getResponseMessage" -> {
                    flushPendingPost(state)
                    true to (state?.conn?.responseMessage ?: "OK")
                }
                "getHeaderField" -> {
                    val key = args.firstOrNull()
                    val res = if (key is Int) state?.conn?.getHeaderField(key)
                    else state?.conn?.getHeaderField(asJavaString(key))
                    true to res
                }
                "getHeaderFieldKey" -> true to state?.conn?.getHeaderFieldKey(VmArray.toInt(args.firstOrNull()))
                "getLength" -> true to (state?.conn?.contentLength?.toLong() ?: -1L)
                "getType" -> true to (state?.conn?.contentType ?: "application/octet-stream")
                "getEncoding" -> true to state?.conn?.contentEncoding
                "openInputStream" -> {
                    flushPendingPost(state)
                    val stream = state?.conn?.inputStream ?: ByteArrayInputStream(ByteArray(0))
                    true to VmObject("java/io/ByteArrayInputStream", nativeObj = stream)
                }
                "openDataInputStream" -> {
                    flushPendingPost(state)
                    val stream = state?.conn?.inputStream ?: ByteArrayInputStream(ByteArray(0))
                    true to VmObject("java/io/DataInputStream", nativeObj = DataInputStream(stream))
                }
                "openOutputStream" -> {
                    val baos = ByteArrayOutputStream()
                    state?.conn?.doOutput = true
                    state?.postBuffer = baos
                    true to VmObject("java/io/ByteArrayOutputStream", nativeObj = baos)
                }
                "openDataOutputStream" -> {
                    val baos = ByteArrayOutputStream()
                    state?.conn?.doOutput = true
                    state?.postBuffer = baos
                    true to VmObject("java/io/DataOutputStream", nativeObj = DataOutputStream(baos))
                }
                "close" -> {
                    runCatching { state?.conn?.disconnect() }
                    true to Unit
                }
                else -> false to null
            }
        } catch (t: Throwable) {
            throw VmThrownException(VmObject("java/io/IOException", hashMapOf("detailMessage" to (t.message ?: "HTTP error"))))
        }
    }

    private fun flushPendingPost(state: HttpState?) {
        val buf = state?.postBuffer ?: return
        state.postBuffer = null
        val bytes = buf.toByteArray()
        if (bytes.isNotEmpty() && state.conn.doOutput) {
            runCatching {
                state.conn.outputStream.use { it.write(bytes) }
            }
        }
    }

    fun handleVendorOrOptionalApi(
        owner: String,
        name: String,
        receiver: Any?,
        args: List<Any?>,
        audioPlayer: AudioTonePlayer,
        onVibrate: (Int) -> Unit,
        asJavaString: (Any?) -> String?
    ): Pair<Boolean, Any?> {
        val obj = receiver as? VmObject
        return when {
            owner == "javax/microedition/media/control/ToneControl" -> {
                when (name) {
                    "setSequence" -> {
                        val seq = (args.firstOrNull() as? VmArray)?.byteData
                        if (seq != null && seq.size >= 2) {
                            obj?.fields?.set("_toneSequence", seq)
                            // Play first valid MIDI note in tone sequence best-effort
                            val note = seq.firstOrNull { it in 24..108 }?.toInt() ?: 69
                            audioPlayer.playTone(note, 110, 75)
                        }
                        true to Unit
                    }
                    else -> true to Unit
                }
            }

            owner == "com/samsung/util/AudioClip" -> {
                when (name) {
                    "<init>" -> true to Unit
                    "play" -> { audioPlayer.playTone(72, 120, 75); true to Unit }
                    "stop", "pause", "resume" -> true to Unit
                    else -> true to Unit
                }
            }

            owner == "com/samsung/util/Vibration" -> {
                when (name) {
                    "isSupported" -> true to 1
                    "start" -> {
                        onVibrate(VmArray.toInt(args.getOrNull(1)).coerceIn(20, 400))
                        true to Unit
                    }
                    "stop" -> true to Unit
                    else -> true to Unit
                }
            }

            owner == "com/samsung/util/LCDLight" -> {
                when (name) {
                    "isSupported" -> true to 1
                    else -> true to Unit
                }
            }

            owner.startsWith("com/siemens/mp/") -> {
                when (name) {
                    "triggerVibrator" -> { onVibrate(VmArray.toInt(args.firstOrNull()).coerceIn(20, 400)); true to Unit }
                    "play" -> { audioPlayer.playTone(69, 90, 70); true to Unit }
                    "getImage" -> true to VmObject("javax/microedition/lcdui/Image")
                    "getWidth", "getHeight", "getTile", "getFrame" -> true to 0
                    "isVisible" -> true to 1
                    else -> true to Unit
                }
            }

            owner.startsWith("com/motorola/") || owner.startsWith("com/sonyericsson/") -> {
                when (name) {
                    "isSupported", "isAvailable" -> true to 1
                    "vibrate", "startVibra" -> { onVibrate(80); true to Unit }
                    "play" -> { audioPlayer.playTone(70, 90, 70); true to Unit }
                    else -> true to Unit
                }
            }

            owner.startsWith("javax/bluetooth/") ||
                owner.startsWith("javax/microedition/location/") ||
                owner.startsWith("javax/microedition/pim/") ||
                owner.startsWith("javax/microedition/m2g/") -> {
                if (name == "<init>" || name == "getLocalDevice" || name == "getInstance") {
                    DiagnosticsLogger.log("STUB", "Optional API fallback: $owner.$name", DiagnosticLogLevel.WARN)
                }
                when {
                    name == "getLocalDevice" -> true to VmObject(owner)
                    name == "getInstance" -> true to VmObject(owner)
                    name == "getDiscoverable" || name == "setDiscoverable" -> true to 0
                    name == "getFriendlyName" || name == "getBluetoothAddress" -> true to "JAVA_EMU_DEVICE"
                    name == "listPIMLists" -> true to VmArray.references("java/lang/String", 0)
                    name.startsWith("is") -> true to 0
                    name.startsWith("get") && (name.contains("Width") || name.contains("Height")) -> true to 240
                    else -> true to Unit
                }
            }

            else -> false to null
        }
    }
}
