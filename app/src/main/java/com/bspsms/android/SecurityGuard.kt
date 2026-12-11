package com.bspsms.android

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest

/**
 * Layer 2 + 3 of the app protection: tells the SERVER what this app copy and this phone look like
 * (signing certificate, root / emulator / debugger / hooking). The server decides what to do with it
 * (SECURITY_MODE in Script Properties), so a wrong guess here can never lock everybody out by itself.
 */
object SecurityGuard {

    data class Report(
        val sig: String,
        val rooted: Boolean,
        val emulator: Boolean,
        val hooking: Boolean,
        val debugger: Boolean,
        val debuggableBuild: Boolean,
        val appVersion: String
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("sig", sig).put("rooted", rooted).put("emulator", emulator)
            .put("hooking", hooking).put("debugger", debugger)
            .put("debuggableBuild", debuggableBuild).put("appVersion", appVersion).put("appVersionCode", BuildConfig.VERSION_CODE)
    }

    @Volatile private var fridaPortOpen = false

    /** Call once at start: the Frida port probe needs a background thread. */
    fun warmUp() {
        Thread {
            fridaPortOpen = runCatching {
                Socket().use { s -> s.connect(InetSocketAddress("127.0.0.1", 27042), 150); true }
            }.getOrDefault(false)
        }.start()
    }

    fun report(ctx: Context): Report {
        val debuggable = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty() }.getOrDefault("")
        return Report(
            sig = signatureSha256(ctx),
            rooted = isRooted(),
            emulator = isEmulator(),
            hooking = hasHooking() || fridaPortOpen,
            debugger = Debug.isDebuggerConnected() || Debug.waitingForDebugger(),
            debuggableBuild = debuggable,
            appVersion = version
        )
    }

    private fun signatureSha256(ctx: Context): String = runCatching {
        val pm = ctx.packageManager
        val bytes: ByteArray? = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            val info = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES)
            @Suppress("DEPRECATION")
            info.signatures?.firstOrNull()?.toByteArray()
        }
        if (bytes == null) "" else MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }.getOrDefault("")

    private fun isRooted(): Boolean {
        val paths = listOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/app/Superuser.apk",
            "/data/local/bin/su", "/data/local/xbin/su", "/sbin/.magisk", "/data/adb/magisk"
        )
        if (paths.any { runCatching { File(it).exists() }.getOrDefault(false) }) return true
        return Build.TAGS?.contains("test-keys") == true
    }

    private fun isEmulator(): Boolean {
        val f = Build.FINGERPRINT.orEmpty().lowercase()
        val m = Build.MODEL.orEmpty().lowercase()
        val h = Build.HARDWARE.orEmpty().lowercase()
        val p = Build.PRODUCT.orEmpty().lowercase()
        return f.startsWith("generic") || f.contains("emulator") || f.contains("vbox") ||
            m.contains("emulator") || m.contains("android sdk built for") || m.contains("sdk_gphone") ||
            h.contains("goldfish") || h.contains("ranchu") || p.contains("sdk_gphone") || p == "sdk"
    }

    private fun hasHooking(): Boolean = runCatching {
        File("/proc/self/maps").useLines { lines ->
            lines.any { l ->
                val x = l.lowercase()
                x.contains("frida") || x.contains("xposed") || x.contains("substrate") || x.contains("lsposed")
            }
        }
    }.getOrDefault(false)
}
