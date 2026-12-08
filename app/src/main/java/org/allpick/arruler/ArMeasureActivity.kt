package org.allpick.arruler

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.UnavailableApkTooOldException
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import org.allpick.arruler.ar.ArBackgroundRenderer
import org.allpick.arruler.ar.ArPlaneRenderer
import org.allpick.arruler.ar.DisplayRotationHelper
import org.allpick.arruler.data.RulerPrefs
import org.allpick.arruler.engine.AreaUnit
import org.allpick.arruler.engine.ConfidenceLevel
import org.allpick.arruler.engine.HitSource
import org.allpick.arruler.engine.HybridHitTester
import org.allpick.arruler.engine.LengthUnit
import org.allpick.arruler.engine.MeasureMode
import org.allpick.arruler.engine.MeasurementMath
import org.allpick.arruler.engine.PointStabilizer
import org.allpick.arruler.engine.SavedPlan
import org.allpick.arruler.engine.Vec2
import org.allpick.arruler.engine.Vec3
import org.allpick.arruler.ui.ArHudOverlayView
import org.allpick.arruler.ui.HudFrameState
import org.allpick.arruler.ui.SystemBarsHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class ArMeasureActivity : AppCompatActivity(), GLSurfaceView.Renderer {

    companion object {
        const val EXTRA_MODE = "extra_mode"
    }

    private lateinit var surfaceView: GLSurfaceView
    private lateinit var hudOverlay: ArHudOverlayView
    private lateinit var tvConfidenceBadge: TextView
    private lateinit var tvGuidanceHint: TextView
    private lateinit var tvPrimaryReadout: TextView
    private lateinit var tvSecondaryReadout: TextView
    private lateinit var tabStraight: TextView
    private lateinit var tabArea: TextView
    private lateinit var tabFloorplan: TextView
    private lateinit var chipUnit: TextView
    private lateinit var chipSnap90: TextView
    private lateinit var btnFlash: TextView
    private lateinit var btnCapturePoint: TextView
    private lateinit var btnHeightPreset: Button
    private lateinit var btnSecondaryStep: Button

    private lateinit var displayRotationHelper: DisplayRotationHelper
    private val backgroundRenderer = ArBackgroundRenderer()
    private val planeRenderer = ArPlaneRenderer()

    @Volatile
    private var arSession: Session? = null
    private var installRequested = false
    private var rawDepthSupported = false
    private var torchEnabled = false

    // Active measurement state (synchronized on stateLock)
    private val stateLock = Any()
    private var currentMode = MeasureMode.STRAIGHT
    private val points = ArrayList<Vec3>()
    private var polygonClosed = false
    private var measuringCeilingStep = false
    private var measuredCeilingHeightM = 2.40f
    private var lastRawStraightMeters: Float? = null

    private val pointStabilizer = PointStabilizer(windowSize = 7, maxSpreadMeters = 0.055f)
    private var latestAimPoint: Vec3? = null
    private var latestConfidence: ConfidenceLevel = ConfidenceLevel.LOW
    private var latestHitSource: HitSource = HitSource.NONE
    private var latestCanMagneticClose = false
    private var lastUiUpdateMs = 0L

    private var lengthUnit = LengthUnit.CM
    private var areaUnit = AreaUnit.SQ_M
    private var snap90Enabled = true
    private var scaleFactor = 1.0f

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)

    private val cameraPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(this, R.string.camera_permission_needed, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SystemBarsHelper.configureDarkSystemBars(this)
        setContentView(R.layout.activity_ar_measure)
        SystemBarsHelper.applySystemBarPadding(
            findViewById(R.id.arTopControls),
            applyLeft = true,
            applyTop = true,
            applyRight = true,
            applyBottom = false
        )
        SystemBarsHelper.applySystemBarPadding(
            findViewById(R.id.arBottomDock),
            applyLeft = true,
            applyTop = false,
            applyRight = true,
            applyBottom = true
        )

        currentMode = MeasureMode.fromId(intent.getStringExtra(EXTRA_MODE))
        lengthUnit = RulerPrefs.getLengthUnit(this)
        areaUnit = RulerPrefs.getAreaUnit(this)
        snap90Enabled = RulerPrefs.isSnap90Enabled(this)
        scaleFactor = RulerPrefs.getCalibrationFactor(this)

        displayRotationHelper = DisplayRotationHelper(this)

        surfaceView = findViewById(R.id.arSurfaceView)
        hudOverlay = findViewById(R.id.arHudOverlay)
        tvConfidenceBadge = findViewById(R.id.tvConfidenceBadge)
        tvGuidanceHint = findViewById(R.id.tvGuidanceHint)
        tvPrimaryReadout = findViewById(R.id.tvPrimaryReadout)
        tvSecondaryReadout = findViewById(R.id.tvSecondaryReadout)
        tabStraight = findViewById(R.id.tabStraight)
        tabArea = findViewById(R.id.tabArea)
        tabFloorplan = findViewById(R.id.tabFloorplan)
        chipUnit = findViewById(R.id.chipUnit)
        chipSnap90 = findViewById(R.id.chipSnap90)
        btnFlash = findViewById(R.id.btnFlash)
        btnCapturePoint = findViewById(R.id.btnCapturePoint)
        btnHeightPreset = findViewById(R.id.btnHeightPreset)
        btnSecondaryStep = findViewById(R.id.btnSecondaryStep)

        surfaceView.preserveEGLContextOnPause = true
        surfaceView.setEGLContextClientVersion(2)
        surfaceView.setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        surfaceView.setRenderer(this)
        surfaceView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY

        setupListeners()
        refreshModeUI()
        refreshPrecisionChips()
        AdManager.preloadInterstitial(this)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnArLang).setOnClickListener {
            LocaleHelper.showLanguagePickerDialog(this)
        }

        btnFlash.setOnClickListener { toggleTorch() }

        tabStraight.setOnClickListener { switchMode(MeasureMode.STRAIGHT) }
        tabArea.setOnClickListener { switchMode(MeasureMode.AREA) }
        tabFloorplan.setOnClickListener { switchMode(MeasureMode.FLOORPLAN) }

        chipUnit.setOnClickListener {
            lengthUnit = lengthUnit.next()
            RulerPrefs.setLengthUnit(this, lengthUnit)
            refreshPrecisionChips()
        }

        chipSnap90.setOnClickListener {
            snap90Enabled = !snap90Enabled
            RulerPrefs.setSnap90Enabled(this, snap90Enabled)
            refreshPrecisionChips()
        }

        findViewById<View>(R.id.chipCalibrate).setOnClickListener {
            showCalibrationDialog()
        }

        btnCapturePoint.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            handleCaptureTap()
        }

        findViewById<Button>(R.id.btnUndo).setOnClickListener {
            synchronized(stateLock) {
                if (measuringCeilingStep) {
                    measuringCeilingStep = false
                    polygonClosed = false
                } else if (polygonClosed) {
                    polygonClosed = false
                } else if (points.isNotEmpty()) {
                    points.removeAt(points.lastIndex)
                }
            }
            refreshModeUI()
        }

        findViewById<Button>(R.id.btnClear).setOnClickListener {
            resetMeasurement()
        }

        btnHeightPreset.setOnClickListener {
            showCeilingPresetDialog()
        }

        btnSecondaryStep.setOnClickListener {
            handleSecondaryStepAction()
        }
    }

    private fun switchMode(mode: MeasureMode) {
        synchronized(stateLock) {
            if (currentMode == mode) return
            currentMode = mode
            points.clear()
            polygonClosed = false
            measuringCeilingStep = false
            pointStabilizer.clear()
        }
        refreshModeUI()
    }

    private fun resetMeasurement() {
        synchronized(stateLock) {
            points.clear()
            polygonClosed = false
            measuringCeilingStep = false
            pointStabilizer.clear()
        }
        refreshModeUI()
    }

    private fun toggleTorch() {
        val session = arSession ?: return
        torchEnabled = !torchEnabled
        try {
            val config = session.config
            config.flashMode = if (torchEnabled) Config.FlashMode.TORCH else Config.FlashMode.OFF
            session.configure(config)
            btnFlash.text = getString(if (torchEnabled) R.string.torch_on else R.string.torch_off)
            btnFlash.setTextColor(
                Color.parseColor(if (torchEnabled) "#FACC15" else "#FFFFFF")
            )
        } catch (_: Throwable) {
            torchEnabled = false
        }
    }

    private fun handleCaptureTap() {
        val aim: Vec3?
        val conf: ConfidenceLevel
        val mode: MeasureMode
        val isCeilingStep: Boolean
        val magneticClose: Boolean

        synchronized(stateLock) {
            aim = latestAimPoint
            conf = latestConfidence
            mode = currentMode
            isCeilingStep = measuringCeilingStep
            magneticClose = latestCanMagneticClose
        }

        if (aim == null || conf == ConfidenceLevel.LOW) {
            Toast.makeText(this, R.string.point_low_conf_warning, Toast.LENGTH_SHORT).show()
            return
        }

        if (isCeilingStep) {
            val baseY = synchronized(stateLock) { points.firstOrNull()?.y ?: 0f }
            val rawHeight = (aim.y - baseY).coerceIn(1.2f, 6.0f)
            synchronized(stateLock) {
                measuredCeilingHeightM = rawHeight
            }
            saveAndOpenFloorPlan(start3D = true)
            return
        }

        synchronized(stateLock) {
            if (polygonClosed) return

            if (mode != MeasureMode.STRAIGHT && magneticClose && points.size >= 3) {
                polygonClosed = true
                if (mode == MeasureMode.FLOORPLAN) {
                    measuringCeilingStep = true
                }
            } else {
                val finalPt = computeProcessedVertex(aim, mode)
                points.add(finalPt)

                if (mode == MeasureMode.STRAIGHT && points.size >= 2 && points.size % 2 == 0) {
                    val a = points[points.size - 2]
                    val b = points[points.size - 1]
                    lastRawStraightMeters = MeasurementMath.distance3D(a, b, 1.0f)
                }
            }
        }
        refreshModeUI()
    }

    private fun computeProcessedVertex(rawAim: Vec3, mode: MeasureMode): Vec3 {
        if (mode == MeasureMode.STRAIGHT || points.isEmpty()) {
            return rawAim
        }
        val floorY = points.first().y
        val flatCandidate = Vec3(rawAim.x, floorY, rawAim.z)
        if (!snap90Enabled || points.size < 2) {
            return flatCandidate
        }
        val refA = points[0]
        val refB = points[1]
        val refDir = Vec2(refB.x - refA.x, refB.z - refA.z)
        return MeasurementMath.snapOrthogonalXZ(points.last(), flatCandidate, refDir, 7.5f)
    }

    private fun handleSecondaryStepAction() {
        val mode: MeasureMode
        val count: Int
        val isCeilingStep: Boolean
        synchronized(stateLock) {
            mode = currentMode
            count = points.size
            isCeilingStep = measuringCeilingStep
        }

        when {
            mode == MeasureMode.FLOORPLAN && !isCeilingStep -> {
                if (count < 3) {
                    Toast.makeText(this, R.string.need_more_points, Toast.LENGTH_SHORT).show()
                    return
                }
                synchronized(stateLock) {
                    polygonClosed = true
                    measuringCeilingStep = true
                }
                refreshModeUI()
            }
            mode == MeasureMode.FLOORPLAN && isCeilingStep -> {
                saveAndOpenFloorPlan(start3D = true)
            }
            mode == MeasureMode.AREA -> {
                if (count < 3) {
                    Toast.makeText(this, R.string.need_more_points, Toast.LENGTH_SHORT).show()
                    return
                }
                synchronized(stateLock) { polygonClosed = true }
                saveAndOpenFloorPlan(start3D = false)
            }
            mode == MeasureMode.STRAIGHT -> {
                if (count < 2) return
                saveAndOpenFloorPlan(start3D = false)
            }
        }
    }

    private fun saveAndOpenFloorPlan(start3D: Boolean) {
        val snapshot: SavedPlan
        synchronized(stateLock) {
            val projected = if (currentMode == MeasureMode.STRAIGHT) {
                points.toList()
            } else {
                MeasurementMath.projectToFloorPlane(points)
            }
            val stamp = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date())
            val title = if (currentMode == MeasureMode.STRAIGHT) {
                getString(R.string.default_measure_title, stamp)
            } else {
                getString(R.string.default_room_title, stamp)
            }
            snapshot = SavedPlan(
                id = UUID.randomUUID().toString(),
                title = title,
                mode = currentMode,
                createdAtMs = System.currentTimeMillis(),
                points = projected,
                closed = polygonClosed || currentMode != MeasureMode.STRAIGHT,
                ceilingHeightM = if (currentMode == MeasureMode.FLOORPLAN) measuredCeilingHeightM else 0.0f,
                scaleFactor = scaleFactor
            )
        }
        RulerPrefs.savePlan(this, snapshot)
        val openFloorPlan = {
            if (!isFinishing && !isDestroyed) {
                val intent = Intent(this, FloorPlanActivity::class.java).apply {
                    putExtra(FloorPlanActivity.EXTRA_PLAN_ID, snapshot.id)
                    putExtra(FloorPlanActivity.EXTRA_START_3D, start3D)
                }
                startActivity(intent)
            }
        }
        AdManager.maybeShowInterstitial(this, openFloorPlan)
    }

    private fun showCeilingPresetDialog() {
        val presets = arrayOf("2.20 m", "2.30 m", "2.40 m", "2.50 m", "2.70 m", "3.00 m")
        val values = floatArrayOf(2.20f, 2.30f, 2.40f, 2.50f, 2.70f, 3.00f)
        AlertDialog.Builder(this)
            .setTitle(R.string.height_preset_title)
            .setItems(presets) { _, which ->
                synchronized(stateLock) {
                    measuredCeilingHeightM = values[which] / scaleFactor
                }
                saveAndOpenFloorPlan(start3D = true)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showCalibrationDialog() {
        val rawMeasured = lastRawStraightMeters
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }

        val infoTv = TextView(this).apply {
            text = if (rawMeasured != null) {
                getString(
                    R.string.calib_last_measured,
                    MeasurementMath.formatLength(rawMeasured, LengthUnit.CM, Locale.getDefault())
                )
            } else {
                getString(R.string.calib_no_measure)
            }
            textSize = 13.5f
            setPadding(0, 0, 0, 18)
        }
        container.addView(infoTv)

        val customEdit = EditText(this).apply {
            hint = getString(R.string.calib_custom_hint)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        }

        fun addPresetButton(labelRes: Int, actualCm: Float, tag: String) {
            val btn = Button(this).apply {
                text = getString(labelRes)
                isAllCaps = false
                setOnClickListener { customEdit.setText(String.format(Locale.US, "%.2f", actualCm)) }
            }
            container.addView(btn)
        }

        addPresetButton(R.string.calib_preset_card, 8.56f, "Card")
        addPresetButton(R.string.calib_preset_a4, 29.7f, "A4")
        addPresetButton(R.string.calib_preset_meter, 100.0f, "1m")
        container.addView(customEdit)

        AlertDialog.Builder(this)
            .setTitle(R.string.calib_title)
            .setView(container)
            .setPositiveButton(R.string.calib_apply) { _, _ ->
                val actualCm = customEdit.text.toString().toFloatOrNull()
                if (actualCm != null && actualCm > 1f && rawMeasured != null) {
                    val newFactor = MeasurementMath.computeCalibrationFactor(rawMeasured, actualCm / 100f)
                    scaleFactor = newFactor
                    RulerPrefs.setCalibration(this, newFactor, "${actualCm}cm")
                    Toast.makeText(this, getString(R.string.calib_applied_toast, newFactor), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.calib_no_measure, Toast.LENGTH_LONG).show()
                }
            }
            .setNeutralButton(R.string.calib_reset) { _, _ ->
                scaleFactor = 1.0f
                RulerPrefs.resetCalibration(this)
                Toast.makeText(this, R.string.calib_reset_toast, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun refreshPrecisionChips() {
        chipUnit.text = lengthUnit.code
        chipSnap90.text = getString(if (snap90Enabled) R.string.snap_90_on else R.string.snap_90_off)
        chipSnap90.setTextColor(Color.parseColor(if (snap90Enabled) "#34D399" else "#94A3B8"))
    }

    private fun refreshModeUI() {
        val activeColor = Color.parseColor("#38BDF8")
        val inactiveColor = Color.parseColor("#CBD5E1")
        tabStraight.setTextColor(if (currentMode == MeasureMode.STRAIGHT) activeColor else inactiveColor)
        tabArea.setTextColor(if (currentMode == MeasureMode.AREA) activeColor else inactiveColor)
        tabFloorplan.setTextColor(if (currentMode == MeasureMode.FLOORPLAN) activeColor else inactiveColor)

        val count: Int
        val isCeilingStep: Boolean
        synchronized(stateLock) {
            count = points.size
            isCeilingStep = measuringCeilingStep
        }

        btnHeightPreset.visibility = if (currentMode == MeasureMode.FLOORPLAN && isCeilingStep) View.VISIBLE else View.GONE
        btnCapturePoint.text = if (isCeilingStep) "✓" else "+"

        when {
            currentMode == MeasureMode.FLOORPLAN && !isCeilingStep && count >= 3 -> {
                btnSecondaryStep.visibility = View.VISIBLE
                btnSecondaryStep.text = getString(R.string.btn_floor_done)
            }
            currentMode == MeasureMode.FLOORPLAN && isCeilingStep -> {
                btnSecondaryStep.visibility = View.VISIBLE
                btnSecondaryStep.text = getString(R.string.btn_finish)
            }
            currentMode == MeasureMode.AREA && count >= 3 -> {
                btnSecondaryStep.visibility = View.VISIBLE
                btnSecondaryStep.text = getString(R.string.btn_finish)
            }
            currentMode == MeasureMode.STRAIGHT && count >= 2 -> {
                btnSecondaryStep.visibility = View.VISIBLE
                btnSecondaryStep.text = getString(R.string.btn_finish)
            }
            else -> {
                btnSecondaryStep.visibility = View.GONE
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
            return
        }

        if (arSession == null) {
            try {
                when (ArCoreApk.getInstance().requestInstall(this, !installRequested)) {
                    ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                        installRequested = true
                        return
                    }
                    ArCoreApk.InstallStatus.INSTALLED -> Unit
                }

                val session = Session(this)
                val config = Config(session).apply {
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                    focusMode = Config.FocusMode.AUTO
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    depthMode = when {
                        session.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY) -> {
                            rawDepthSupported = true
                            Config.DepthMode.RAW_DEPTH_ONLY
                        }
                        session.isDepthModeSupported(Config.DepthMode.AUTOMATIC) -> {
                            rawDepthSupported = false
                            Config.DepthMode.AUTOMATIC
                        }
                        else -> {
                            rawDepthSupported = false
                            Config.DepthMode.DISABLED
                        }
                    }
                }
                session.configure(config)
                arSession = session
            } catch (e: UnavailableDeviceNotCompatibleException) {
                showArUnsupportedDialog()
                return
            } catch (e: UnavailableArcoreNotInstalledException) {
                Toast.makeText(this, R.string.arcore_install_needed, Toast.LENGTH_LONG).show()
                finish()
                return
            } catch (e: UnavailableApkTooOldException) {
                Toast.makeText(this, R.string.arcore_install_needed, Toast.LENGTH_LONG).show()
                finish()
                return
            } catch (e: UnavailableSdkTooOldException) {
                Toast.makeText(this, R.string.arcore_install_needed, Toast.LENGTH_LONG).show()
                finish()
                return
            } catch (e: UnavailableUserDeclinedInstallationException) {
                finish()
                return
            } catch (_: Throwable) {
                showArUnsupportedDialog()
                return
            }
        }

        try {
            arSession?.resume()
        } catch (_: Throwable) {
            return
        }
        surfaceView.onResume()
        displayRotationHelper.onResume()
    }

    override fun onPause() {
        super.onPause()
        if (arSession != null) {
            displayRotationHelper.onPause()
            surfaceView.onPause()
            try {
                arSession?.pause()
            } catch (_: Throwable) {
            }
        }
    }

    override fun onDestroy() {
        try {
            arSession?.close()
        } catch (_: Throwable) {
        }
        arSession = null
        super.onDestroy()
    }

    private fun showArUnsupportedDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.arcore_unsupported_title)
            .setMessage(R.string.arcore_unsupported_msg)
            .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
            .setCancelable(false)
            .show()
    }

    // ---- GLSurfaceView.Renderer ----

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.03f, 0.05f, 0.10f, 1.0f)
        backgroundRenderer.createOnGlThread()
        planeRenderer.createOnGlThread()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        displayRotationHelper.onSurfaceChanged(width, height)
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val session = arSession ?: return

        displayRotationHelper.updateSessionIfNeeded(session)
        try {
            session.setCameraTextureName(backgroundRenderer.textureId)
            val frame = session.update()
            val camera = frame.camera

            backgroundRenderer.draw(frame)

            if (camera.trackingState != TrackingState.TRACKING) {
                updateHudThrottled(ConfidenceLevel.LOW, HitSource.NONE, null, false)
                return
            }

            camera.getViewMatrix(viewMatrix, 0)
            camera.getProjectionMatrix(projMatrix, 0, 0.05f, 50.0f)
            Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

            // Draw translucent cyan/emerald detected planes
            val planes = session.getAllTrackables(Plane::class.java)
            planeRenderer.drawPlanes(planes, viewMatrix, projMatrix)

            // Hybrid high-accuracy hit-test at screen center reticle
            val cx = surfaceView.width * 0.5f
            val cy = surfaceView.height * 0.5f
            val hit = HybridHitTester.hitTest(frame, cx, cy, rawDepthSupported)

            val stabilized: Vec3?
            val conf: ConfidenceLevel
            val src: HitSource
            val stability: Float
            if (hit != null) {
                stabilized = pointStabilizer.addSample(hit.worldPoint)
                conf = hit.confidence
                src = hit.source
                stability = pointStabilizer.stabilityScore()
            } else {
                stabilized = null
                conf = ConfidenceLevel.LOW
                src = HitSource.NONE
                stability = 0f
            }

            val hudSnapshot: HudFrameState
            val canClose: Boolean
            synchronized(stateLock) {
                latestAimPoint = stabilized
                latestConfidence = conf
                latestHitSource = src

                val previewAim = if (stabilized != null && !measuringCeilingStep) {
                    computeProcessedVertex(stabilized, currentMode)
                } else {
                    stabilized
                }

                canClose = previewAim != null &&
                    currentMode != MeasureMode.STRAIGHT &&
                    !polygonClosed &&
                    !measuringCeilingStep &&
                    points.size >= 3 &&
                    MeasurementMath.canAutoCloseLoop(points.first(), previewAim, points.size)
                latestCanMagneticClose = canClose

                val finalPreview = if (canClose) points.first() else previewAim

                hudSnapshot = HudFrameState(
                    vpMatrix = vpMatrix.copyOf(),
                    mode = currentMode,
                    points = points.toList(),
                    closed = polygonClosed,
                    liveAimPoint = finalPreview,
                    confidence = conf,
                    stabilityScore = stability,
                    canMagneticClose = canClose,
                    measuringCeiling = measuringCeilingStep,
                    ceilingAnchorBase = points.firstOrNull(),
                    ceilingHeightMeters = measuredCeilingHeightM,
                    lengthUnit = lengthUnit,
                    scaleFactor = scaleFactor
                )
            }

            hudOverlay.updateFrameState(hudSnapshot)
            updateHudThrottled(conf, src, hudSnapshot.liveAimPoint, canClose)
        } catch (_: Throwable) {
        }
    }

    private fun updateHudThrottled(
        conf: ConfidenceLevel,
        source: HitSource,
        aimPoint: Vec3?,
        canClose: Boolean
    ) {
        val now = System.currentTimeMillis()
        if (now - lastUiUpdateMs < 90L) return
        lastUiUpdateMs = now

        val ptsCopy: List<Vec3>
        val mode: MeasureMode
        val closed: Boolean
        val isCeiling: Boolean
        synchronized(stateLock) {
            ptsCopy = points.toList()
            mode = currentMode
            closed = polygonClosed
            isCeiling = measuringCeilingStep
        }

        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread

            // 1. Confidence traffic-light badge
            when (conf) {
                ConfidenceLevel.HIGH -> {
                    tvConfidenceBadge.text = getString(
                        if (source == HitSource.RAW_DEPTH) R.string.conf_high_depth else R.string.conf_high_plane
                    )
                    tvConfidenceBadge.setTextColor(Color.parseColor("#34D399"))
                }
                ConfidenceLevel.MEDIUM -> {
                    tvConfidenceBadge.text = getString(R.string.conf_medium)
                    tvConfidenceBadge.setTextColor(Color.parseColor("#FACC15"))
                }
                ConfidenceLevel.LOW -> {
                    tvConfidenceBadge.text = getString(R.string.conf_low)
                    tvConfidenceBadge.setTextColor(Color.parseColor("#F87171"))
                }
            }

            // 2. Step-by-step guidance hint
            tvGuidanceHint.text = when {
                conf == ConfidenceLevel.LOW -> getString(R.string.hint_scan_surface)
                canClose -> getString(R.string.hint_magnetic_close)
                isCeiling -> getString(R.string.hint_floor_step2)
                mode == MeasureMode.STRAIGHT -> getString(
                    if (ptsCopy.size % 2 == 0) R.string.hint_straight_start else R.string.hint_straight_end
                )
                mode == MeasureMode.AREA -> getString(R.string.hint_area_tap)
                else -> getString(R.string.hint_floor_step1)
            }

            // 3. Live primary & secondary numeric readout
            val locale = Locale.getDefault()
            val pyeongLabel = getString(R.string.unit_pyeong)
            val tatamiLabel = getString(R.string.unit_tatami)

            if (isCeiling && aimPoint != null && ptsCopy.isNotEmpty()) {
                val liveH = ((aimPoint.y - ptsCopy.first().y) * scaleFactor).coerceAtLeast(0f)
                tvPrimaryReadout.text = "H " + MeasurementMath.formatLength(liveH, lengthUnit, locale)
                val area = MeasurementMath.polygonAreaSqMeters(ptsCopy, scaleFactor)
                tvSecondaryReadout.text = "${MeasurementMath.formatArea(area, AreaUnit.SQ_M, pyeongLabel, tatamiLabel, locale)} · " +
                    MeasurementMath.formatVolume(area * liveH, locale)
            } else if (mode == MeasureMode.STRAIGHT) {
                val liveMeters = when {
                    ptsCopy.size % 2 == 1 && aimPoint != null ->
                        MeasurementMath.distance3D(ptsCopy.last(), aimPoint, scaleFactor)
                    ptsCopy.size >= 2 ->
                        MeasurementMath.distance3D(ptsCopy[ptsCopy.size - 2], ptsCopy[ptsCopy.size - 1], scaleFactor)
                    else -> 0f
                }
                tvPrimaryReadout.text = MeasurementMath.formatLength(liveMeters, lengthUnit, locale)
                tvSecondaryReadout.text = if (kotlin.math.abs(scaleFactor - 1f) > 0.002f) {
                    String.format(locale, "Scale %.3fx", scaleFactor)
                } else {
                    ""
                }
            } else {
                val previewPts = if (!closed && aimPoint != null && ptsCopy.isNotEmpty()) {
                    ptsCopy + aimPoint
                } else {
                    ptsCopy
                }
                val perim = MeasurementMath.polygonPerimeterMeters(previewPts, closed, scaleFactor)
                val area = MeasurementMath.polygonAreaSqMeters(previewPts, scaleFactor)
                tvPrimaryReadout.text = MeasurementMath.formatLength(perim, lengthUnit, locale)
                tvSecondaryReadout.text = if (area > 0.01f) {
                    "${MeasurementMath.formatArea(area, AreaUnit.SQ_M, pyeongLabel, tatamiLabel, locale)}  (${MeasurementMath.formatArea(area, AreaUnit.PYEONG, pyeongLabel, tatamiLabel, locale)})"
                } else {
                    ""
                }
            }
        }
    }
}
