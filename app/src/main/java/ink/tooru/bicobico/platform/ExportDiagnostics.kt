package ink.tooru.bicobico.platform

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Environment
import android.provider.MediaStore
import ink.tooru.bicobico.data.Diagnostics
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun Context.appVersion(): String {
    val info = packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    return "版本 ${info.versionName}  ·  构建号 ${info.longVersionCode}"
}

internal suspend fun Context.diagnosticReport(): DiagnosticReport = withContext(Dispatchers.IO) {
    val history = Diagnostics.recent()
    val now = System.currentTimeMillis()
    DiagnosticReport(now,deviceChecks(now),history)
}

internal data class DiagnosticExport(val name: String, val uri: Uri) {
    fun shareChooser(): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData = ClipData.newRawUri(name,uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send,"分享诊断包").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

internal suspend fun Context.exportDiagnostics(report: DiagnosticReport): DiagnosticExport = withContext(Dispatchers.IO) {
    val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
    val name = "CinePerch-Diagnostics-$stamp.zip"
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, name)
        put(MediaStore.Downloads.MIME_TYPE, "application/zip")
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = requireNotNull(contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
    try {
        requireNotNull(contentResolver.openOutputStream(uri)).use { report.write(it) }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        check(contentResolver.update(uri, values, null, null) == 1)
        DiagnosticExport(name,uri)
    } catch (e: Exception) {
        contentResolver.delete(uri, null, null)
        throw e
    }
}
