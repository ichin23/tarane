package org.ytm.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

internal const val OFFICIAL_RELEASE_SHA256 =
    "C3:F1:1E:13:70:0B:02:91:96:A3:88:D5:3D:C4:CC:CE:15:69:6B:95:34:7C:F3:E1:60:1E:F6:43:53:E9:98:71"

internal const val TARANE_SOURCE_URL = "https://github.com/manish0467/tarane"

internal enum class BuildProvenance {
    OFFICIAL,
    FDROID,
    DEBUG,
    UNOFFICIAL,
}

internal fun formatCertSha256(certBytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256")
        .digest(certBytes)
        .joinToString(":") { "%02X".format(it) }

internal fun classifyBuildProvenance(
    isDebug: Boolean,
    isFdroid: Boolean,
    packageName: String,
    signingSha256: String?,
): BuildProvenance = when {
    isDebug -> BuildProvenance.DEBUG
    isFdroid -> BuildProvenance.FDROID
    packageName == "app.tarane" && signingSha256.equals(OFFICIAL_RELEASE_SHA256, ignoreCase = true) ->
        BuildProvenance.OFFICIAL
    else -> BuildProvenance.UNOFFICIAL
}

internal fun Context.signingCertificateSha256(): String? = runCatching {
    val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val info = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signingInfo = info.signingInfo ?: return null
        val signatures = if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
        signatures.firstOrNull()?.toByteArray()
    } else {
        @Suppress("DEPRECATION")
        val info = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
        @Suppress("DEPRECATION")
        info.signatures?.firstOrNull()?.toByteArray()
    }
    certBytes?.let(::formatCertSha256)
}.getOrNull()

internal fun Context.buildProvenance(): BuildProvenance = classifyBuildProvenance(
    isDebug = BuildConfig.DEBUG,
    isFdroid = !BuildConfig.SELF_UPDATE,
    packageName = packageName,
    signingSha256 = signingCertificateSha256(),
)

internal fun BuildProvenance.summary(fingerprint: String?): String = when (this) {
    BuildProvenance.OFFICIAL -> {
        val short = fingerprint?.let { "${it.take(8)}…${it.takeLast(8)}" } ?: "verified"
        "Official signed release · $short"
    }
    BuildProvenance.FDROID -> "F-Droid build · Verified open-source build"
    BuildProvenance.DEBUG -> "Debug build · Local development"
    BuildProvenance.UNOFFICIAL -> "Unofficial modified build — official Tarane is free at github.com/manish0467/tarane"
}
