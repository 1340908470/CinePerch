package ink.tooru.bicobico.platform

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.Diagnostics
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun Context.appVersion(): String {
    val info = packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    return "版本 ${info.versionName}  ·  构建号 ${info.longVersionCode}"
}

internal suspend fun Context.exportDiagnostics(): String = withContext(Dispatchers.IO) {
    val events = Diagnostics.recent()
    check(events.isNotEmpty())
    val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
    val name = "BiCoBiCo-$stamp.txt"
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, name)
        put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/BiCoBiCo")
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = requireNotNull(contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
    try {
        requireNotNull(contentResolver.openOutputStream(uri)).bufferedWriter().use { writer ->
            writer.appendLine("${getString(R.string.app_name)}  ${appVersion()}")
            writer.appendLine("Android API ${Build.VERSION.SDK_INT}")
            writer.appendLine("脱敏应用日志 · UTC · ${events.size} 条")
            events.forEach { writer.appendLine(it) }
        }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        check(contentResolver.update(uri, values, null, null) == 1)
        name
    } catch (e: Exception) {
        contentResolver.delete(uri, null, null)
        throw e
    }
}
