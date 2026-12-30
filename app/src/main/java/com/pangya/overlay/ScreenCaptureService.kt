package com.pangya.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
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
    private val RE_CLUB = Pattern.compile("\\b(1W|2W|3W|2I|3I|4I|5I|6I|7I|8I|9I|PW|SW)\\b", Pattern.CASE_INSENSITIVE)

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY && projection != null) {
                handler.postDelayed({ recreateVirtualDisplay() }, 500)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // ต้อง startForeground ก่อน getMediaProjection เสมอ (Android 14+)
        startFg()

        val code = intent?.getIntExtra("resultCode", -1) ?: -1
        val data: Intent? = intent?.getParcelableExtra("data")

        if (code == -1 || data == null) {
            GameState.captureStatus = "ไม่ได้รับสิทธิ์จับภาพ"
            return START_NOT_STICKY
        }

        try {
            val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = mgr.getMediaProjection(code, data)
            GameState.captureStatus = "ได้รับสิทธิ์จับภาพแล้ว"
        } catch (e: Exception) {
            GameState.captureStatus = "getMediaProjection fail: ${e.message}"
            return START_NOT_STICKY
        }

        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                GameState.captureStatus = "MediaProjection ถูกหยุด"
                stopCapture()
            }
        }, handler)

        displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        displayManager?.registerDisplayListener(displayListener, handler)

        recreateVirtualDisplay()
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
        }, 700L)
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
        s.lastOcrText = result.text

        val topDistances = ArrayList<Float>()
        val bottomBarDistances = ArrayList<Float>()
        val elevations = ArrayList<Float>()
        var clubText: String? = null
        var windBottomRight: Float? = null
        var clubLeftBottom: Float? = null

        for (block in result.textBlocks) {
            for (line in block.lines) {
                val text = line.text.trim()
                val bb = line.boundingBox ?: continue
                val cx = (bb.left + bb.right) / 2f / s.screenW
                val cy = (bb.top + bb.bottom) / 2f / s.screenH

                // ระยะ y
                RE_YD.matcher(text).let { m ->
                    while (m.find()) {
                        val v = m.group(1)?.toFloatOrNull() ?: continue
                        if (v <= 5f) continue
                        if (cy < 0.45f && cx in 0.30f..0.70f) {
                            topDistances.add(v)
                        } else if (cy > 0.60f) {
                            bottomBarDistances.add(v)
                            if (cx < 0.30f) clubLeftBottom = v
                        }
                    }
                }

                // ความสูง m และ ลม m
                RE_M.matcher(text).let { m ->
                    while (m.find()) {
                        val v = m.group(1)?.toFloatOrNull() ?: continue
                        if (cy < 0.45f && cx in 0.30f..0.70f && abs(v) < 80f) {
                            elevations.add(v)
                        } else if (cy > 0.65f && cx > 0.75f && v in 0.1f..30f) {
                            windBottomRight = v
                        }
                    }
                }

                // ชื่อไม้
                RE_CLUB.matcher(text).let { m ->
                    if (m.find() && cy > 0.50f && cx < 0.35f) {
                        clubText = m.group(1)?.uppercase()
                    }
                }
            }
        }

        // ระยะหลุม: ตัวที่อยู่บนจอกลาง (ถ้ามี 2 ตัว ตัวที่ใกล้ธง/น้อยกว่าคือระยะถึงหลุม)
        if (topDistances.isNotEmpty()) {
            s.targetDistanceYd = topDistances.minOrNull() ?: topDistances[0]
        } else {
            s.targetDistanceYd = 0f
        }

        // ระยะเต็มไม้: เอาค่ามากสุดจากแถบสเกลด้านล่าง หรือค่าซ้ายล่าง
        val bottomMax = bottomBarDistances.maxOrNull()
        if (bottomMax != null && bottomMax > 20f) {
            s.clubMaxYd = bottomMax
        } else if (clubLeftBottom != null) {
            s.clubMaxYd = clubLeftBottom!!
        }

        // ความสูงหลุม
        if (elevations.isNotEmpty()) {
            s.elevationM = elevations.minByOrNull { abs(it) } ?: 0f
        } else {
            s.elevationM = 0f
        }

        // ลม (จากมุมขวาล่าง)
        windBottomRight?.let { s.windSpeed = it }

        // ไม้
        clubText?.let {
            s.clubName = it
            ClubData.find(it)?.let { def -> s.clubDef = def }
        }

        s.ocrStatus = if (s.hasData()) {
            "OCR OK: D=%.2f S=%.2f W=%.1f C=%s(%.0f)".format(
                s.targetDistanceYd, s.elevationM, s.windSpeed, s.clubName, s.clubMaxYd
            )
        } else {
            "ไม่พบเป้าหมาย (รอหน้าเล็งธง)"
        }
    }

    private fun stopCapture() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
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