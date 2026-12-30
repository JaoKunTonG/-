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

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val RE_YD = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*y", Pattern.CASE_INSENSITIVE)
    private val RE_M = Pattern.compile("(-?\\d+(?:\\.\\d+)?)\\s*m\\b", Pattern.CASE_INSENSITIVE)
    private val RE_CLUB = Pattern.compile("^\\s*(\\d+)\\s*([IWi])\\s*$", Pattern.CASE_INSENSITIVE)
    private val RE_PURE_NUM = Pattern.compile("^\\s*(\\d+(?:\\.\\d+)?)\\s*$")

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra("resultCode", -1) ?: -1
        val data: Intent? = intent?.getParcelableExtra("data")
        startForegroundNotification()
        if (code != -1 && data != null) startCapture(code, data)
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val ch = NotificationChannel(
            "pangya_cap",
            "Pangya Capture",
            NotificationManager.IMPORTANCE_LOW
        )
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)

        val notif = Notification.Builder(this, "pangya_cap")
            .setContentTitle("Pangya Overlay กำลังอ่านจอ")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notif)
        }
    }

    private fun startCapture(code: Int, data: Intent) {
        stopCapture()
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mgr.getMediaProjection(code, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopCapture() }
        }, handler)

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        val w = dm.widthPixels
        val h = dm.heightPixels

        GameState.screenW = w
        GameState.screenH = h

        imageReader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        virtualDisplay = projection?.createVirtualDisplay(
            "PangyaCap",
            w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            handler
        )
        loop()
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
                .addOnSuccessListener { result -> parse(result, w, h) }
                .addOnCompleteListener {
                    busy = false
                    if (!scaled.isRecycled) scaled.recycle()
                }
        } catch (_: Exception) {
            busy = false
        } finally {
            img.close()
        }
    }

    private fun parse(result: com.google.mlkit.vision.text.Text, sw: Int, sh: Int) {
        val s = GameState
        s.lastOcrText = result.text

        val distances = ArrayList<Pair<Float, Float>>()
        val elevations = ArrayList<Float>()
        var clubName: String? = null
        var clubMax: Float? = null
        var windCandidate: Float? = null

        for (block in result.textBlocks) {
            for (line in block.lines) {
                val text = line.text.trim()
                val bb = line.boundingBox
                val cx = if (bb != null) (bb.left + bb.right) / 2f / sw else 0.5f
                val cy = if (bb != null) (bb.top + bb.bottom) / 2f / sh else 0.5f

                RE_YD.matcher(text).let { m ->
                    while (m.find()) {
                        val v = m.group(1)?.toFloatOrNull() ?: continue
                        if (cy < 0.45f && cx in 0.25f..0.75f && v > 10f) {
                            distances.add(v to cy)
                        } else if (cy > 0.55f && cx < 0.35f && v >= 30f) {
                            clubMax = v
                        }
                    }
                }

                RE_M.matcher(text).let { m ->
                    while (m.find()) {
                        val v = m.group(1)?.toFloatOrNull() ?: continue
                        if (cy < 0.35f && cx in 0.25f..0.75f && abs(v) < 50f) {
                            elevations.add(v)
                        } else if (cy > 0.7f && cx > 0.75f && v in 0.5f..20f) {
                            windCandidate = v
                        }
                    }
                }

                RE_CLUB.matcher(text).let { m ->
                    if (m.find() && cy > 0.55f && cx < 0.35f) {
                        val num = m.group(1) ?: ""
                        val suit = m.group(2)?.uppercase() ?: ""
                        clubName = num + suit
                    }
                }

                if (windCandidate == null && cy > 0.65f && cx < 0.2f) {
                    RE_PURE_NUM.matcher(text).let { m ->
                        if (m.find()) {
                            val v = m.group(1)?.toFloatOrNull()
                            if (v != null && v in 1f..20f) windCandidate = v
                        }
                    }
                }
            }
        }

        if (distances.isNotEmpty()) {
            distances.sortBy { it.second }
            s.targetDistanceYd = distances.first().first
        }

        if (elevations.isNotEmpty()) {
            s.elevationM = elevations.minByOrNull { abs(it) } ?: s.elevationM
        }

        clubName?.let { s.clubName = it }
        clubMax?.let { s.clubMaxYd = it }
        windCandidate?.let { s.windSpeed = it }
    }

    private fun stopCapture() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        projection?.stop()
        projection = null
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopCapture()
        recognizer.close()
        super.onDestroy()
    }
}