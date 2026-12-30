package com.pangya.overlay

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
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
import kotlin.math.abs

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
        CharacterConfig.load(this)
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager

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
            x = 20
            y = 60
        })

        val h = Handler(Looper.getMainLooper())
        object : Runnable {
            override fun run() {
                updateInfo()
                overlay.invalidate()
                h.postDelayed(this, 100)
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
        val r = ShotCalculator.compute()
        infoRef?.text = if (r != null) {
            "Drive:%d+%d\n%s · %s\nเล็ง:%.2f° %s (%.1fy)\nตี:%.1fy (%.2f%%)\nลม:%.0fm@%.0f°(%d%%)\nD:%.1fy | %s".format(
                CharacterConfig.baseDrive, CharacterConfig.lolo,
                s.clubDef.name, s.shotType.label,
                abs(r.aimAngleDeg), r.aimSideText, abs(r.lateralYd),
                r.hitYd, r.powerPct,
                s.windSpeed, s.windAngleDeg, s.windConfidence,
                s.targetDistanceYd,
                s.captureStatus
            )
        } else {
            "Drive:%d+%d\n[D:%.1fy]\nCap:%s\nOCR:%s".format(
                CharacterConfig.baseDrive, CharacterConfig.lolo,
                s.targetDistanceYd,
                s.captureStatus.take(28),
                s.ocrStatus.take(32)
            )
        }
    }

    private fun makeBtn(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11f
            setTextColor(Color.WHITE)
            setPadding(14, 10, 14, 10)
            setBackgroundColor(Color.rgb(40, 70, 130))
            setOnClickListener {
                onClick()
                updateInfo()
            }
        }
    }

    private fun buildPanel(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(215, 0, 0, 0))
            setPadding(10, 10, 10, 10)
        }
        infoRef = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 10f
            text = "กำลังเริ่ม…"
        }
        root.addView(infoRef)

        fun row(vararg views: View) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            views.forEach { addView(it) }
        }

        root.addView(row(
            makeBtn("W+1") { GameState.windSpeed += 1f },
            makeBtn("W-1") { GameState.windSpeed = maxOf(0f, GameState.windSpeed - 1f) },
            makeBtn("AutoW") { GameState.autoWind = !GameState.autoWind },
            makeBtn("ช็อต↻") {
                val arr = ShotType.values()
                GameState.shotType = arr[(arr.indexOf(GameState.shotType) + 1) % arr.size]
            }
        ))

        root.addView(row(
            makeBtn("Sp+") { GameState.spin = (GameState.spin + 1f).coerceAtMost(10f) },
            makeBtn("Sp-") { GameState.spin = (GameState.spin - 1f).coerceAtLeast(-10f) },
            makeBtn("Cv+") { GameState.curve = (GameState.curve + 1f).coerceAtMost(10f) },
            makeBtn("Cv-") { GameState.curve = (GameState.curve - 1f).coerceAtLeast(-10f) }
        ))

        root.addView(row(
            makeBtn("D+10") { GameState.targetDistanceYd += 10f },
            makeBtn("D-10") { GameState.targetDistanceYd = maxOf(10f, GameState.targetDistanceYd - 10f) },
            makeBtn("ไม้↻") {
                GameState.clubDef = ClubData.next(GameState.clubDef)
                GameState.clubName = GameState.clubDef.name
                GameState.clubMaxYd = GameState.clubDef.baseRange
            },
            makeBtn("X") { stopSelf() }
        ))

        root.addView(row(
            makeBtn("Auto") {
                GameState.autoPos = true
                GameState.ballX = -1f; GameState.ballY = -1f
                GameState.pinX = -1f; GameState.pinY = -1f
            },
            makeBtn("Ball") { placeMode = "ball"; setTouchable(true) },
            makeBtn("Pin") { placeMode = "pin"; setTouchable(true) }
        ))

        return root
    }

    private fun fullLayoutParams(touchable: Boolean) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    )

    private fun setTouchable(touchable: Boolean) {
        wm.updateViewLayout(overlay, fullLayoutParams(touchable))
    }

    inner class OverlayView(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0 && h > 0) {
                GameState.screenW = w
                GameState.screenH = h
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (placeMode != null && e.action == MotionEvent.ACTION_DOWN) {
                GameState.autoPos = false
                when (placeMode) {
                    "ball" -> { GameState.ballX = e.x; GameState.ballY = e.y }
                    "pin" -> { GameState.pinX = e.x; GameState.pinY = e.y }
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

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6f

            paint.color = Color.rgb(0, 255, 100)
            canvas.drawCircle(r.ballX, r.ballY, 14f, paint)

            paint.color = Color.rgb(255, 255, 0)
            canvas.drawCircle(r.pinX, r.pinY, 14f, paint)

            paint.strokeWidth = 5f
            paint.pathEffect = DashPathEffect(floatArrayOf(16f, 10f), 0f)
            paint.color = Color.argb(230, 0, 220, 255)
            for (i in 0 until r.arc.size - 1) {
                canvas.drawLine(r.arc[i].x, r.arc[i].y, r.arc[i + 1].x, r.arc[i + 1].y, paint)
            }
            paint.pathEffect = null

            paint.color = Color.argb(230, 255, 60, 60)
            canvas.drawLine(r.ballX, r.ballY, r.aimEndX, r.aimEndY, paint)

            paint.color = Color.rgb(255, 150, 0)
            canvas.drawCircle(r.landX, r.landY, 22f, paint)
            canvas.drawLine(r.landX - 40, r.landY, r.landX + 40, r.landY, paint)
            canvas.drawLine(r.landX, r.landY - 40, r.landX, r.landY + 40, paint)

            val barX = 36f; val barY = 260f; val barW = 34f; val barH = 500f
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(160, 0, 0, 0)
            canvas.drawRect(barX, barY, barX + barW, barY + barH, paint)

            val pct = r.powerPct.coerceIn(0f, 120f)
            val fillH = barH * (minOf(pct, 100f) / 100f)
            paint.color = when {
                pct > 100f -> Color.RED
                pct > 90f -> Color.YELLOW
                else -> Color.GREEN
            }
            canvas.drawRect(barX + 3, barY + barH - fillH, barX + barW - 3, barY + barH - 3, paint)

            paint.color = Color.WHITE
            paint.textSize = 44f
            canvas.drawText("%.2f%% (%.1fy)".format(pct, r.hitYd), barX + 46, barY + barH, paint)

            paint.textSize = 38f
            canvas.drawText(
                "เล็ง %.2f° %s (%.1fy)".format(abs(r.aimAngleDeg), r.aimSideText, abs(r.lateralYd)),
                barX + 46, barY + barH + 46, paint
            )
        }
    }
}