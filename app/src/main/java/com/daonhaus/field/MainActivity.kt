package com.daonhaus.field

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private data class CalendarInfo(
    val id: Long,
    val name: String,
    val visible: Boolean = true,
    val primary: Boolean = false
)

private data class ParsedWithEvent(
    val id: String,
    val item: ExpenseMemoParser.ExpenseItem,
    val eventId: Long,
    val calendarId: Long
)

private data class ScheduleRow(
    val id: String,
    val date: String,
    val startTime: String,
    val endTime: String,
    val summary: String,
    val location: String,
    val description: String
)

/**
 * 다온 현장 일정·지출 — 단일 WebView 앱.
 *
 * assets/index.html 이 화면과 로컬 저장(localStorage)을 담당하고,
 * 이 액티비티는 캘린더 앱 호출 · 공유 시트 · 클립보드 복사 · 폰 캘린더 읽기(READ_CALENDAR)를
 * 브리지로 제공합니다. 인터넷 권한은 사용하지 않습니다.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQ_READ_CALENDAR = 4201
        private const val PREFS_NAME = "daon_field_prefs"
        private const val KEY_PERM_ASKED = "calendar_permission_asked"
        private const val KEY_WRITE_ASKED = "calendar_write_permission_asked"
        private const val DAY_MS = 24L * 60L * 60L * 1000L
        private const val EXPENSE_DAYS_BACK = 90L
        private const val UPCOMING_DAYS_AHEAD = 60L
    }

    private lateinit var webView: WebView
    private var pageLoaded = false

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

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                pageLoaded = true
                autoCheckCalendarPermission()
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

    override fun onResume() {
        super.onResume()
        // 앱으로 돌아올 때마다 캘린더를 다시 읽어 화면을 갱신하도록 JS에 알립니다.
        if (pageLoaded) {
            webView.post {
                webView.evaluateJavascript(
                    "window.onNativeResume && window.onNativeResume();",
                    null
                )
            }
        }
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

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_READ_CALENDAR) {
            var readGranted = hasCalendarPermission()
            var writeGranted = hasWriteCalendarPermission()
            for (i in permissions.indices) {
                if (i < grantResults.size && grantResults[i] == PackageManager.PERMISSION_GRANTED) {
                    when (permissions[i]) {
                        Manifest.permission.READ_CALENDAR -> readGranted = true
                        Manifest.permission.WRITE_CALENDAR -> writeGranted = true
                    }
                }
            }
            if (!readGranted) {
                toast("캘린더 권한을 허용해야 캘린더의 지출·일정을 불러올 수 있어요")
            } else if (!writeGranted) {
                toast("캘린더 수정·삭제 권한이 없어 지출을 고치거나 지울 때 캘린더 앱으로 열어요")
            }
            // 허용 여부와 관계없이 최신 상태(hasPermission·hasWritePermission 포함)를 JS로 보내 배너/목록을 갱신합니다.
            pushCalendarDataToJs()
        }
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

    // ---- 캘린더 권한 -------------------------------------------------------

    private fun hasCalendarPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun hasWriteCalendarPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** 앱 실행 직후: 이미 허용됐으면 데이터를 밀어 주고, 처음 한 번은 권한 팝업을 요청합니다. */
    private fun autoCheckCalendarPermission() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val readOk = hasCalendarPermission()
        val writeOk = hasWriteCalendarPermission()
        if (readOk && writeOk) {
            pushCalendarDataToJs()
            return
        }
        if (!readOk && !prefs.getBoolean(KEY_PERM_ASKED, false)) {
            requestCalendarPermissionFlow(fromUserAction = false)
            return
        }
        // v1.2.0에서 읽기만 허용하고 올라온 경우: 쓰기(수정·삭제) 권한을 한 번만 묻습니다.
        if (readOk && !writeOk && !prefs.getBoolean(KEY_WRITE_ASKED, false)) {
            requestCalendarPermissionFlow(fromUserAction = false)
            return
        }
        // 이미 한 번 거절한 경우: 자동으로 다시 묻지 않고 화면 배너로 안내합니다.
        pushCalendarDataToJs()
    }

    /** 권한 요청 → 불가(다시 묻지 않음) 상태면 앱 설정 화면으로 안내. UI 스레드에서 호출. */
    private fun requestCalendarPermissionFlow(fromUserAction: Boolean) {
        if (hasCalendarPermission() && hasWriteCalendarPermission()) {
            pushCalendarDataToJs()
            return
        }
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val askedBefore = prefs.getBoolean(KEY_PERM_ASKED, false)
        val canAskAgain = ActivityCompat.shouldShowRequestPermissionRationale(
            this,
            Manifest.permission.READ_CALENDAR
        ) || ActivityCompat.shouldShowRequestPermissionRationale(
            this,
            Manifest.permission.WRITE_CALENDAR
        )
        if (fromUserAction && askedBefore && !canAskAgain) {
            toast("설정에서 캘린더 권한을 켜 주세요")
            try {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } catch (e: Exception) {
                // 설정 화면을 열지 못하면 아무것도 하지 않습니다.
            }
            return
        }
        prefs.edit()
            .putBoolean(KEY_PERM_ASKED, true)
            .putBoolean(KEY_WRITE_ASKED, true)
            .apply()
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
            REQ_READ_CALENDAR
        )
    }

    /** 캘린더를 읽어 JSON 문자열로 만든 뒤 window.onCalendarSynced(json) 로 JS에 전달합니다. */
    private fun pushCalendarDataToJs() {
        if (!pageLoaded) return
        Thread {
            val json = buildCalendarJson()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val js = "window.onCalendarSynced && window.onCalendarSynced(" +
                    JSONObject.quote(json) + ");"
                webView.evaluateJavascript(js, null)
            }
        }.start()
    }

    // ---- 캘린더 읽기 -------------------------------------------------------

    private fun formatDate(millis: Long, allDay: Boolean): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.KOREA)
        // 종일 일정은 CalendarContract 규약대로 UTC 자정 기준으로 저장됩니다.
        fmt.timeZone = if (allDay) TimeZone.getTimeZone("UTC") else TimeZone.getDefault()
        return fmt.format(Date(millis))
    }

    private fun formatTime(millis: Long): String {
        val fmt = SimpleDateFormat("HH:mm", Locale.KOREA)
        fmt.timeZone = TimeZone.getDefault()
        return fmt.format(Date(millis))
    }

    private fun isBirthdayCalendarName(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return name.contains("생일") || lower.contains("birthday")
    }

    /**
     * 폰 캘린더를 읽어 JSON 문자열을 반환합니다.
     * 반환 필드: ok, hasPermission, hasWritePermission, expenseCalendarFound, expenses[], schedules[], sites[]
     * 각 지출 항목에는 event_id · calendar_id · raw_line · line_index 도 들어 있습니다(수정·삭제용).
     * 어떤 예외가 나도 앱이 튕기지 않도록 항상 JSON({ok:false, error:...})을 돌려줍니다.
     */
    private fun buildCalendarJson(): String {
        val root = JSONObject()
        var hasPerm = false
        try {
            hasPerm = hasCalendarPermission()
            root.put("ok", true)
            root.put("hasPermission", hasPerm)
            root.put("hasWritePermission", hasWriteCalendarPermission())
            root.put("expenseCalendarFound", false)
            val expensesOut = JSONArray()
            val schedulesOut = JSONArray()
            val sitesOut = JSONArray()

            if (!hasPerm) {
                root.put("expenses", expensesOut)
                root.put("schedules", schedulesOut)
                root.put("sites", sitesOut)
                return root.toString()
            }

            val nowMillis = System.currentTimeMillis()
            val beginMillis = nowMillis - EXPENSE_DAYS_BACK * DAY_MS
            val endMillis = nowMillis + UPCOMING_DAYS_AHEAD * DAY_MS

            val todayCal = Calendar.getInstance()
            todayCal.set(Calendar.HOUR_OF_DAY, 0)
            todayCal.set(Calendar.MINUTE, 0)
            todayCal.set(Calendar.SECOND, 0)
            todayCal.set(Calendar.MILLISECOND, 0)
            val startOfTodayMillis = todayCal.timeInMillis
            val todayStr = formatDate(nowMillis, false)

            // 1) 읽을 수 있는 캘린더 목록 (숨긴 '현장 지출' 캘린더도 놓치지 않도록 전체 조회)
            val calendars = ArrayList<CalendarInfo>()
            val calProjection = arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                CalendarContract.Calendars.VISIBLE,
                CalendarContract.Calendars.IS_PRIMARY
            )
            contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                calProjection,
                null,
                null,
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val name = c.getString(1) ?: ""
                    val access = c.getInt(2)
                    val visible = !c.isNull(3) && c.getInt(3) == 1
                    val primary = !c.isNull(4) && c.getInt(4) == 1
                    if (access >= CalendarContract.Calendars.CAL_ACCESS_READ) {
                        calendars.add(CalendarInfo(id, name, visible, primary))
                    }
                }
            }

            val eventProjection = arrayOf(
                CalendarContract.Events._ID,
                CalendarContract.Events.TITLE,
                CalendarContract.Events.DESCRIPTION,
                CalendarContract.Events.DTSTART,
                CalendarContract.Events.DTEND,
                CalendarContract.Events.ALL_DAY,
                CalendarContract.Events.EVENT_LOCATION,
                CalendarContract.Events.CALENDAR_ID
            )
            val notDeleted = "IFNULL(${CalendarContract.Events.DELETED},0) != 1 " +
                "AND ${CalendarContract.Events.STATUS} != ${CalendarContract.Events.STATUS_CANCELED}"

            val siteSet = LinkedHashSet<String>()
            val parsedList = ArrayList<ParsedWithEvent>()
            var expenseCalendarFound = false
            // 두 질의에서 같은 이벤트를 중복해 읽지 않도록 이벤트 ID를 기억합니다.
            val seenEventIds = HashSet<Long>()

            fun readExpenseEvents(cursorHolder: android.database.Cursor?) {
                cursorHolder?.use { c ->
                    while (c.moveToNext()) {
                        val evId = c.getLong(0)
                        if (!seenEventIds.add(evId)) continue
                        val title = c.getString(1) ?: ""
                        val desc = c.getString(2) ?: ""
                        val dtStart = if (c.isNull(3)) 0L else c.getLong(3)
                        val allDay = c.getInt(5) == 1
                        val calId = if (c.isNull(7)) -1L else c.getLong(7)
                        val dateStr = if (dtStart > 0L) formatDate(dtStart, allDay) else ""
                        val res = ExpenseMemoParser.parse(title, desc, dateStr)
                        if (res.site.isNotEmpty() && siteSet.add(res.site)) {
                            // 사이트 목록만 따로 모읍니다.
                        }
                        res.items.forEachIndexed { idx, item ->
                            parsedList.add(ParsedWithEvent("$evId#$idx", item, evId, calId))
                        }
                    }
                }
            }

            // 2) 이름에 '현장 지출'이 들어간 캘린더의 모든 이벤트
            val expenseCalendars = calendars.filter { it.name.contains("현장 지출") }
            expenseCalendarFound = expenseCalendars.isNotEmpty()
            val expenseCalIds = expenseCalendars.map { it.id }.toHashSet()
            if (expenseCalendars.isNotEmpty()) {
                val ids = expenseCalendars.joinToString(",") { it.id.toString() }
                val selection = "$notDeleted AND ${CalendarContract.Events.CALENDAR_ID} IN ($ids) " +
                    "AND ${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?"
                val args = arrayOf(beginMillis.toString(), endMillis.toString())
                readExpenseEvents(
                    contentResolver.query(
                        CalendarContract.Events.CONTENT_URI,
                        eventProjection,
                        selection,
                        args,
                        "${CalendarContract.Events.DTSTART} ASC"
                    )
                )
            }

            // 3) '현장 지출' 캘린더 밖(기본/다른 보이는 캘린더)에 실수로 들어간 '지출' 이벤트도 함께 읽습니다.
            //    이미 위에서 읽은 이벤트는 ID 로 걸러 중복을 막습니다.
            val otherCalendars = calendars.filter { cal ->
                !expenseCalIds.contains(cal.id) && (cal.visible || cal.primary)
            }
            if (otherCalendars.isNotEmpty()) {
                val ids = otherCalendars.joinToString(",") { it.id.toString() }
                val matchText = if (expenseCalendars.isEmpty()) {
                    // '현장 지출' 캘린더가 아예 없을 때는 예전처럼 메모(설명)의 '지출'도 찾습니다.
                    "(${CalendarContract.Events.TITLE} LIKE ? OR ${CalendarContract.Events.DESCRIPTION} LIKE ?)"
                } else {
                    "${CalendarContract.Events.TITLE} LIKE ?"
                }
                val selection = "$notDeleted AND ${CalendarContract.Events.CALENDAR_ID} IN ($ids) " +
                    "AND ${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ? " +
                    "AND $matchText"
                val args = if (expenseCalendars.isEmpty()) {
                    arrayOf(beginMillis.toString(), endMillis.toString(), "%지출%", "%지출%")
                } else {
                    arrayOf(beginMillis.toString(), endMillis.toString(), "%지출%")
                }
                readExpenseEvents(
                    contentResolver.query(
                        CalendarContract.Events.CONTENT_URI,
                        eventProjection,
                        selection,
                        args,
                        "${CalendarContract.Events.DTSTART} ASC"
                    )
                )
            }

            // 지출 정렬: 날짜 내림차순 → 현장 내림차순 → 구분 내림차순
            val sortedExpenses = parsedList.sortedWith(
                compareBy<ParsedWithEvent> { it.item.date }
                    .thenBy { it.item.site }
                    .thenBy { it.item.category }
                    .reversed()
            )
            for (pe in sortedExpenses) {
                val o = JSONObject()
                o.put("id", pe.id)
                o.put("event_id", pe.eventId.toString())
                o.put("calendar_id", pe.calendarId)
                o.put("raw_line", pe.item.raw)
                o.put("line_index", pe.item.lineIndex)
                o.put("date", pe.item.date)
                o.put("site", pe.item.site)
                o.put("category", pe.item.category)
                o.put("detail", pe.item.detail)
                o.put("vendor", pe.item.vendor)
                o.put("amount", pe.item.amount)
                o.put("raw", pe.item.raw)
                o.put("unparsed", pe.item.unparsed)
                o.put("pay", pe.item.pay)
                o.put("pay_abbr", pe.item.payAbbr)
                expensesOut.put(o)
            }

            // 4) 다가오는 일반 일정 (지출 이벤트 · 생일 · 숨긴 캘린더 제외)
            val skipCalIds = HashSet<Long>(expenseCalIds)
            for (cal in calendars) {
                if (isBirthdayCalendarName(cal.name)) skipCalIds.add(cal.id)
            }
            val schedCalIds = calendars
                .filter { it.visible && !skipCalIds.contains(it.id) }
                .map { it.id }
            val schedList = ArrayList<ScheduleRow>()
            if (schedCalIds.isNotEmpty()) {
                val selection = "$notDeleted AND ${CalendarContract.Events.CALENDAR_ID} IN " +
                    "(${schedCalIds.joinToString(",")}) " +
                    "AND ${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?"
                val args = arrayOf(startOfTodayMillis.toString(), endMillis.toString())
                contentResolver.query(
                    CalendarContract.Events.CONTENT_URI,
                    eventProjection,
                    selection,
                    args,
                    "${CalendarContract.Events.DTSTART} ASC"
                )?.use { c ->
                    while (c.moveToNext()) {
                        val evId = c.getLong(0)
                        val title = (c.getString(1) ?: "").trim()
                        val desc = (c.getString(2) ?: "").trim()
                        val dtStart = if (c.isNull(3)) 0L else c.getLong(3)
                        val dtEnd = if (c.isNull(4)) 0L else c.getLong(4)
                        val allDay = c.getInt(5) == 1
                        val loc = (c.getString(6) ?: "").trim()
                        if (title.isEmpty()) continue
                        if (title.contains("지출") || desc.contains("지출")) continue
                        if (title.contains("생일")) continue
                        val dateStr = if (dtStart > 0L) formatDate(dtStart, allDay) else ""
                        if (dateStr < todayStr) continue
                        schedList.add(
                            ScheduleRow(
                                id = evId.toString(),
                                date = dateStr,
                                startTime = if (allDay) "" else formatTime(dtStart),
                                endTime = if (allDay || dtEnd <= 0L) "" else formatTime(dtEnd),
                                summary = title,
                                location = loc,
                                description = desc
                            )
                        )
                    }
                }
            }
            schedList.sortWith(
                compareBy<ScheduleRow> { it.date }
                    .thenBy { it.startTime }
                    .thenBy { it.summary }
            )
            for (s in schedList) {
                val o = JSONObject()
                o.put("id", s.id)
                o.put("date", s.date)
                o.put("start_time", s.startTime)
                o.put("end_time", s.endTime)
                o.put("summary", s.summary)
                o.put("location", s.location)
                o.put("description", s.description)
                schedulesOut.put(o)
            }

            for (s in siteSet) sitesOut.put(s)

            root.put("expenseCalendarFound", expenseCalendarFound)
            root.put("expenses", expensesOut)
            root.put("schedules", schedulesOut)
            root.put("sites", sitesOut)
            return root.toString()
        } catch (e: Exception) {
            return try {
                val err = JSONObject()
                err.put("ok", false)
                err.put("hasPermission", hasPerm)
                err.put("hasWritePermission", false)
                err.put("expenseCalendarFound", false)
                err.put("expenses", JSONArray())
                err.put("schedules", JSONArray())
                err.put("sites", JSONArray())
                err.put("error", (e.message ?: e.javaClass.simpleName).take(200))
                err.toString()
            } catch (e2: Exception) {
                "{\"ok\":false,\"hasPermission\":false,\"expenseCalendarFound\":false," +
                    "\"expenses\":[],\"schedules\":[],\"sites\":[],\"error\":\"calendar read failed\"}"
            }
        }
    }

    /**
     * 이름(CALENDAR_DISPLAY_NAME)에 '현장 지출'이 들어간 캘린더의 ID를 찾습니다.
     * READ_CALENDAR 권한이 없거나 해당 캘린더가 없으면 null.
     * 보이는 캘린더 중 쓰기 가능한 것을 가장 우선합니다.
     */
    private fun findExpenseCalendarId(): Long? {
        if (!hasCalendarPermission()) return null
        return try {
            val projection = arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                CalendarContract.Calendars.VISIBLE
            )
            var visibleWritable: Long? = null
            var hiddenWritable: Long? = null
            var anyMatch: Long? = null
            contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} LIKE ?",
                arrayOf("%현장 지출%"),
                null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val access = c.getInt(1)
                    val visible = !c.isNull(2) && c.getInt(2) == 1
                    if (anyMatch == null) anyMatch = id
                    if (access >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) {
                        if (visible) {
                            if (visibleWritable == null) visibleWritable = id
                        } else if (hiddenWritable == null) {
                            hiddenWritable = id
                        }
                    }
                }
            }
            visibleWritable ?: hiddenWritable ?: anyMatch
        } catch (e: Exception) {
            null
        }
    }

    // ---- 캘린더 지출 수정·삭제 (ContentResolver) ---------------------------------

    private fun calendarEventUri(eventId: Long): Uri =
        ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)

    /** 해당 이벤트의 현재 DESCRIPTION 을 읽는다. 이벤트가 없으면 null. */
    private fun readEventDescription(eventId: Long): String? {
        return try {
            contentResolver.query(
                calendarEventUri(eventId),
                arrayOf(CalendarContract.Events.DESCRIPTION),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    if (c.isNull(0)) "" else (c.getString(0) ?: "")
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 브리지 응답 JSON 하나를 만든다: ok · code · event_id · remaining · total · deleted_event · new_description */
    private fun revisionJson(
        ok: Boolean,
        code: String = "",
        eventId: String = "",
        rev: ExpenseMemoParser.DescriptionRevision? = null,
        deletedEvent: Boolean = false
    ): String {
        val o = JSONObject()
        o.put("ok", ok)
        if (code.isNotEmpty()) o.put("code", code)
        if (eventId.isNotEmpty()) o.put("event_id", eventId)
        if (rev != null) {
            o.put("remaining", rev.remaining)
            o.put("total", rev.total)
            o.put("deleted_event", deletedEvent)
            if (!deletedEvent) o.put("new_description", rev.newDescription)
        }
        return o.toString()
    }

    private fun openCalendarEventOnUi(eventId: Long) {
        runOnUiThread {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, calendarEventUri(eventId)))
            } catch (e: ActivityNotFoundException) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/events/$eventId")))
                } catch (e2: Exception) {
                    toast("이 폰에서 캘린더 앱을 찾지 못했어요")
                }
            } catch (e: Exception) {
                toast("캘린더 일정을 열지 못했어요")
            }
        }
    }

    /** index.html 에서 window.AndroidBridge 로 호출하는 네이티브 기능 모음 */
    inner class AndroidBridge {

        /**
         * 캘린더 앱을 '일정 추가' 화면으로 열어 제목·시간·장소·메모를 채워 둡니다.
         * 사용자가 캘린더 앱에서 저장 버튼을 눌러야 실제로 등록됩니다.
         * 제목에 '지출'이 들어가면 '현장 지출' 캘린더를 미리 지정합니다(일반 일정은 기본 캘린더).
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
            addCalendarEventInternal(title, startMillis, endMillis, location, description, reminderMinutes, false)
        }

        /** addCalendarEvent 와 같고, JS 에서 지출 여부(isExpense)를 직접 넘길 때 사용합니다. */
        @JavascriptInterface
        fun addCalendarEventWithFlag(
            title: String,
            startMillis: Long,
            endMillis: Long,
            location: String,
            description: String,
            reminderMinutes: Int,
            isExpense: Boolean
        ) {
            addCalendarEventInternal(title, startMillis, endMillis, location, description, reminderMinutes, isExpense)
        }

        private fun addCalendarEventInternal(
            title: String,
            startMillis: Long,
            endMillis: Long,
            location: String,
            description: String,
            reminderMinutes: Int,
            isExpenseFlag: Boolean
        ) {
            // JS 브리지 스레드에서 캘린더를 조회한 뒤 UI 스레드에서 캘린더 앱을 엽니다.
            val isExpense = isExpenseFlag || title.contains("지출")
            val expenseCalId = if (isExpense) findExpenseCalendarId() else null
            val hadPermission = hasCalendarPermission()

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
                        // 지출 전송이면 '현장 지출' 캘린더를 미리 지정해 엽니다.
                        if (expenseCalId != null) {
                            putExtra(CalendarContract.Events.CALENDAR_ID, expenseCalId)
                        }
                        if (reminderMinutes > 0) {
                            putExtra(CalendarContract.Events.HAS_ALARM, 1)
                            putExtra(CalendarContract.Reminders.MINUTES, reminderMinutes)
                        }
                    }
                    startActivity(intent)
                    if (isExpense && expenseCalId == null) {
                        if (hadPermission) {
                            toast("'현장 지출' 캘린더가 없어 기본 캘린더로 열었어요")
                        } else {
                            toast("캘린더 권한을 허용하면 '현장 지출' 캘린더로 자동 지정돼요")
                        }
                    }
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

        /** 폰 캘린더의 지출 이벤트와 다가오는 일정을 JSON 문자열로 반환합니다. */
        @JavascriptInterface
        fun readCalendarData(): String {
            return try {
                buildCalendarJson()
            } catch (e: Exception) {
                "{\"ok\":false,\"hasPermission\":false,\"hasWritePermission\":false,\"expenseCalendarFound\":false," +
                    "\"expenses\":[],\"schedules\":[],\"sites\":[],\"error\":\"calendar read failed\"}"
            }
        }

        /** 캘린더 읽기 권한이 있는지 알려줍니다. */
        @JavascriptInterface
        fun hasCalendarPermission(): Boolean {
            return this@MainActivity.hasCalendarPermission()
        }

        /** 캘린더 권한을 요청합니다. 이미 허용돼 있으면 최신 데이터를 JS로 보냅니다. */
        @JavascriptInterface
        fun requestCalendarPermission() {
            runOnUiThread { requestCalendarPermissionFlow(fromUserAction = true) }
        }

        /** 캘린더 쓰기(수정·삭제) 권한이 있는지 알려줍니다. */
        @JavascriptInterface
        fun hasWriteCalendarPermission(): Boolean {
            return this@MainActivity.hasWriteCalendarPermission()
        }

        /**
         * 캘린더 지출 메모 한 줄을 고칩니다.
         * 현재 DESCRIPTION 에서 oldLine 을 newLine 으로 바꾸고 합계를 다시 계산해 저장합니다.
         * 반환: JSON 문자열 {ok, code?, event_id, remaining, total, deleted_event, new_description?}
         */
        @JavascriptInterface
        fun updateCalendarExpenseLine(eventId: String, oldLine: String, newLine: String): String {
            return try {
                val id = eventId.trim().toLongOrNull()
                    ?: return revisionJson(false, "bad_event_id", eventId)
                if (!hasCalendarPermission() || !hasWriteCalendarPermission()) {
                    return revisionJson(false, "permission_denied", eventId)
                }
                val desc = readEventDescription(id)
                    ?: return revisionJson(false, "event_not_found", eventId)
                val rev = ExpenseMemoParser.updateLineInDescription(desc, oldLine, newLine)
                if (!rev.success) return revisionJson(false, rev.error, eventId)
                val values = ContentValues().apply {
                    put(CalendarContract.Events.DESCRIPTION, rev.newDescription)
                }
                val rows = contentResolver.update(calendarEventUri(id), values, null, null)
                if (rows <= 0) return revisionJson(false, "update_failed", eventId)
                return revisionJson(true, "", eventId, rev, deletedEvent = false)
            } catch (e: Exception) {
                revisionJson(false, "exception: " + (e.message ?: e.javaClass.simpleName).take(120), eventId)
            }
        }

        /**
         * 캘린더 지출 메모 한 줄을 지웁니다.
         * 남은 품목 줄이 있으면 합계를 다시 계산해 DESCRIPTION 을 고치고,
         * 남은 줄이 0개면 이벤트 자체를 삭제합니다(deleted_event=true).
         */
        @JavascriptInterface
        fun deleteCalendarExpenseLine(eventId: String, oldLine: String): String {
            return try {
                val id = eventId.trim().toLongOrNull()
                    ?: return revisionJson(false, "bad_event_id", eventId)
                if (!hasCalendarPermission() || !hasWriteCalendarPermission()) {
                    return revisionJson(false, "permission_denied", eventId)
                }
                val desc = readEventDescription(id)
                    ?: return revisionJson(false, "event_not_found", eventId)
                val rev = ExpenseMemoParser.deleteLineFromDescription(desc, oldLine)
                if (!rev.success) return revisionJson(false, rev.error, eventId)
                if (rev.removeEvent) {
                    val rows = contentResolver.delete(calendarEventUri(id), null, null)
                    if (rows <= 0) return revisionJson(false, "delete_failed", eventId)
                    return revisionJson(true, "", eventId, rev, deletedEvent = true)
                }
                val values = ContentValues().apply {
                    put(CalendarContract.Events.DESCRIPTION, rev.newDescription)
                }
                val rows = contentResolver.update(calendarEventUri(id), values, null, null)
                if (rows <= 0) return revisionJson(false, "update_failed", eventId)
                return revisionJson(true, "", eventId, rev, deletedEvent = false)
            } catch (e: Exception) {
                revisionJson(false, "exception: " + (e.message ?: e.javaClass.simpleName).take(120), eventId)
            }
        }

        /** 기본 캘린더 앱에서 해당 일정을 엽니다(쓰기 권한이 거부됐을 때의 폴백). */
        @JavascriptInterface
        fun openCalendarEvent(eventId: String): Boolean {
            val id = eventId.trim().toLongOrNull() ?: return false
            openCalendarEventOnUi(id)
            return true
        }

        /**
         * 캘린더 동기화 요청: 권한 확인 → 없으면 런타임 권한 팝업 → 허용되면
         * window.onCalendarSynced(json) 으로 결과를 보냅니다.
         */
        @JavascriptInterface
        fun requestCalendarSync() {
            runOnUiThread {
                if (this@MainActivity.hasCalendarPermission() && this@MainActivity.hasWriteCalendarPermission()) {
                    pushCalendarDataToJs()
                } else {
                    requestCalendarPermissionFlow(fromUserAction = true)
                }
            }
        }
    }
}
