package com.example.recorder

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.R
import com.example.model.RecorderState
import com.example.model.RecordingStatus
import com.example.util.FormatUtils
import kotlin.math.abs

class FloatingOverlayController(
    private val context: Context,
    private val onStartOrResumeClick: () -> Unit,
    private val onPauseClick: () -> Unit,
    private val onStopClick: () -> Unit,
    private val onToggleDrawingClick: () -> Unit,
    private val onDismissOverlayClick: () -> Unit,
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density

    private var menuRoot: LinearLayout? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var drawingView: DrawingOverlayView? = null
    private var drawingParams: WindowManager.LayoutParams? = null

    private var statusDot: View? = null
    private var timerText: TextView? = null
    private var controlsRow: LinearLayout? = null
    private var drawingToolbar: LinearLayout? = null
    private var collapseBtn: TextView? = null

    private var btnStartResume: ImageButton? = null
    private var btnPause: ImageButton? = null
    private var btnStop: ImageButton? = null
    private var btnDraw: ImageButton? = null
    private var btnDismiss: ImageButton? = null

    private var isCollapsed = false
    private var selectedColorHex = "#FF3B4E"
    private var selectedStrokeWidthDp = 5f
    private val colorSwatches = mutableListOf<Pair<String, View>>()

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun isMenuAttached(): Boolean = menuRoot != null

    fun showMenu(state: RecorderState) {
        if (!canDrawOverlays()) return
        if (menuRoot == null) {
            createMenuView()
        }
        updateState(state)
    }

    fun hideAll() {
        hideDrawingLayer()
        menuRoot?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        menuRoot = null
        menuParams = null
        colorSwatches.clear()
    }

    fun setDrawingEnabled(enabled: Boolean) {
        if (!canDrawOverlays()) return
        if (enabled) {
            if (drawingView == null) {
                val canvas = DrawingOverlayView(context).apply {
                    brushColor = Color.parseColor(selectedColorHex)
                    brushWidthDp = selectedStrokeWidthDp
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    overlayWindowType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                )
                runCatching {
                    windowManager.addView(canvas, params)
                    drawingView = canvas
                    drawingParams = params
                }
            }
            // Keep menu above drawing canvas
            reattachMenuOnTop()
            drawingToolbar?.visibility = View.VISIBLE
        } else {
            hideDrawingLayer()
            drawingToolbar?.visibility = View.GONE
        }
    }

    private fun hideDrawingLayer() {
        drawingView?.let { canvas ->
            runCatching { windowManager.removeView(canvas) }
        }
        drawingView = null
        drawingParams = null
    }

    private fun reattachMenuOnTop() {
        val root = menuRoot ?: return
        val params = menuParams ?: return
        runCatching {
            windowManager.removeViewImmediate(root)
            windowManager.addView(root, params)
        }
    }

    fun updateState(state: RecorderState) {
        if (menuRoot == null) return

        val dotColor = when (state.status) {
            RecordingStatus.RECORDING -> Color.parseColor("#FF3B4E")
            RecordingStatus.PAUSED -> Color.parseColor("#FFB020")
            RecordingStatus.COUNTDOWN -> Color.parseColor("#FFB020")
            RecordingStatus.SAVING -> Color.parseColor("#00D2B4")
            RecordingStatus.IDLE -> Color.parseColor("#00D2B4")
        }
        (statusDot?.background as? GradientDrawable)?.setColor(dotColor)

        timerText?.text = when (state.status) {
            RecordingStatus.COUNTDOWN -> "${state.countdownRemaining}s"
            RecordingStatus.RECORDING, RecordingStatus.PAUSED -> FormatUtils.formatDuration(state.elapsedMs)
            RecordingStatus.SAVING -> "Salvando"
            RecordingStatus.IDLE -> "TelaCast"
        }

        val isIdle = state.status == RecordingStatus.IDLE
        val isRecording = state.status == RecordingStatus.RECORDING
        val isPaused = state.status == RecordingStatus.PAUSED

        btnStartResume?.apply {
            isEnabled = isIdle || isPaused
            alpha = if (isEnabled) 1f else 0.35f
            background = pillButtonBg(
                fillColor = if (isIdle || isPaused) Color.parseColor("#3300D2B4") else Color.TRANSPARENT,
                strokeColor = if (isIdle || isPaused) Color.parseColor("#8800D2B4") else Color.TRANSPARENT,
            )
        }

        btnPause?.apply {
            isEnabled = isRecording
            alpha = if (isRecording) 1f else 0.35f
            background = pillButtonBg(
                fillColor = if (isRecording) Color.parseColor("#33FFB020") else Color.TRANSPARENT,
                strokeColor = if (isRecording) Color.parseColor("#88FFB020") else Color.TRANSPARENT,
            )
        }

        btnStop?.apply {
            isEnabled = isRecording || isPaused
            alpha = if (isEnabled) 1f else 0.35f
            background = pillButtonBg(
                fillColor = if (isEnabled) Color.parseColor("#44FF3B4E") else Color.TRANSPARENT,
                strokeColor = if (isEnabled) Color.parseColor("#AAFF3B4E") else Color.TRANSPARENT,
            )
        }

        btnDraw?.apply {
            background = pillButtonBg(
                fillColor = if (state.isDrawingMode) Color.parseColor("#4400D2B4") else Color.parseColor("#18FFFFFF"),
                strokeColor = if (state.isDrawingMode) Color.parseColor("#FF00D2B4") else Color.parseColor("#33FFFFFF"),
            )
        }

        btnDismiss?.visibility = if (isIdle && !state.isDrawingMode) View.VISIBLE else View.GONE

        if (state.isDrawingMode != (drawingView != null)) {
            setDrawingEnabled(state.isDrawingMode)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createMenuView() {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(Color.argb(196, 15, 20, 30))
                setStroke(dp(1), Color.argb(90, 255, 255, 255))
            }
        }

        val dot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                marginEnd = dp(6)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#00D2B4"))
            }
        }
        statusDot = dot

        val timer = TextView(context).apply {
            text = "TelaCast"
            setTextColor(Color.parseColor("#F4F6FA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE
            setPadding(0, 0, dp(6), 0)
        }
        timerText = timer

        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        controlsRow = controls

        val startBtn = makeIconButton(R.drawable.ic_overlay_play, "Iniciar ou retomar gravação") {
            onStartOrResumeClick()
        }
        val pauseBtn = makeIconButton(R.drawable.ic_overlay_pause, "Pausar gravação") {
            onPauseClick()
        }
        val stopBtn = makeIconButton(R.drawable.ic_overlay_stop, "Parar gravação") {
            onStopClick()
        }
        val drawBtn = makeIconButton(R.drawable.ic_overlay_draw, "Desenhar na tela") {
            onToggleDrawingClick()
        }
        val dismissBtn = makeIconButton(R.drawable.ic_overlay_close, "Ocultar menu flutuante") {
            onDismissOverlayClick()
        }

        btnStartResume = startBtn
        btnPause = pauseBtn
        btnStop = stopBtn
        btnDraw = drawBtn
        btnDismiss = dismissBtn

        controls.addView(startBtn)
        controls.addView(pauseBtn)
        controls.addView(stopBtn)
        controls.addView(drawBtn)
        controls.addView(dismissBtn)

        val collapseToggle = TextView(context).apply {
            text = "▾"
            setTextColor(Color.parseColor("#A2ACC0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(36))
            contentDescription = "Recolher ou expandir menu flutuante"
            setOnClickListener {
                isCollapsed = !isCollapsed
                controls.visibility = if (isCollapsed) View.GONE else View.VISIBLE
                text = if (isCollapsed) "▸" else "▾"
            }
        }
        collapseBtn = collapseToggle

        pill.addView(dot)
        pill.addView(timer)
        pill.addView(controls)
        pill.addView(collapseToggle)

        // Drawing Toolbar (only visible when drawing mode is ON)
        val drawBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(6)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(Color.argb(208, 15, 20, 30))
                setStroke(dp(1), Color.argb(100, 0, 210, 180))
            }
        }
        drawingToolbar = drawBar

        val paletteHexes = listOf("#FF3B4E", "#00D2B4", "#FFB020", "#FFFFFF")
        paletteHexes.forEach { hex ->
            val swatch = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                    marginEnd = dp(8)
                }
                setOnClickListener {
                    selectedColorHex = hex
                    drawingView?.brushColor = Color.parseColor(hex)
                    refreshColorSwatches()
                }
            }
            colorSwatches.add(hex to swatch)
            drawBar.addView(swatch)
        }
        refreshColorSwatches()

        val sizeBtn = TextView(context).apply {
            text = "5px"
            setTextColor(Color.parseColor("#F4F6FA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = pillButtonBg(Color.parseColor("#22FFFFFF"), Color.parseColor("#44FFFFFF"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(32),
            ).apply { marginEnd = dp(6) }
            setOnClickListener {
                selectedStrokeWidthDp = when (selectedStrokeWidthDp) {
                    3f -> 5f
                    5f -> 9f
                    else -> 3f
                }
                drawingView?.brushWidthDp = selectedStrokeWidthDp
                text = "${selectedStrokeWidthDp.toInt()}px"
            }
        }
        drawBar.addView(sizeBtn)

        val undoBtn = makeIconButton(R.drawable.ic_overlay_undo, "Desfazer traço") {
            drawingView?.undo()
        }
        val clearBtn = makeIconButton(R.drawable.ic_overlay_clear, "Limpar desenho") {
            drawingView?.clearAll()
        }
        val closeDrawBtn = makeIconButton(R.drawable.ic_overlay_close, "Sair do modo desenho") {
            onToggleDrawingClick()
        }
        drawBar.addView(undoBtn)
        drawBar.addView(clearBtn)
        drawBar.addView(closeDrawBtn)

        root.addView(pill)
        root.addView(drawBar)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(96)
        }

        // Smooth drag-anywhere touch listener on pill container
        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var isDragging = false

        pill.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > dp(4) || abs(dy) > dp(4)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        params.x = initialX + dx
                        params.y = initialY + dy
                        runCatching { windowManager.updateViewLayout(root, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> isDragging
                else -> false
            }
        }

        runCatching {
            windowManager.addView(root, params)
            menuRoot = root
            menuParams = params
        }
    }

    private fun refreshColorSwatches() {
        colorSwatches.forEach { (hex, view) ->
            val selected = hex == selectedColorHex
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(hex))
                if (selected) {
                    setStroke(dp(2), Color.WHITE)
                } else {
                    setStroke(dp(1), Color.argb(120, 255, 255, 255))
                }
            }
        }
    }

    private fun makeIconButton(
        iconRes: Int,
        desc: String,
        onClick: () -> Unit,
    ): ImageButton = ImageButton(context).apply {
        setImageDrawable(ContextCompat.getDrawable(context, iconRes))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        contentDescription = desc
        background = pillButtonBg(Color.parseColor("#18FFFFFF"), Color.parseColor("#30FFFFFF"))
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply {
            marginEnd = dp(4)
        }
        setPadding(dp(8), dp(8), dp(8), dp(8))
        setOnClickListener { onClick() }
    }

    private fun pillButtonBg(fillColor: Int, strokeColor: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
        }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun dp(value: Int): Int = (value * density).toInt()
}
