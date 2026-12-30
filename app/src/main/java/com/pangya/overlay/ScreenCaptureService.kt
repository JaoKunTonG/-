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
import android.os.HandlerThread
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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class ScreenCaptureService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private lateinit var workerThread: HandlerThread
    private lateinit var worker: Handler
    private val mainHandler = Handler(Looper.getMainLooper())

    private var busyOcr = false
    private var displayManager: DisplayManager? = null

    // สถานะสำหรับ Frame Diff
    private var lastFrameHash: Int = 0
    private var lastOcrTime: Long = 0

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val RE_YD = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*y", Pattern.CASE_INSENSITIVE)
    private val RE_M = Pattern.compile("(-?\\d+(?:\\.\\d+)?)\\s*m\\b", Pattern.CASE_INSENSITIVE)
    private val RE_CLUB = Pattern.compile("\\b(1W|2W|3W|2I|3I|4I|5I|6I|7I|8I|9I|PW|SW)\\b", Pattern.CASE_INSENSITIVE)
    private val RE_HOLE = Pattern.compile("Hole\\s*(\\d+)", Pattern.CASE_INSENSITIVE)

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY && projection != null) {
                mainHandler.postDelayed({ recreateVirtualDisplay() }, 400)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg()
        val code = intent?.getIntExtra("resultCode", -1) ?: -1
        val data: Intent? = intent?.getParcelableExtra("data")
        if (code == -1 || data == null) {
            GameState.captureStatus = "ไม่ได้รับสิทธิ์จับภาพ"
            return START_NOT_STICKY
        }

        workerThread = HandlerThread("PangyaCaptureWorker").also { it.start() }
        worker = Handler(workerThread.looper)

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
        }, worker)

        displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        displayManager?.registerDisplayListener(displayListener, mainHandler)

        recreateVirtualDisplay()
        return START_STICKY
    }

    private fun startFg() {
        val ch = NotificationChannel(
            "pangya_cap", "Pangya Capture", NotificationManager.IMPORTANCE_LOW
        )
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        val notif = Notification.Builder(this, "pangya_cap")
            .setContentTitle("Pangya Overlay (Real-time)")
            .setContentText("กำลังอ่านจอแบบเรียลไทม์")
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
            GameState.captureStatus = "จับภาพ ${w}x${h} (realtime)"
            imageReader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
            virtualDisplay = proj.createVirtualDisplay(
                "PangyaCap", w, h, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader!!.surface, null, worker
            )
            startFastLoop()
            startOcrLoop()
        } catch (e: Exception) {
            GameState.captureStatus = "สร้าง VirtualDisplay ไม่ได้: ${e.message}"
        }
    }

    // ─── ลูปเร็ว 180ms: ลม 360° + สโลป ───
    private fun startFastLoop() {
        val task = object : Runnable {
            override fun run() {
                try {
                    fastProcess()
                } catch (_: Exception) {}
                worker.postDelayed(this, 180L)
            }
        }
        worker.post(task)
    }

    private fun fastProcess() {
        val img = imageReader?.acquireLatestImage() ?: return
        try {
            val bmp = imageToBitmap(img)
            val scaled = Bitmap.createScaledBitmap(bmp, bmp.width / 3, bmp.height / 3, false)
            bmp.recycle()

            detectWindAngle360(scaled)
            detectSlopeBall(scaled)

            if (!scaled.isRecycled) scaled.recycle()
        } finally {
            img.close()
        }
    }

    // ─── ลูป OCR 700ms: ระยะ/ความสูง/ไม้ (ข้ามถ้าภาพไม่เปลี่ยน) ───
    private fun startOcrLoop() {
        val task = object : Runnable {
            override fun run() {
                if (!busyOcr) {
                    try {
                        ocrProcess()
                    } catch (_: Exception) {}
                }
                worker.postDelayed(this, 700L)
            }
        }
        worker.post(task)
    }

    private fun ocrProcess() {
        val img = imageReader?.acquireLatestImage() ?: return
        try {
            val bmp = imageToBitmap(img)
            val scaled = Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, false)
            bmp.recycle()

            // Frame diff: ถ้าภาพเหมือนเดิมภายใน 1.5 วิ ข้าม OCR
            val hash = quickHash(scaled)
            val now = System.currentTimeMillis()
            if (hash == lastFrameHash && now - lastOcrTime < 1500L) {
                scaled.recycle()
                return
            }
            lastFrameHash = hash
            lastOcrTime = now

            busyOcr = true
            recognizer.process(InputImage.fromBitmap(scaled, 0))
                .addOnSuccessListener { result -> parse(result) }
                .addOnFailureListener { e ->
                    GameState.ocrStatus = "OCR fail: ${e.message}"
                }
                .addOnCompleteListener {
                    busyOcr = false
                    if (!scaled.isRecycled) scaled.recycle()
                }
        } finally {
            img.close()
        }
    }

    private fun imageToBitmap(img: android.media.Image): Bitmap {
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
        bmp.recycle()
        return clean
    }

    private fun quickHash(bmp: Bitmap): Int {
        val w = bmp.width
        val h = bmp.height
        var hash = 17
        val stepX = (w / 16).coerceAtLeast(1)
        val stepY = (h / 16).coerceAtLeast(1)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                hash = hash * 31 + bmp.getPixel(x, y)
                x += stepX
            }
            y += stepY
        }
        return hash
    }

    // ── ตรวจจับลูกศรลม 360° (เหมือนเดิม) ──
    private fun detectWindAngle360(bmp: Bitmap) {
        if (!GameState.autoWind) return
        val w = bmp.width
        val h = bmp.height
        val x0 = (w * 0.86f).toInt().coerceIn(0, w - 1)
        val x1 = (w * 0.998f).toInt().coerceIn(x0 + 1, w)
        val y0 = (h * 0.64f).toInt().coerceIn(0, h - 1)
        val y1 = (h * 0.97f).toInt().coerceIn(y0 + 1, h)
        val rw = x1 - x0
        val rh = y1 - y0
        if (rw <= 4 || rh <= 4) return

        val pixels = IntArray(rw * rh)
        bmp.getPixels(pixels, 0, rw, x0, y0, rw, rh)

        val ptsX = ArrayList<Double>(400)
        val ptsY = ArrayList<Double>(400)
        var sumX = 0.0
        var sumY = 0.0

        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            if (b > 140 && g > 70 && (b - r) > 45 && r < 140) {
                val px = (i % rw).toDouble()
                val py = (i / rw).toDouble()
                ptsX.add(px); ptsY.add(py)
                sumX += px; sumY += py
            }
        }
        val n = ptsX.size
        if (n < 50) {
            GameState.windDebug = "ไม่พบลูกศรลม (n=$n)"
            GameState.windConfidence = 0
            return
        }

        val mx = sumX / n
        val my = sumY / n
        var sxx = 0.0; var sxy = 0.0; var syy = 0.0
        for (i in 0 until n) {
            val dx = ptsX[i] - mx
            val dy = ptsY[i] - my
            sxx += dx * dx; sxy += dx * dy; syy += dy * dy
        }
        val theta = 0.5 * atan2(2.0 * sxy, sxx - syy)
        var vx = cos(theta); var vy = sin(theta)

        val rcx = rw / 2.0; val rcy = rh / 2.0
        if (vx * (mx - rcx) + vy * (my - rcy) < 0.0) {
            vx = -vx; vy = -vy
        }
        val screenDeg = Math.toDegrees(atan2(vy, vx))
        val windDeg = ((90.0 - screenDeg) % 360.0 + 360.0) % 360.0

        GameState.windAngleDeg = windDeg.toFloat()
        GameState.windConfidence = (70 + (n / 20)).coerceAtMost(98)
        GameState.windDebug = "ลม %.0f° (n=%d)".format(windDeg, n)
    }

    // ── ตรวจจับสโลป/ลูกเอียง (เหมือนเดิม) ──
    private fun detectSlopeBall(bmp: Bitmap) {
        val w = bmp.width; val h = bmp.height
        val x0 = (w * 0.03f).toInt().coerceIn(0, w - 1)
        val x1 = (w * 0.22f).toInt().coerceIn(x0 + 1, w)
        val y0 = (h * 0.52f).toInt().coerceIn(0, h - 1)
        val y1 = (h * 0.92f).toInt().coerceIn(y0 + 1, h)
        val rw = x1 - x0; val rh = y1 - y0
        if (rw < 8 || rh < 8) return

        val pixels = IntArray(rw * rh)
        bmp.getPixels(pixels, 0, rw, x0, y0, rw, rh)

        var sumYBlue = 0.0; var cntBlue = 0
        var sumYWhite = 0.0; var cntWhite = 0

        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val py = (i / rw).toDouble()
            if (b > 160 && g > 100 && r < 100) {
                sumYBlue += py; cntBlue++
            } else if (r > 200 && g > 200 && b > 200) {
                sumYWhite += py; cntWhite++
            }
        }
        if (cntBlue > 10 && cntWhite > 10) {
            val diff = (sumYBlue / cntBlue) - (sumYWhite / cntWhite)
            GameState.slope = if (abs(diff) < 2.0) 0f else (diff / 5.0).toFloat()
        }
    }

    private fun parse(result: com.google.mlkit.vision.text.Text) {
        val s = GameState
        s.lastOcrText = result.text

        val topDistances = ArrayList<Float>()
        val elevations = ArrayList<Float>()
        var clubText: String? = null
        var windTextNum: Float? = null

        for (block in result.textBlocks) {
            for (line in block.lines) {
                val text = line.text.trim()
                val bb = line.boundingBox ?: continue
                val cx = (bb.left + bb.right) / 2f / s.screenW
                val cy = (bb.top + bb.bottom) / 2f / s.screenH

                if (cy < 0.15f) {
                    RE_HOLE.matcher(text).let { m ->
                        if (m.find()) s.holeName = "Hole " + m.group(1)
                    }
                    listOf("Ice Cannon", "Wind Hill", "Blue Lagoon", "Sepia Wind", "Wiz City")
                        .find { text.contains(it, true) }?.let { s.courseName = it }
                }

                RE_YD.matcher(text).let { m ->
                    while (m.find()) {
                        val v = m.group(1)?.toFloatOrNull() ?: continue
                        if (v > 5f && cy < 0.45f && cx in 0.25f..0.75f) topDistances.add(v)
                    }
                }

                RE_M.matcher(text).let { m ->
                    while (m.find()) {
                        val v = m.group(1)?.toFloatOrNull() ?: continue
                        if (cy < 0.45f && cx in 0.25f..0.75f && abs(v) < 100f) elevations.add(v)
                        else if (cy > 0.65f && cx > 0.75f && v in 0.1f..30f) windTextNum = v
                    }
                }

                RE_CLUB.matcher(text).let { m ->
                    if (m.find() && cy > 0.50f && cx < 0.35f) clubText = m.group(1)?.uppercase()
                }
            }
        }

        if (topDistances.isNotEmpty()) s.targetDistanceYd = topDistances.minOrNull() ?: topDistances[0]
        if (elevations.isNotEmpty()) s.elevationM = elevations.minByOrNull { abs(it) } ?: 0f
        windTextNum?.let { s.windSpeed = it }
        clubText?.let {
            s.clubName = it
            ClubData.find(it)?.let { def -> s.clubDef = def }
        }
        s.clubMaxYd = s.clubDef.baseRange

        s.ocrStatus = if (s.hasData()) {
            "D=%.2fy S=%.2fm W=%.0fm@%.0f° (RT)".format(
                s.targetDistanceYd, s.elevationM, s.windSpeed, s.windAngleDeg
            )
        } else "รอหน้าเล็งธง"
    }

    private fun stopCapture() {
        virtualDisplay?.release(); virtualDisplay = null
        imageReader?.close(); imageReader = null
    }

    override fun onDestroy() {
        displayManager?.unregisterDisplayListener(displayListener)
        stopCapture()
        projection?.stop(); projection = null
        recognizer.close()
        if (::workerThread.isInitialized) workerThread.quitSafely()
        super.onDestroy()
    }
}