package com.example.minibrowser

import android.app.Activity
import android.app.ActivityManager
import android.app.Dialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

// ---- Konfigurasi ----
/** Website yang langsung dibuka saat app dimulai. */
private const val HOME_URL = "https://youtube.com"
/** true = status bar & tombol navigasi disembunyikan penuh. */
private const val HIDE_BARS = false

private const val STRIP = 0xFFFDF8FD.toInt()
private const val ICON  = 0xFF8F8DA3.toInt()
private const val DARK  = 0xFF0A0D12.toInt()

// Warna dialog konfirmasi
private const val DLG_BG     = 0xFFF1E6F4.toInt()
private const val DLG_TITLE  = 0xFF1D1B20.toInt()
private const val DLG_TEXT   = 0xFF49454F.toInt()
private const val DLG_ACCENT = 0xFF6750A4.toInt()

class PowerView(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ICON; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    override fun onDraw(canvas: Canvas) {
        val s = width / 24f
        p.strokeWidth = 1.4f * s
        canvas.drawLine(12f*s, 3.5f*s, 12f*s, 11.5f*s, p)
        val cx = 12f*s; val cy = 11.78f*s; val r = 7.2f*s
        canvas.drawArc(RectF(cx-r, cy-r, cx+r, cy+r), -46f, 272f, false, p)
    }
}

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var strip: FrameLayout
    private lateinit var stage: FrameLayout

    private var service: BrowserService? = null
    private var exitDialog: Dialog? = null
    private var lastVolPress = 0L

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName, b: IBinder) {
            service = (b as BrowserService.LocalBinder).get()
            attachWebView()
        }
        override fun onServiceDisconnected(n: ComponentName) {
            service = null
        }
    }

    /** Pasang WebView milik service ke layar; kalau belum ada halaman, langsung buka HOME_URL. */
    private fun attachWebView() {
        val svc = service ?: return
        val wv = svc.webView
        (wv.parent as? ViewGroup)?.removeView(wv)
        stage.addView(wv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        wv.visibility = View.VISIBLE
        if (!svc.pageOpen) svc.loadUrl(HOME_URL)
        applyBars()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, r: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(r).toFloat()
        return g
    }

    @Suppress("DEPRECATION")
    private fun applyBars() {
        val base = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
        window.decorView.systemUiVisibility = if (HIDE_BARS) {
            (base
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)
        } else {
            (base
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)
        }
        root.requestApplyInsets()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyBars()
    }

    private fun askNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            val perm = "android.permission.POST_NOTIFICATIONS"
            if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(perm), 99)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.setBackgroundDrawable(ColorDrawable(DARK))
        window.statusBarColor = STRIP
        window.navigationBarColor = DARK
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }

        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(DARK)

        val stripH = dp(52)
        strip = FrameLayout(this)
        strip.setBackgroundColor(STRIP)
        val power = PowerView(this)
        power.contentDescription = "Close app"
        power.setOnClickListener { showExitDialog() }
        val plp = FrameLayout.LayoutParams(dp(40), dp(40), Gravity.END or Gravity.CENTER_VERTICAL)
        plp.rightMargin = dp(12)
        strip.addView(power, plp)
        root.addView(strip, LinearLayout.LayoutParams(MATCH_PARENT, stripH))

        stage = FrameLayout(this)
        stage.setBackgroundColor(DARK)
        root.addView(stage, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        setContentView(root)

        root.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            val top = insets.systemWindowInsetTop
            val lp2 = strip.layoutParams as LinearLayout.LayoutParams
            lp2.height = stripH + top
            strip.layoutParams = lp2
            strip.setPadding(0, top, 0, 0)
            v.setPadding(0, 0, 0, 0)
            @Suppress("DEPRECATION")
            insets.consumeSystemWindowInsets()
        }

        applyBars()

        val intent = Intent(this, BrowserService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
        else startService(intent)
        bindService(intent, conn, BIND_AUTO_CREATE)
        askNotifPermission()
    }

    // ---- Dialog konfirmasi tutup app ----

    private fun dialogButton(label: String, onClick: () -> Unit): TextView {
        val t = TextView(this)
        t.text = label
        t.setTextColor(DLG_ACCENT)
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        t.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        t.setPadding(dp(12), dp(10), dp(12), dp(10))
        t.setOnClickListener { onClick() }
        return t
    }

    private fun showExitDialog() {
        if (isPinned()) {
            Toast.makeText(this, "Aplikasi sedang di-pin. Tekan volume 2x untuk melepas.", Toast.LENGTH_SHORT).show()
            return
        }
        if (exitDialog?.isShowing == true) return

        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.background = rounded(DLG_BG, 28)
        box.setPadding(dp(24), dp(24), dp(24), dp(16))

        val title = TextView(this)
        title.text = "Apakah anda yakin ingin menutup aplikasi?"
        title.setTextColor(DLG_TITLE)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        box.addView(title)

        val msg = TextView(this)
        msg.text = "Semua data yang belum tersimpan akan hilang."
        msg.setTextColor(DLG_TEXT)
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        val mlp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        mlp.topMargin = dp(16)
        box.addView(msg, mlp)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.END
        row.addView(dialogButton("Batal") { d.dismiss() })
        val closeBtn = dialogButton("Tutup") { d.dismiss(); exitApp() }
        val clp = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        clp.leftMargin = dp(8)
        row.addView(closeBtn, clp)
        val rlp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        rlp.topMargin = dp(24)
        box.addView(row, rlp)

        d.setContentView(box)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.window?.setLayout(
            minOf(resources.displayMetrics.widthPixels - dp(48), dp(560)),
            WRAP_CONTENT
        )
        d.setCancelable(true)
        exitDialog = d
        d.show()
    }

    private fun exitApp() {
        stopService(Intent(this, BrowserService::class.java))
        finishAndRemoveTask()
    }

    // ---- Pin (screen pinning) via tekan volume 2x ----

    private fun isPinned(): Boolean {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
    }

    private fun togglePin() {
        try {
            if (isPinned()) {
                stopLockTask()
                Toast.makeText(this, "Pin dilepas", Toast.LENGTH_SHORT).show()
            } else {
                startLockTask() // Android akan minta konfirmasi sistem untuk menyematkan app
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal mengubah pin", Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode
        if ((k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN)
            && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
            val now = SystemClock.uptimeMillis()
            if (now - lastVolPress <= 600) {
                lastVolPress = 0
                togglePin()
                return true
            }
            lastVolPress = now
        }
        return super.dispatchKeyEvent(e)
    }

    // ---- Lifecycle ----

    override fun onStop() {
        super.onStop()
        service?.webView?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            // Biar halaman tetap jalan di background.
            it.onResume()
            it.resumeTimers()
        }
    }

    override fun onStart() {
        super.onStart()
        attachWebView()
    }

    override fun onDestroy() {
        exitDialog?.dismiss()
        try { unbindService(conn) } catch (e: Exception) { /* ignore */ }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (service?.goBack() != true) showExitDialog()
    }
}
