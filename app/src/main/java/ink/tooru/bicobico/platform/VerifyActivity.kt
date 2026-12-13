package ink.tooru.bicobico.platform

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.*
import android.view.WindowManager
import ink.tooru.bicobico.data.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** The challenge runs in an isolated page with no login cookies, phone number or JS bridge. */
internal class VerifyActivity : Activity() {
    companion object {
        private class Attempt(val data: Challenge, val result: CompletableDeferred<Proof?>)
        private var pending: Attempt? = null
        suspend fun verify(context: Context, data: Challenge): Proof {
            val request = Attempt(data, CompletableDeferred())
            pending = request
            try {
                context.startActivity(Intent(context, VerifyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return withTimeoutOrNull(120000) { request.result.await() }
                    ?: throw ServiceError("验证已取消或过期")
            } finally {
                if (pending === request) pending = null
                request.result.cancel()
            }
        }
    }

    private var view: WebView? = null
    private val attempt = pending
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTaskDescription(android.app.ActivityManager.TaskDescription.Builder().setLabel(title.toString()).build())
        val request = attempt ?: return finish()
        val data = request.data
        if (!listOf(data.gt,data.challenge).all { it.matches(Regex("[a-zA-Z0-9_-]{8,128}")) }) return finish()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val web = WebView(this)
        view = web
        setContentView(web)
        request.result.invokeOnCompletion { runOnUiThread { if (!isFinishing) finish() } }
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = true
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val url = r.url
                if (r.isForMainFrame && url.scheme == "bicobico" && url.host == "proof") {
                    val fields = listOf("challenge","validate","seccode").map { url.getQueryParameter(it).orEmpty() }
                    if (fields.all { it.length in 1..512 })
                        request.result.complete(Proof(data.token, fields[0], fields[1], fields[2]))
                    finish()
                }
                if (r.isForMainFrame && url.scheme == "bicobico" && url.host == "close") finish()
                return r.isForMainFrame || url.scheme != "https"
            }
        }
        web.loadDataWithBaseURL("https://verify.bicobico.invalid/", """
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <style>body{font:22px sans-serif;text-align:center;padding-top:10vh}button{font-size:20px;margin:20px;padding:14px 28px;border:0;border-radius:32px}</style>
            <p id="hint">正在加载安全验证…</p><div id="gt"></div>
            <button onclick="location.href='bicobico://close'">取消</button>
            <script src="https://static.geetest.com/static/tools/gt.js" onerror="document.getElementById('hint').innerText='验证加载失败，请重试'"></script>
            <script>
            initGeetest({gt:"${data.gt}",challenge:"${data.challenge}",offline:false,new_captcha:true,
              product:"embed",https:true,lang:"zh-cn"}, function(cap){
              cap.appendTo('#gt').onReady(function(){document.getElementById('hint').innerText="请完成安全验证"})
                .onSuccess(function(){var p=cap.getValidate(); if(p)location.href="bicobico://proof?challenge="+
                encodeURIComponent(p.geetest_challenge)+"&validate="+encodeURIComponent(p.geetest_validate)+
                "&seccode="+encodeURIComponent(p.geetest_seccode)});
            });
            </script>""", "text/html", "UTF-8", null)
    }
    override fun onDestroy() {
        if (!isChangingConfigurations) attempt?.result?.complete(null)
        view?.destroy()
        super.onDestroy()
    }
}
