package com.daonhaus.field

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * 다온 현장 일정·지출 — 단일 WebView 앱.
 *
 * assets/index.html 이 화면과 로컬 저장(localStorage)을 담당하고,
 * 이 액티비티는 캘린더 앱 호출 · 공유 시트 · 클립보드 복사만 브리지로 제공합니다.
 * 네트워크 권한은 사용하지 않습니다.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(webView)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = false
            builtInZoomControls = false
            displayZoomControls = false
            setSupportZoom(false)
            mediaPlaybackRequiresUserGesture = true
        }

        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")
        webView.webViewClient = object : WebViewClient() {
            // 앱 밖 링크로 빠져나가지 않도록 모든 외부 이동을 막습니다.
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return true
            }
        }

        applySystemBars()

        if (savedInstanceState == null) {
            webView.loadUrl("file:///android_asset/index.html")
        } else {
            webView.restoreState(savedInstanceState)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySystemBars()
    }

    override fun onDestroy() {
        webView.removeJavascriptInterface("AndroidBridge")
        webView.destroy()
        super.onDestroy()
    }

    /** 다크/라이트 모드에 맞춰 상태바·내비게이션 바 색과 아이콘 명암을 맞춥니다. */
    private fun applySystemBars() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bg = ContextCompat.getColor(this, R.color.window_bg)

        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = bg
            window.navigationBarColor = bg
        }

        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = !night
        controller.isAppearanceLightNavigationBars = !night

        webView.setBackgroundColor(bg)
    }

    private fun toast(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
    }

    /** index.html 에서 window.AndroidBridge 로 호출하는 네이티브 기능 모음 */
    inner class AndroidBridge {

        /**
         * 캘린더 앱을 '일정 추가' 화면으로 열어 제목·시간·장소·메모를 채워 둡니다.
         * 사용자가 캘린더 앱에서 저장 버튼을 눌러야 실제로 등록됩니다.
         */
        @JavascriptInterface
        fun addCalendarEvent(
            title: String,
            startMillis: Long,
            endMillis: Long,
            location: String,
            description: String,
            reminderMinutes: Int
        ) {
            runOnUiThread {
                try {
                    val begin = if (startMillis > 0L) startMillis else System.currentTimeMillis()
                    val end = if (endMillis > begin) endMillis else begin + 60L * 60L * 1000L

                    val intent = Intent(Intent.ACTION_INSERT).apply {
                        data = CalendarContract.Events.CONTENT_URI
                        putExtra(CalendarContract.Events.TITLE, title)
                        putExtra(CalendarContract.Events.EVENT_LOCATION, location)
                        putExtra(CalendarContract.Events.DESCRIPTION, description)
                        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
                        if (reminderMinutes > 0) {
                            putExtra(CalendarContract.Events.HAS_ALARM, 1)
                            putExtra(CalendarContract.Reminders.MINUTES, reminderMinutes)
                        }
                    }
                    startActivity(intent)
                } catch (e: ActivityNotFoundException) {
                    toast("이 폰에서 캘린더 앱을 찾지 못했어요")
                } catch (e: Exception) {
                    toast("캘린더 앱을 열지 못했어요")
                }
            }
        }

        /** 안드로이드 공유 시트로 텍스트(메모·CSV)를 보냅니다. */
        @JavascriptInterface
        fun shareText(title: String, text: String) {
            runOnUiThread {
                try {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title)
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    startActivity(Intent.createChooser(send, title.ifBlank { "공유" }))
                } catch (e: Exception) {
                    toast("공유할 앱을 찾지 못했어요")
                }
            }
        }

        /** 클립보드에 복사합니다. */
        @JavascriptInterface
        fun copyToClipboard(text: String) {
            runOnUiThread {
                try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("다온 현장 메모", text))
                    // Android 13 이상은 시스템이 복사 알림을 자체 표시합니다.
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        toast("복사했어요")
                    }
                } catch (e: Exception) {
                    toast("복사하지 못했어요")
                }
            }
        }
    }
}
