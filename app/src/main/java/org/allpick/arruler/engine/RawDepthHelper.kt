package org.allpick.arruler.engine

import android.media.Image
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.exceptions.NotYetAvailableException
import java.nio.ByteOrder

data class RawDepthSample(
    val worldPoint: Vec3,
    val depthMeters: Float,
    val confidenceNormalized: Float,
    val confidenceLevel: ConfidenceLevel
)

/**
 * Samples ARCore Raw Depth API (16-bit depth + 8-bit confidence map) using a 3x3 median
 * neighborhood filter and unprojects into 3D world space using camera imageIntrinsics.
 * Always closes native Image buffers in finally blocks to prevent frame buffer leaks.
 */
object RawDepthHelper {
    private const val MIN_VALID_DEPTH_M = 0.18f
    private const val MAX_VALID_DEPTH_M = 5.50f
    private const val HIGH_CONFIDENCE_THRESHOLD = 0.72f
    private const val MEDIUM_CONFIDENCE_THRESHOLD = 0.42f

    fun sampleWorldPoint(
        frame: Frame,
        viewX: Float,
        viewY: Float
    ): RawDepthSample? {
        var depthImage: Image? = null
        var confImage: Image? = null
        try {
            depthImage = frame.acquireRawDepthImage16Bits()
            confImage = frame.acquireRawDepthConfidenceImage()

            val depthWidth = depthImage.width
            val depthHeight = depthImage.height
            if (depthWidth <= 0 || depthHeight <= 0) return null

            val viewCoords = floatArrayOf(viewX, viewY)
            val imgNormCoords = FloatArray(2)
            frame.transformCoordinates2d(
                Coordinates2d.VIEW,
                viewCoords,
                Coordinates2d.IMAGE_NORMALIZED,
                imgNormCoords
            )
            val normX = imgNormCoords[0]
            val normY = imgNormCoords[1]
            if (normX !in 0f..1f || normY !in 0f..1f) return null

            val cx = (normX * depthWidth).toInt().coerceIn(0, depthWidth - 1)
            val cy = (normY * depthHeight).toInt().coerceIn(0, depthHeight - 1)

            val depthPlane = depthImage.planes[0]
            val depthBuffer = depthPlane.buffer.order(ByteOrder.nativeOrder())
            val depthRowStride = depthPlane.rowStride
            val depthPixelStride = depthPlane.pixelStride

            val confPlane = confImage.planes[0]
            val confBuffer = confPlane.buffer
            val confRowStride = confPlane.rowStride
            val confPixelStride = confPlane.pixelStride

            val validDepths = ArrayList<Float>(9)
            val validConfs = ArrayList<Float>(9)

            // 3x3 neighborhood filter for noise-resistant raw depth
            for (dy in -1..1) {
                val py = (cy + dy).coerceIn(0, depthHeight - 1)
                for (dx in -1..1) {
                    val px = (cx + dx).coerceIn(0, depthWidth - 1)
                    val depthIndex = py * depthRowStride + px * depthPixelStride
                    if (depthIndex < 0 || depthIndex + 1 >= depthBuffer.limit()) continue
                    val depthMm = depthBuffer.getShort(depthIndex).toInt() and 0xFFFF
                    if (depthMm <= 0) continue

                    val depthMeters = depthMm * 0.001f
                    if (depthMeters < MIN_VALID_DEPTH_M || depthMeters > MAX_VALID_DEPTH_M) continue

                    val confIndex = py * confRowStride + px * confPixelStride
                    val confByte = if (confIndex in 0 until confBuffer.limit()) {
                        confBuffer.get(confIndex).toInt() and 0xFF
                    } else {
                        0
                    }
                    val confNorm = confByte / 255f
                    if (confNorm >= MEDIUM_CONFIDENCE_THRESHOLD) {
                        validDepths.add(depthMeters)
                        validConfs.add(confNorm)
                    }
                }
            }

            if (validDepths.isEmpty()) return null

            validDepths.sort()
            validConfs.sort()
            val medianDepth = validDepths[validDepths.size / 2]
            val medianConf = validConfs[validConfs.size / 2]

            val intrinsics = frame.camera.imageIntrinsics
            val focal = intrinsics.focalLength
            val principal = intrinsics.principalPoint
            val dims = intrinsics.imageDimensions
            if (focal[0] <= 1f || focal[1] <= 1f || dims[0] <= 0 || dims[1] <= 0) return null

            val u = normX * dims[0]
            val v = normY * dims[1]

            // Camera space in ARCore: +X right, +Y up, -Z forward
            val camX = (u - principal[0]) * medianDepth / focal[0]
            val camY = -(v - principal[1]) * medianDepth / focal[1]
            val camZ = -medianDepth

            val worldCoords = frame.camera.pose.transformPoint(floatArrayOf(camX, camY, camZ))
            val level = when {
                medianConf >= HIGH_CONFIDENCE_THRESHOLD && validDepths.size >= 4 -> ConfidenceLevel.HIGH
                medianConf >= MEDIUM_CONFIDENCE_THRESHOLD -> ConfidenceLevel.MEDIUM
                else -> ConfidenceLevel.LOW
            }

            return RawDepthSample(
                worldPoint = Vec3(worldCoords[0], worldCoords[1], worldCoords[2]),
                depthMeters = medianDepth,
                confidenceNormalized = medianConf,
                confidenceLevel = level
            )
        } catch (_: NotYetAvailableException) {
            return null
        } catch (_: Throwable) {
            return null
        } finally {
            try {
                depthImage?.close()
            } catch (_: Throwable) {
            }
            try {
                confImage?.close()
            } catch (_: Throwable) {
            }
        }
    }
}
