package ink.tooru.bicobico.platform

import android.content.ContentUris
import android.content.Intent
import android.os.Environment
import ink.tooru.bicobico.content.feedbackBrowserIntent
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import ink.tooru.bicobico.data.AppEvent
import ink.tooru.bicobico.data.Diagnostics
import ink.tooru.bicobico.data.Metric
import java.util.zip.ZipInputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DiagnosticsDeviceTest {
    @Test fun guestNetworkProbe() = runBlocking {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("probe") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.runNetworkProbe(InstrumentationRegistry.getArguments().getString("longTest") == "true") { }
        val report = context.diagnosticReport()
        val latest = report.summary.probes.first()
        android.util.Log.i("GuestProbe",latest.details.joinToString(" | ") { it.first+"="+it.second })
        assertTrue(latest.details.contains("DASH" to "未登录，已跳过 DASH 测试"))
        assertTrue(latest.details.none { it.second.contains("://") })
    }

    @Test fun feedbackOpensOnlyTheFormWithoutAttachingDiagnostics() {
        val intent = feedbackBrowserIntent()
        assertEquals(Intent.ACTION_VIEW,intent.action)
        assertEquals("https",intent.data?.scheme)
        assertEquals("my.feishu.cn",intent.data?.host)
        assertTrue(intent.data?.path.orEmpty().matches(Regex("/share/base/form/[a-zA-Z0-9_-]+")))
        assertNull(intent.data?.query)
        assertNull(intent.clipData)
        assertNull(intent.extras)
        assertTrue(intent.selector?.hasCategory(Intent.CATEGORY_BROWSABLE) == true)
    }

    @Test fun exportAndReadBack() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        Diagnostics.record(AppEvent.HOME_READY)
        Diagnostics.measure(Metric.HTTP,1,200,33)
        val report = context.diagnosticReport()
        val checks = report.summary.checks
        assertTrue(checks.any { it.name == "缓存读写" && it.value.contains("一致") })
        assertTrue(checks.any { it.name == "实时 3D" && it.value.contains("模型可读") })
        val file = context.exportDiagnostics(report)
        val name = file.name
        val downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val uri = requireNotNull(resolver.query(downloads,arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.OWNER_PACKAGE_NAME}=?",
            arrayOf(name,context.packageName),null)).use {
            check(it.moveToFirst())
            ContentUris.withAppendedId(downloads,it.getLong(0))
        }
        try {
            assertEquals(ContentUris.parseId(uri),ContentUris.parseId(file.uri))
            val chooser = file.shareChooser()
            assertEquals(Intent.ACTION_CHOOSER,chooser.action)
            val send = requireNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT,Intent::class.java))
            assertEquals(Intent.ACTION_SEND,send.action)
            assertEquals("application/zip",send.type)
            assertEquals(file.uri,send.getParcelableExtra(Intent.EXTRA_STREAM,android.net.Uri::class.java))
            assertEquals(file.uri,send.clipData?.getItemAt(0)?.uri)
            assertEquals(1,send.clipData?.itemCount)
            assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(0,send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            assertNotNull(chooser.resolveActivity(context.packageManager))
            requireNotNull(resolver.query(uri,arrayOf(MediaStore.Downloads.RELATIVE_PATH),null,null,null)).use {
                check(it.moveToFirst())
                assertEquals(Environment.DIRECTORY_DOWNLOADS,it.getString(0).trimEnd('/'))
            }
            val files = mutableMapOf<String,String>()
            ZipInputStream(requireNotNull(resolver.openInputStream(uri))).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    files[entry.name] = zip.readBytes().decodeToString()
                }
            }
            assertEquals(10,files.size)
            assertTrue(files.getValue("device.csv").trim().lines().size >= 2)
            assertEquals(72,JSONObject(files.getValue("02-checks.json")).getInt("historyHours"))
            assertTrue(files.getValue("03-events.txt").contains("HOME_READY"))
            assertTrue(files.getValue("http.csv").contains(",1,200,33"))
            assertTrue(files.values.none { it.contains("https://") || it.contains("SESSDATA") })
        } finally {
            resolver.delete(uri,null,null)
        }
    }
}
