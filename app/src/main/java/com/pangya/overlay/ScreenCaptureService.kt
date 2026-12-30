package com.pangya.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.regex.Pattern
import kotlin.math.abs

class ScreenCaptureService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    private var busy = false
    private var displayManager: DisplayManager? = null

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val RE_YD = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*y", Pattern.CASE_INSENSITIVE)
    private val RE_M = Pattern.compile("(-?\\d+(?:\\.\\d+)?)\\s*m\\b", Pattern.CASE_INSENSITIVE)
    private val RE_CLUB = Pattern.compile("^\\s*(\\d+)\\s*([IWi])\\s*$", Pattern.CASE_INSENSITIVE)

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY && projection != null) {
                handler.postDelayed({ recreateVirtualDisplay() }, 400)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra("resultCode", -1) ?: -1
        val data: Intent? = intent?.getParcelableExtra("data")

        if (code != -1 && data != null) {
            val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = mgr.getMediaProjection(code, data)
            GameState.captureStatus = "ได้รับสิทธิ์จับภาพแล้ว"
        } else {
            GameState.captureStatus = "ไม่ได้ resultCode/data"
        }

        startFg()
        displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        displayManager?.registerDisplayListener(displayListener, handler)

        if (projection != null) {
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    GameState.captureStatus = "MediaProjection ถูกหยุด"
                    stopCapture()
                }
            }, handler)
            recreateVirtualDisplay()
        }
        return START_STICKY
    }

    private fun startFg() {
        val ch = NotificationChannel(
            "pangya_cap", "Pangya Capture", NotificationManager.IMPORTANCE_LOW
        )
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)

        val notif = Notification.Builder(this, "pangya_cap")
            .setContentTitle("Pangya Overlay กำลังอ่านจอ")
            .setContentText("อย่าปัดการแจ้งเตือนนี้ออก")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notif)
        }
    }

    private fun currentScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        return dm.widthPixels to dm.heightPixels
    }

    private fun recreateVirtualDisplay() {
        val proj = projection ?: return
        try {
            virtualDisplay?.release()
            imageReader?.close()

            val (w, h) = currentScreenSize()
            GameState.screenW = w
            GameState.screenH = h
            GameState.captureStatus = "จับภาพ ${w}x${h}"

            imageReader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            virtualDisplay = proj.createVirtualDisplay(
                "PangyaCap", w, h, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader!!.surface, null, handler
            )
            loop()
        } catch (e: Exception) {
            GameState.captureStatus = "สร้าง VirtualDisplay ไม่ได้: ${e.message}"
        }
    }

    private fun loop() {
        handler.postDelayed({
            if (!busy) processLatest()
            loop()
        }, 800L)
    }

    private fun processLatest() {
        val img = imageReader?.acquireLatestImage() ?: return
        try {
            val plane = img.planes[0]
            val w = img.width
            val h = img.height
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * w

            val bmp = Bitmap.createBitmap(
                w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888
            )
            bmp.copyPixelsFromBuffer(buffer)
            val clean = Bitmap.createBitmap(bmp, 0, 0, w, h)
            val scaled = Bitmap.createScaledBitmap(clean, w / 2, h / 2, false)
            bmp.recycle()
            clean.recycle()

            busy = true
            recognizer.process(InputImage.fromBitmap(scaled, 0))
                .addOnSuccessListener { result -> parse(result) }
                .addOnFailureListener { e ->
                    GameState.ocrStatus = "OCR fail: ${e.message}"
                }
                .addOnCompleteListener {
                    busy = false
                    if (!scaled.isRecycled) scaled.recycle()
                }
        } catch (e: Exception) {
            busy = false
            GameState.ocrStatus = "อ่านภาพ fail: ${e.message}"
        } finally {
            img.close()
        }
    }

    private fun parse(result: com.google.mlkit.vision.text.Text) {
        val s = GameState
        val full = result.text
        s.lastOcrText = full

        val ydItems = ArrayList<Pair<Float, Float>>() // value, cy
        val elevItems = ArrayList<Float>()
        var clubName: String? = null
        var clubBottom: Float? = null
        var windNum: Float? = null

        for (block in result.textBlocks) {
            for (line in block.lines) {
                val text = line.text.trim()
                val bb = line.boundingBox ?: continue
                val cx = (bb.left + bb.right) / 2f / s.screenW
                val cy = (bb.top + bb.bottom) / 2f / s.screenH

                RE_YD.matcher(text).let { m ->
                    while (m.find()) {
                        val v = m.group(1)?.toFloatOrNull() ?: continue
                        if (v > 5f) {
                            // เก็บค่าที่อยู่โซนบนกลางจอ (ระยะเป้าหมาย / ระยะไม้)
                            if (cy < 0.45f && cx in 0.25f..0.75f) {
                                ydItems.add(v to cy)
                            }
                            // โซนซ้ายล่าง (ระยะเต็มไม้)
                            if (cy > 0.6f && cx < 0.35f) {
                                clubBottom = v
                            }
                        }
                    }
                }

                RE_M.matcher(text).let { m ->
                    while (m.find()) {
                        val v = m.group(1)?.toFloatOrNull() ?: continue
                        if (cy < 0.4f && cx in 0.25f..0.75f && abs(v) < 80f) {
                            elevItems.add(v)
                        } else if (cy > 0.65f && cx > 0.75f && v in 0.5f..25f) {
                            windNum = v
                        }
                    }
                }

                RE_CLUB.matcher(text).let { m ->
                    if (m.find() && cy > 0.6f && cx < 0.35f) {
                        clubName = (m.group(1) ?: "") + (m.group(2)?.uppercase() ?: "")
                    }
                }
            }
        }

        // ระยะบนจอ: ตัวบนสุดคือระยะไม้ (163.00y) ตัวถัดมาคือเป้าหมาย (159.85y)
        if (ydItems.isNotEmpty()) {
            ydItems.sortBy { it.second }
            if (ydItems.size >= 2) {
                s.clubMaxYd = ydItems[0].first
                s.targetDistanceYd = ydItems[1].first
            } else {
                s.targetDistanceYd = ydItems[0].first
            }
        }

        if (clubBottom != null) s.clubMaxYd = clubBottom
        if (elevItems.isNotEmpty()) {
            s.elevationM = elevItems.minByOrNull { abs(it) } ?: s.elevationM
        }
        clubName?.let { s.clubName = it }
        windNum?.let { s.windSpeed = it }

        s.ocrStatus = "OCR OK | D=%.2f S=%.2f W=%.1f".format(
            s.targetDistanceYd, s.elevationM, s.windSpeed
        )
    }

    private fun stopCapture() {
        virtualDisplay?.release(); virtualDisplay = null
        imageReader?.close(); imageReader = null
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        displayManager?.unregisterDisplayListener(displayListener)
        stopCapture()
        projection?.stop()
        projection = null
        recognizer.close()
        super.onDestroy()
    }
}