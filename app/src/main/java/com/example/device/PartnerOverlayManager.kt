package com.example.device

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

import com.example.data.PartnerEvent
import kotlinx.coroutines.flow.MutableSharedFlow

object AppForegroundTracker {
    @Volatile
    var isForeground: Boolean = false

    @Volatile
    var isMessagesOpen: Boolean = false

    @Volatile
    var isAdminUnlocked: Boolean = false

    @Volatile
    var selectedConnectionId: String? = null

    @Volatile
    var pendingSignUpDisplayName: String? = null

    val inAppNudgeEvents = MutableSharedFlow<PartnerEvent>(extraBufferCapacity = 32)
}

object PartnerOverlayManager {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var nudgeView: View? = null
    private var ringView: View? = null
    private var linkView: View? = null
    private var nudgeAutoDismissRunnable: Runnable? = null
    private var linkAutoDismissRunnable: Runnable? = null

    private fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun buildCardBackground(strokeColor: Int, fillColor: Int = Color.parseColor("#1D0912")): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 42f
            setColor(fillColor)
            setStroke(4, strokeColor)
        }
    }

    private fun buildPinkButtonBackground(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 28f
            setColor(Color.parseColor("#F43F7B"))
        }
    }

    fun deliverIncomingNudge(
        context: Context,
        notificationHelper: PartnerNotificationHelper,
        event: PartnerEvent,
        senderDisplayName: String
    ) {
        val appCtx = context.applicationContext
        notificationHelper.pulseNudgeVibration()
        if (AppForegroundTracker.isForeground) {
            AppForegroundTracker.inAppNudgeEvents.tryEmit(event)
            return
        }
        if (Settings.canDrawOverlays(appCtx)) {
            showNudgeOverlay(
                context = appCtx,
                senderName = senderDisplayName,
                message = event.payloadText,
                onOverlayFailed = {
                    notificationHelper.showNudgeNotificationFallback(
                        eventId = event.id,
                        senderName = senderDisplayName,
                        messageText = event.payloadText
                    )
                }
            )
        } else {
            notificationHelper.showNudgeNotificationFallback(
                eventId = event.id,
                senderName = senderDisplayName,
                messageText = event.payloadText
            )
        }
    }

    fun showNudgeOverlay(
        context: Context,
        senderName: String,
        message: String,
        onOverlayFailed: (() -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        if (!Settings.canDrawOverlays(appCtx)) {
            onOverlayFailed?.invoke()
            return
        }
        mainHandler.post {
            dismissNudgeOverlayInternal(appCtx)
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            if (wm == null) {
                onOverlayFailed?.invoke()
                return@post
            }
            val maxCardWidth = (appCtx.resources.displayMetrics.widthPixels * 0.86f).toInt()
            val container = LinearLayout(appCtx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(appCtx, 24).toFloat()
                    setColor(Color.parseColor("#F01D0912"))
                    setStroke(dp(appCtx, 2).coerceAtLeast(3), Color.parseColor("#F43F7B"))
                }
                val padH = dp(appCtx, 20)
                val padV = dp(appCtx, 13)
                setPadding(padH, padV, padH, padV)
                elevation = dp(appCtx, 12).toFloat()
            }

            val titleTv = TextView(appCtx).apply {
                text = "Nudge from $senderName"
                setTextColor(Color.parseColor("#FF6B9D"))
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                maxWidth = maxCardWidth
            }

            val bodyTv = TextView(appCtx).apply {
                text = message
                setTextColor(Color.WHITE)
                textSize = 14.5f
                gravity = Gravity.CENTER
                maxWidth = maxCardWidth
                setPadding(0, dp(appCtx, 4), 0, 0)
            }
            container.addView(titleTv)
            container.addView(bodyTv)
            container.setOnClickListener { dismissNudgeOverlayInternal(appCtx) }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                x = 0
                y = dp(appCtx, 80)
            }

            try {
                container.alpha = 0f
                container.translationY = dp(appCtx, 26).toFloat()
                wm.addView(container, params)
                nudgeView = container
                container.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220L)
                    .start()
                val runnable = Runnable { dismissNudgeOverlayInternal(appCtx) }
                nudgeAutoDismissRunnable = runnable
                mainHandler.postDelayed(runnable, 4500L)
            } catch (_: Throwable) {
                nudgeView = null
                onOverlayFailed?.invoke()
            }
        }
    }

    fun showRingOverlay(context: Context, senderName: String, onStopClicked: () -> Unit) {
        val appCtx = context.applicationContext
        if (!Settings.canDrawOverlays(appCtx)) return
        mainHandler.post {
            dismissRingOverlayInternal(appCtx)
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            val container = LinearLayout(appCtx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = buildCardBackground(Color.parseColor("#FF4D6D"), Color.parseColor("#280A15"))
                val padH = dp(appCtx, 16)
                val padV = dp(appCtx, 14)
                setPadding(padH, padV, padH, padV)
                elevation = dp(appCtx, 12).toFloat()
            }

            val textCol = LinearLayout(appCtx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleTv = TextView(appCtx).apply {
                text = "Incoming Partner Ring"
                setTextColor(Color.WHITE)
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
            }
            val subTv = TextView(appCtx).apply {
                text = "$senderName is ringing your phone!"
                setTextColor(Color.parseColor("#F5B7C8"))
                textSize = 13f
                setPadding(0, dp(appCtx, 2), 0, 0)
            }
            textCol.addView(titleTv)
            textCol.addView(subTv)

            val stopBtn = Button(appCtx).apply {
                text = "Stop Ring"
                isAllCaps = false
                setTextColor(Color.parseColor("#18060E"))
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                background = buildPinkButtonBackground()
                setPadding(dp(appCtx, 14), dp(appCtx, 8), dp(appCtx, 14), dp(appCtx, 8))
                setOnClickListener {
                    dismissRingOverlayInternal(appCtx)
                    onStopClicked()
                }
            }

            container.addView(textCol)
            container.addView(stopBtn)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(appCtx, 52)
                horizontalMargin = 0.04f
            }

            try {
                wm.addView(container, params)
                ringView = container
            } catch (_: Exception) {
            }
        }
    }

    fun dismissRingOverlay(context: Context) {
        val appCtx = context.applicationContext
        mainHandler.post { dismissRingOverlayInternal(appCtx) }
    }

    fun showLinkOpeningOverlay(context: Context, senderName: String, url: String, onOpenNow: () -> Unit) {
        val appCtx = context.applicationContext
        if (!Settings.canDrawOverlays(appCtx)) return
        mainHandler.post {
            dismissLinkOverlayInternal(appCtx)
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            val container = LinearLayout(appCtx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = buildCardBackground(Color.parseColor("#F43F7B"))
                val padH = dp(appCtx, 16)
                val padV = dp(appCtx, 12)
                setPadding(padH, padV, padH, padV)
                elevation = dp(appCtx, 10).toFloat()
            }

            val textCol = LinearLayout(appCtx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleTv = TextView(appCtx).apply {
                text = "Link from $senderName"
                setTextColor(Color.parseColor("#FF6B9D"))
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            }
            val urlTv = TextView(appCtx).apply {
                text = url
                setTextColor(Color.WHITE)
                textSize = 12f
                maxLines = 1
                setPadding(0, dp(appCtx, 2), dp(appCtx, 8), 0)
            }
            textCol.addView(titleTv)
            textCol.addView(urlTv)

            val openBtn = Button(appCtx).apply {
                text = "Open"
                isAllCaps = false
                setTextColor(Color.parseColor("#18060E"))
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                background = buildPinkButtonBackground()
                setPadding(dp(appCtx, 14), dp(appCtx, 6), dp(appCtx, 14), dp(appCtx, 6))
                setOnClickListener {
                    dismissLinkOverlayInternal(appCtx)
                    onOpenNow()
                }
            }

            container.addView(textCol)
            container.addView(openBtn)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(appCtx, 52)
                horizontalMargin = 0.04f
            }

            try {
                wm.addView(container, params)
                linkView = container
                val runnable = Runnable { dismissLinkOverlayInternal(appCtx) }
                linkAutoDismissRunnable = runnable
                mainHandler.postDelayed(runnable, 4500L)
            } catch (_: Exception) {
            }
        }
    }

    private fun dismissNudgeOverlayInternal(appCtx: Context) {
        nudgeAutoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        nudgeAutoDismissRunnable = null
        val view = nudgeView ?: return
        nudgeView = null
        view.animate().cancel()
        try {
            (appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.removeViewImmediate(view)
        } catch (_: Exception) {
            try {
                (appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.removeView(view)
            } catch (_: Exception) {
            }
        }
    }

    private fun dismissRingOverlayInternal(appCtx: Context) {
        val view = ringView ?: return
        ringView = null
        try {
            (appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.removeView(view)
        } catch (_: Exception) {
        }
    }

    private fun dismissLinkOverlayInternal(appCtx: Context) {
        linkAutoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        linkAutoDismissRunnable = null
        val view = linkView ?: return
        linkView = null
        try {
            (appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.removeView(view)
        } catch (_: Exception) {
        }
    }
}
