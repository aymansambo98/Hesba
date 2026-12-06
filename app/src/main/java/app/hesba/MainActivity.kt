package app.hesba

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#0E1318")
        window.navigationBarColor = Color.parseColor("#161D26")
        web = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0E1318"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            addJavascriptInterface(Bridge(this@MainActivity), "Android")
            loadUrl("file:///android_asset/index.html")
        }
        setContentView(web)
    }

    override fun onResume() {
        super.onResume()
        // the service state may have changed while the settings screen was open
        if (::web.isInitialized) web.evaluateJavascript("if(window.route)route()", null)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    class Bridge(private val a: Activity) {
        private val prefs get() = a.getSharedPreferences("hesba", Context.MODE_PRIVATE)

        @JavascriptInterface fun load(): String = prefs.getString("cfg", "{}") ?: "{}"

        @JavascriptInterface fun save(json: String) { prefs.edit().putString("cfg", json).apply() }

        @JavascriptInterface fun serviceOn(): Boolean {
            val enabled = Settings.Secure.getString(a.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return enabled.contains("${a.packageName}/${a.packageName}.HesbaService") ||
                enabled.contains("${a.packageName}/.HesbaService")
        }

        @JavascriptInterface fun openAccessibility() {
            a.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        @JavascriptInterface fun sample(mode: String) { a.runOnUiThread { Alerts.sample(a, mode) } }

        @JavascriptInterface fun reportsCount(): Int = prefs.getInt("reportsN", 0)

        @JavascriptInterface fun copyReports() {
            val r = prefs.getString("reports", "") ?: ""
            a.runOnUiThread {
                if (r.isBlank()) {
                    Toast.makeText(a, "مفيش بلاغات محفوظة", Toast.LENGTH_SHORT).show()
                } else {
                    (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("reports", r))
                    Toast.makeText(a, "اتنسخت البلاغات", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
