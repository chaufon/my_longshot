package com.chaufon.mylongshot

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.widget.Toast
import java.io.File
import java.nio.ByteOrder

/**
 * One capture, from the floating Start button to the finished image.
 *
 * The button is hidden for the first and last frame, so both are clean. Frames in between tell the
 * stitcher where the button is. Buttons and life cycle run on the main thread; frames on [worker].
 */
class CaptureService : Service() {
    private enum class State { READY, STARTING, RECORDING, STOPPING, DONE }

    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("capture")
    private lateinit var worker: Handler
    private var state = State.READY
    private var projection: MediaProjection? = null
    private var button: FloatingButton? = null
    private var width = 0
    private var height = 0
    private var density = 0

    // Used only on the worker thread.
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var store: RowStore? = null
    private var stitcher: Stitcher? = null
    private var mask: Mask? = null
    private var settling = true // the button is appearing or disappearing: keep the newest frame, don't join it
    private var stopping = false
    private var hasNewest = false
    private var firstPending = true
    private var black = false
    private var failure: Throwable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        @Suppress("DEPRECATION")
        val consent = intent?.getParcelableExtra<Intent>(EXTRA_CONSENT)
        if (consent == null) {
            if (current == null) stopSelf()
            return START_NOT_STICKY
        }
        showNotification()
        if (current != null) return START_NOT_STICKY
        current = this
        thread.start()
        worker = Handler(thread.looper)

        projection = getSystemService(MediaProjectionManager::class.java)
            .getMediaProjection(Activity.RESULT_OK, consent)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stop(cleanEnd = false) // screen locked, or stopped from the status bar
        }, main)

        val screen = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        screen.getRealMetrics(metrics)
        width = metrics.widthPixels
        height = metrics.heightPixels
        density = metrics.densityDpi
        button = FloatingButton(this, width, height, onMain = {
            when (state) {
                State.READY -> start()
                State.RECORDING -> stop(cleanEnd = true)
                else -> Unit
            }
        }, onCancel = { if (state == State.READY) close() }).also { it.show() }
        return START_NOT_STICKY
    }

    private fun start() {
        state = State.STARTING
        button?.hide()
        main.postDelayed({
            if (state != State.STARTING) return@postDelayed
            worker.post { attempt { openDisplay() } }
        }, SETTLE_MS)
    }

    private fun openDisplay() {
        val temp = File(cacheDir, "rows.tmp")
        store = RowStore(width, temp).also { stitcher = Stitcher(width, height, Settings(this).limit, it) }
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3).also {
            it.setOnImageAvailableListener({ r -> attempt { onFrame(r) } }, worker)
            display = projection?.createVirtualDisplay(
                "long capture", width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, it.surface, null, worker,
            )
        }
    }

    private fun onFrame(reader: ImageReader) {
        val s = stitcher ?: return
        val image = reader.acquireLatestImage() ?: return
        if (stopping && hasNewest) s.add(mask) // a newer frame came, so this one isn't the last
        image.use { copy(it, s.input) }
        if (firstPending) {
            firstPending = false
            black = looksBlack(s.input)
            s.add(null)
            main.post { showStop() }
        } else if (settling) {
            hasNewest = true
        } else {
            val result = s.add(mask)
            if (s.full) return stopAtLimit()
            if (result == Stitcher.Result.LOST) {
                if (!warning) { warning = true; main.postDelayed(warn, WARN_MS) }
            } else if (warning) {
                warning = false
                main.removeCallbacks(warn)
                main.post { if (state == State.RECORDING) button?.showText(R.string.stop) }
            }
        }
    }

    private fun stopAtLimit() {
        settling = true
        stopping = true
        main.post { stop(cleanEnd = true) }
    }

    private var warning = false
    private val warn = Runnable { if (state == State.RECORDING) button?.showText(R.string.too_fast) }

    private fun showStop() {
        if (state != State.STARTING) return
        state = State.RECORDING
        val b = button ?: return
        b.showText(R.string.stop)
        main.postDelayed({
            val m = b.mask()
            worker.post { mask = m; settling = false }
        }, SETTLE_MS)
    }

    /** With [cleanEnd], hides the button and waits for one last frame without it. */
    private fun stop(cleanEnd: Boolean) {
        when (state) {
            State.READY -> return close()
            State.STOPPING, State.DONE -> return
            else -> Unit
        }
        state = State.STOPPING
        if (cleanEnd) {
            worker.post { if (!stopping) { settling = true; stopping = true; hasNewest = false } }
            button?.hide()
            main.postDelayed({ worker.post { finishImage() } }, END_MS)
        } else {
            worker.post { hasNewest = false; finishImage() }
        }
    }

    fun stopFromTile() = stop(cleanEnd = false) // the Quick Settings panel covers the last frame

    private fun finishImage() {
        main.post { button?.showText(R.string.saving) }
        var gap = warning
        var full = false
        var image: Uri? = null
        val started = !firstPending
        attempt {
            display?.release()
            reader?.close()
            val s = stitcher
            val rows = store
            if (failure == null && started && s != null && rows != null) {
                if (hasNewest) gap = s.add(null, last = true) == Stitcher.Result.LOST
                full = s.full
                s.finish()
                stitcher = null
                image = Captures.add(this) { rows.writePng(it, s.reversed) }
            }
        }
        store?.close()
        store = null
        val error = failure
        main.post {
            if (error != null) {
                Toast.makeText(this, getString(R.string.failed, error.toString()), Toast.LENGTH_LONG).show()
            } else if (image != null) {
                startActivity(
                    Intent(this, PreviewActivity::class.java).setData(image).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(PreviewActivity.EXTRA_GAP, gap && !full).putExtra(PreviewActivity.EXTRA_FULL, full)
                        .putExtra(PreviewActivity.EXTRA_BLACK, black),
                )
            }
            // Android lets us open the pop-up because our button is on screen, so remove it afterwards.
            main.postDelayed({ close() }, 500)
        }
    }

    /** Runs worker code; a failure (such as a full disk) ends the capture with a message. */
    private fun attempt(block: () -> Unit) {
        if (failure != null) return
        try {
            block()
        } catch (e: Exception) {
            fail(e)
        } catch (e: OutOfMemoryError) {
            fail(e)
        }
    }

    private fun fail(e: Throwable) {
        Log.e("MyLongshot", "Capture failed", e)
        failure = e
        main.post { stop(cleanEnd = false) }
    }

    private fun close() {
        state = State.DONE
        stopSelf()
    }

    override fun onDestroy() {
        state = State.DONE
        main.removeCallbacksAndMessages(null)
        button?.remove()
        projection?.stop()
        if (thread.isAlive) {
            worker.post { display?.release(); reader?.close(); store?.close() }
            thread.quitSafely()
        }
        if (current === this) current = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        val landscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (width != 0 && landscape != (width > height)) stop(cleanEnd = false) // rotated: frames no longer fit
    }

    private fun showNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        val text = getString(R.string.notification)
        manager.createNotificationChannel(NotificationChannel("capture", text, NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, "capture")
            .setSmallIcon(R.drawable.ic_tile).setContentTitle(text).setOngoing(true).build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    }

    private fun copy(image: Image, into: IntArray) {
        val plane = image.planes[0]
        val ints = plane.buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        val stride = plane.rowStride / 4
        for (y in 0 until height) {
            ints.position(y * stride)
            ints.get(into, y * width, width)
        }
    }

    /** Protected apps come out black below the status bar. */
    private fun looksBlack(px: IntArray): Boolean {
        for (i in height / 6 * width until height * 4 / 5 * width step 7) if (px[i] and 0xFFFFFF != 0) return false
        return true
    }

    companion object {
        const val EXTRA_CONSENT = "consent"
        private const val SETTLE_MS = 300L
        private const val END_MS = 700L // long enough for a scroll bar to fade before the last frame
        private const val WARN_MS = 500L

        /** The running capture, if any. Read and written on the main thread. */
        var current: CaptureService? = null
            private set
    }
}
