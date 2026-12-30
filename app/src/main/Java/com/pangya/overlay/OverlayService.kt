package com.pangya.overlay

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.view.ContextThemeWrapper
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.max

class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var overlay: OverlayView
    private var placeMode: String? = null
    private var panelRef: LinearLayout? = null
    private var infoRef: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = resources.displayMetrics
        GameState.screenW = dm.widthPixels
        GameState.screenH = dm.heightPixels

        overlay = OverlayView(this)
        wm.addView(overlay, fullLayoutParams(false))

        val panel = buildPanel()
        panelRef = panel
        wm.addView(panel, WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 120
        })

        val h = Handler(Looper.getMainLooper())
        object : Runnable {
            override fun run() {
                updateInfo()
                overlay.invalidate()
                h.postDelayed(this, 50)
            }
        }.run()
    }

    override fun onDestroy() {
        if (::overlay.isInitialized) wm.removeView(overlay)
        panelRef?.let { wm.removeView(it) }
        super.onDestroy()
    }

    private fun updateInfo() {
        val s = GameState
        infoRef?.text = "D:%.2fy  S:%.2fm  W:%.0f@%.0f°\nคลับ:%s(%.0fy)".format(
            s.targetDistanceYd, s.elevationM, s.windSpeed, s.windAngleDeg,
            s.clubName, s.clubMaxYd
        )
    }

    private fun makeBtn(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(26, 18, 26, 18)
            setBackgroundColor(Color.rgb(40, 70, 130))
            setOnClickListener {
                onClick()
                updateInfo()
                overlay.invalidate()
            }
        }
    }

    private fun buildPanel(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(200, 0, 0, 0))
            setPadding(16, 16, 16, 16)
        }

        infoRef = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            text = "กำลังเริ่ม…"
        }
        root.addView(infoRef)

        fun row(vararg views: View): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                views.forEach { addView(it) }
            }
        }

        root.addView(row(
            makeBtn("W+1") { GameState.windSpeed += 1f },
            makeBtn("W-1") { GameState.windSpeed = max(0f, GameState.windSpeed - 1f) },
            makeBtn("A+45") { GameState.windAngleDeg = (GameState.windAngleDeg + 45f) % 360f },
            makeBtn("A-45") { GameState.windAngleDeg = (GameState.windAngleDeg - 45f + 360f) % 360f }
        ))

        root.addView(row(
            makeBtn("Ball") {
                placeMode = "ball"
                setTouchable(true)
            },
            makeBtn("Pin") {
                placeMode = "pin"
                setTouchable(true)
            },
            makeBtn("Auto") {
                GameState.autoPos = true
                GameState.ballX = -1f
                GameState.ballY = -1f
                GameState.pinX = -1f
                GameState.pinY = -1f
            },
            makeBtn("X") { stopSelf() }
        ))

        return root
    }

    private fun fullLayoutParams(touchable: Boolean): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
    }

    private fun setTouchable(touchable: Boolean) {
        wm.updateViewLayout(overlay, fullLayoutParams(touchable))
    }

    inner class OverlayView(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (placeMode != null && e.action == MotionEvent.ACTION_DOWN) {
                GameState.autoPos = false
                when (placeMode) {
                    "ball" -> {
                        GameState.ballX = e.x
                        GameState.ballY = e.y
                    }
                    "pin" -> {
                        GameState.pinX = e.x
                        GameState.pinY = e.y
                    }
                }
                placeMode = null
                setTouchable(false)
                invalidate()
                return true
            }
            return super.onTouchEvent(e)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val r = ShotCalculator.compute() ?: return

            // Ball & Pin markers
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6f

            paint.color = Color.rgb(0, 255, 100)
            canvas.drawCircle(r.ballX, r.ballY, 14f, paint)

            paint.color = Color.rgb(255, 255, 0)
            canvas.drawCircle(r.pinX, r.pinY, 14f, paint)

            // Parabolic trajectory (dashed cyan)
            paint.strokeWidth = 5f
            paint.pathEffect = DashPathEffect(floatArrayOf(16f, 10f), 0f)
            paint.color = Color.argb(230, 0, 220, 255)
            for (i in 0 until r.arc.size - 1) {
                canvas.drawLine(r.arc[i].x, r.arc[i].y, r.arc[i + 1].x, r.arc[i + 1].y, paint)
            }
            paint.pathEffect = null

            // Aim line (red)
            paint.color = Color.argb(230, 255, 60, 60)
            canvas.drawLine(r.ballX, r.ballY, r.aimEndX, r.aimEndY, paint)

            // Landing target crosshair (orange)
            paint.color = Color.rgb(255, 150, 0)
            canvas.drawCircle(r.landX, r.landY, 22f, paint)
            canvas.drawLine(r.landX - 40, r.landY, r.landX + 40, r.landY, paint)
            canvas.drawLine(r.landX, r.landY - 40, r.landX, r.landY + 40, paint)

            // Power bar (left side)
            val barX = 36f
            val barY = 420f
            val barW = 34f
            val barH = 420f

            paint.style = Paint.Style.FILL
            paint.color = Color.argb(160, 0, 0, 0)
            canvas.drawRect(barX, barY, barX + barW, barY + barH, paint)

            val pct = r.powerPct.coerceIn(0f, 120f)
            val fillH = barH * (min(pct, 100f) / 100f)
            paint.color = when {
                pct > 100f -> Color.RED
                pct > 90f -> Color.YELLOW
                else -> Color.GREEN
            }
            canvas.drawRect(barX + 3, barY + barH - fillH, barX + barW - 3, barY + barH - 3, paint)

            paint.color = Color.WHITE
            paint.textSize = 52f
            canvas.drawText("%.1f%%".format(pct), barX + 50, barY + barH, paint)

            // HUD
            paint.textSize = 38f
            canvas.drawText(
                "ตี:%.1fy | เล็ง:%+.2fyd | แรง:%.1f%%".format(r.hitYd, r.aimOffsetYd, r.powerPct),
                60f, 100f, paint
            )

            paint.textSize = 30f
            canvas.drawText(
                "ไม้:%s(%.0fy) สูง:%.2fm ลม:%.0f@%.0f°".format(
                    GameState.clubName, GameState.clubMaxYd,
                    GameState.elevationM, GameState.windSpeed, GameState.windAngleDeg
                ),
                60f, 155f, paint
            )
        }
    }
}