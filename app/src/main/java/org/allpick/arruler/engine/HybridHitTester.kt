package org.allpick.arruler.engine

import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Point
import com.google.ar.core.TrackingState

data class HybridHitResult(
    val worldPoint: Vec3,
    val confidence: ConfidenceLevel,
    val source: HitSource,
    val depthMeters: Float,
    val isRawDepthAssisted: Boolean
)

/**
 * Hybrid high-accuracy hit-tester combining:
 * 1. ARCore Plane Polygon Hit-Test (primary for walls & floors)
 * 2. ARCore Raw Depth + Confidence Map (3x3 median unprojection for irregular surfaces & corners)
 * 3. ARCore DepthPoint & Oriented Feature Point fallback
 */
object HybridHitTester {

    fun hitTest(
        frame: Frame,
        viewX: Float,
        viewY: Float,
        rawDepthEnabled: Boolean
    ): HybridHitResult? {
        val camera = frame.camera
        if (camera.trackingState != TrackingState.TRACKING) return null

        val rawDepthSample = if (rawDepthEnabled) {
            RawDepthHelper.sampleWorldPoint(frame, viewX, viewY)
        } else {
            null
        }

        val hits = try {
            frame.hitTest(viewX, viewY)
        } catch (_: Throwable) {
            emptyList()
        }

        // Priority 1: Detected Plane inside its polygon (most stable for floors & flat walls)
        for (hit in hits) {
            val trackable = hit.trackable
            if (trackable is Plane &&
                trackable.trackingState == TrackingState.TRACKING &&
                trackable.isPoseInPolygon(hit.hitPose)
            ) {
                val pose = hit.hitPose
                val planePt = Vec3(pose.tx(), pose.ty(), pose.tz())
                // Blend slight raw depth confirmation if consistent within 6cm
                val refined = if (rawDepthSample != null &&
                    rawDepthSample.confidenceLevel == ConfidenceLevel.HIGH &&
                    MeasurementMath.distance3D(planePt, rawDepthSample.worldPoint, 1f) < 0.06f
                ) {
                    Vec3(
                        planePt.x * 0.7f + rawDepthSample.worldPoint.x * 0.3f,
                        planePt.y * 0.7f + rawDepthSample.worldPoint.y * 0.3f,
                        planePt.z * 0.7f + rawDepthSample.worldPoint.z * 0.3f
                    )
                } else {
                    planePt
                }
                return HybridHitResult(
                    worldPoint = refined,
                    confidence = ConfidenceLevel.HIGH,
                    source = HitSource.PLANE_POLYGON,
                    depthMeters = hit.distance,
                    isRawDepthAssisted = rawDepthSample != null
                )
            }
        }

        // Priority 2: High/Medium confidence Raw Depth point (handles corners, furniture, edges)
        if (rawDepthSample != null && rawDepthSample.confidenceLevel != ConfidenceLevel.LOW) {
            return HybridHitResult(
                worldPoint = rawDepthSample.worldPoint,
                confidence = rawDepthSample.confidenceLevel,
                source = HitSource.RAW_DEPTH,
                depthMeters = rawDepthSample.depthMeters,
                isRawDepthAssisted = true
            )
        }

        // Priority 3: ARCore DepthPoint or Feature Point with estimated surface normal
        for (hit in hits) {
            val trackable = hit.trackable
            if (trackable is DepthPoint && trackable.trackingState == TrackingState.TRACKING) {
                val pose = hit.hitPose
                return HybridHitResult(
                    worldPoint = Vec3(pose.tx(), pose.ty(), pose.tz()),
                    confidence = ConfidenceLevel.MEDIUM,
                    source = HitSource.DEPTH_POINT,
                    depthMeters = hit.distance,
                    isRawDepthAssisted = true
                )
            }
            if (trackable is Point &&
                trackable.trackingState == TrackingState.TRACKING &&
                trackable.orientationMode == Point.OrientationMode.ESTIMATED_SURFACE_NORMAL
            ) {
                val pose = hit.hitPose
                return HybridHitResult(
                    worldPoint = Vec3(pose.tx(), pose.ty(), pose.tz()),
                    confidence = ConfidenceLevel.MEDIUM,
                    source = HitSource.FEATURE_POINT,
                    depthMeters = hit.distance,
                    isRawDepthAssisted = false
                )
            }
        }

        return null
    }
}
