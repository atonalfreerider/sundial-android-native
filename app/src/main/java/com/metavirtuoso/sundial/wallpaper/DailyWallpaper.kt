package com.metavirtuoso.sundial.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.annotation.WorkerThread
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.metavirtuoso.sundial.ui.SundialView
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Updates the celestial wallpaper: the solar view on the home screen and, if chosen, the Earth
 * view on the lock screen. Every run sets both, one after the other (see [WallpaperRenderer]).
 */
class DailyWallpaperWorker(appContext: Context, params: WorkerParameters) : Worker(appContext, params) {
    override fun doWork(): Result {
        if (!DailyWallpaperScheduler.isEnabled(applicationContext)) return Result.success()
        return try {
            WallpaperRenderer.apply(applicationContext)
            Result.success()
        } catch (_: Throwable) {
            Result.retry()
        }
    }
}

object DailyWallpaperScheduler {
    private const val PREFERENCES = "daily_heliocentric_wallpaper"
    private const val ENABLED = "enabled"
    private const val USE_LOCK_SCREEN = "use_lock_screen"
    private const val PERIODIC_WORK = "celestial_wallpaper_every_15_minutes"
    private const val IMMEDIATE_WORK = "daily_heliocentric_wallpaper_now"
    /** Earlier versions ran home and lock as separate jobs, which could write at the same time. */
    private val RETIRED_WORK = listOf(
        "daily_heliocentric_wallpaper_periodic",
        "daily_heliocentric_wallpaper_home",
        "daily_heliocentric_wallpaper_lock",
    )

    /**
     * Keeps the celestial wallpaper scheduled once the person has turned it on. It is strictly
     * opt-in: the app never touches the device wallpaper until that switch is on.
     */
    fun configureForRequest(context: Context) {
        if (isEnabled(context)) schedule(context, restart = false)
    }

    fun isEnabled(context: Context): Boolean = preferences(context).getBoolean(ENABLED, false)

    fun usesLockScreen(context: Context): Boolean =
        preferences(context).getBoolean(USE_LOCK_SCREEN, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(ENABLED, enabled).apply()
        if (enabled) {
            schedule(context, restart = true)
            applyNow(context)
        } else {
            val manager = WorkManager.getInstance(context)
            (RETIRED_WORK + PERIODIC_WORK + IMMEDIATE_WORK).forEach(manager::cancelUniqueWork)
            WallpaperRenderer.forgetLastFrames(context)
        }
    }

    fun setUseLockScreen(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(USE_LOCK_SCREEN, enabled).apply()
        if (isEnabled(context)) applyNow(context)
    }

    fun applyNow(context: Context) {
        val request = OneTimeWorkRequest.Builder(DailyWallpaperWorker::class.java).build()
        WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    /**
     * One job every 15 minutes (WorkManager's shortest period). It starts a period from now, so
     * it never runs alongside the immediate update that switching the wallpaper on asks for.
     */
    private fun schedule(context: Context, restart: Boolean) {
        val manager = WorkManager.getInstance(context)
        RETIRED_WORK.forEach(manager::cancelUniqueWork)
        val request = PeriodicWorkRequest.Builder(DailyWallpaperWorker::class.java, 15, TimeUnit.MINUTES)
            .setInitialDelay(15, TimeUnit.MINUTES)
            .build()
        manager.enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            if (restart) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
}

internal object WallpaperRenderer {
    private const val FRAMES = "celestial_wallpaper_frames"
    private const val HOME_FRAME = "home"
    private const val LOCK_FRAME = "lock"

    /**
     * Sets the home wallpaper and then the lock wallpaper. Only one update runs at a time in the
     * process: two overlapping writes leave SystemUI reading a half-written image, and it then
     * falls back to the default wallpaper.
     *
     * Nothing is kept on the device: each frame is rendered in memory, handed to the system,
     * which replaces the previous wallpaper with it, and freed. A frame identical to the one
     * already set is not written again.
     */
    @WorkerThread
    @Synchronized
    fun apply(context: Context) {
        val dimensions = displayDimensions(context)
        val manager = WallpaperManager.getInstance(context)
        setFrame(context, manager, dimensions, SundialView.ViewState.HELIOCENTRIC, WallpaperManager.FLAG_SYSTEM, HOME_FRAME)
        if (DailyWallpaperScheduler.usesLockScreen(context)) {
            setFrame(context, manager, dimensions, SundialView.ViewState.GEOCENTRIC, WallpaperManager.FLAG_LOCK, LOCK_FRAME)
        }
    }

    /** After the wallpaper is switched off, the next switch-on always writes fresh frames. */
    fun forgetLastFrames(context: Context) {
        context.getSharedPreferences(FRAMES, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun setFrame(
        context: Context,
        manager: WallpaperManager,
        dimensions: Pair<Int, Int>,
        state: SundialView.ViewState,
        target: Int,
        frameKey: String,
    ) {
        val bitmap = renderOnMainThread(context, dimensions.first, dimensions.second, state)
        try {
            val frames = context.getSharedPreferences(FRAMES, Context.MODE_PRIVATE)
            val fingerprint = fingerprint(bitmap)
            if (frames.getLong(frameKey, 0L) == fingerprint) return
            manager.setBitmap(bitmap, Rect(0, 0, bitmap.width, bitmap.height), false, target)
            frames.edit().putLong(frameKey, fingerprint).apply()
        } finally {
            bitmap.recycle()
        }
    }

    /** A 64-bit FNV-1a hash of the pixels, to tell whether a frame changed. */
    private fun fingerprint(bitmap: Bitmap): Long {
        val buffer = ByteBuffer.allocate(bitmap.byteCount)
        bitmap.copyPixelsToBuffer(buffer)
        var hash = -0x340d631b7bdddcdbL
        for (byte in buffer.array()) {
            hash = (hash xor (byte.toLong() and 0xFF)) * 0x100000001b3L
        }
        return hash
    }

    private fun displayDimensions(context: Context): Pair<Int, Int> {
        val windowManager = context.getSystemService(WindowManager::class.java)
        return if (android.os.Build.VERSION.SDK_INT >= 30) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            @Suppress("DEPRECATION")
            context.resources.displayMetrics.run { widthPixels to heightPixels }
        }
    }

    private fun renderOnMainThread(
        context: Context,
        width: Int,
        height: Int,
        state: SundialView.ViewState,
    ): Bitmap {
        // Waiting here on the main thread would deadlock; only the worker renders wallpapers.
        check(Looper.myLooper() != Looper.getMainLooper())
        val bitmap = AtomicReference<Bitmap>()
        val failure = AtomicReference<Throwable>()
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                bitmap.set(SundialView(context).renderWallpaperBitmap(width, height, wallpaperState = state))
            } catch (error: Throwable) {
                failure.set(error)
            } finally {
                latch.countDown()
            }
        }
        check(latch.await(20, TimeUnit.SECONDS)) { "Wallpaper rendering timed out" }
        failure.get()?.let { throw it }
        return checkNotNull(bitmap.get())
    }
}
