package org.allpick.arruler.ar

import android.opengl.GLES20
import android.opengl.Matrix
import com.google.ar.core.Plane
import com.google.ar.core.TrackingState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Renders subtle translucent cyan/emerald detected ARCore planes (floors & walls)
 * with a clean procedural grid shader so users immediately see locked surfaces.
 */
class ArPlaneRenderer {
    private var program = 0
    private var posAttrib = 0
    private var mvpUniform = 0
    private var colorUniform = 0
    private var gridColorUniform = 0

    private val modelMatrix = FloatArray(16)
    private val mvMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    fun createOnGlThread() {
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vShader)
        GLES20.glAttachShader(program, fShader)
        GLES20.glLinkProgram(program)

        posAttrib = GLES20.glGetAttribLocation(program, "a_Position")
        mvpUniform = GLES20.glGetUniformLocation(program, "u_Mvp")
        colorUniform = GLES20.glGetUniformLocation(program, "u_FillColor")
        gridColorUniform = GLES20.glGetUniformLocation(program, "u_GridColor")
    }

    fun drawPlanes(
        planes: Collection<Plane>,
        viewMatrix: FloatArray,
        projMatrix: FloatArray
    ) {
        if (planes.isEmpty()) return

        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        GLES20.glUseProgram(program)

        for (plane in planes) {
            if (plane.trackingState != TrackingState.TRACKING || plane.subsumedBy != null) continue
            val polygon = plane.polygon ?: continue
            val numVerts = polygon.limit() / 2
            if (numVerts < 3) continue

            // Build triangle fan: center (0,0,0) + boundary vertices + closing vertex
            val totalVerts = numVerts + 2
            val fb: FloatBuffer = ByteBuffer
                .allocateDirect(totalVerts * 3 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            fb.put(0f); fb.put(0f); fb.put(0f)
            polygon.rewind()
            for (i in 0 until numVerts) {
                val x = polygon.get()
                val z = polygon.get()
                fb.put(x); fb.put(0f); fb.put(z)
            }
            polygon.rewind()
            fb.put(polygon.get()); fb.put(0f); fb.put(polygon.get())
            fb.position(0)

            plane.centerPose.toMatrix(modelMatrix, 0)
            Matrix.multiplyMM(mvMatrix, 0, viewMatrix, 0, modelMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, mvMatrix, 0)

            GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
            if (plane.type == Plane.Type.VERTICAL) {
                // Soft sky-indigo tint for walls
                GLES20.glUniform4f(colorUniform, 0.22f, 0.74f, 0.97f, 0.10f)
                GLES20.glUniform4f(gridColorUniform, 0.45f, 0.85f, 1.00f, 0.30f)
            } else {
                // Soft emerald-cyan tint for floors & tables
                GLES20.glUniform4f(colorUniform, 0.06f, 0.73f, 0.51f, 0.11f)
                GLES20.glUniform4f(gridColorUniform, 0.20f, 0.88f, 0.65f, 0.34f)
            }

            GLES20.glEnableVertexAttribArray(posAttrib)
            GLES20.glVertexAttribPointer(posAttrib, 3, GLES20.GL_FLOAT, false, 0, fb)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_FAN, 0, totalVerts)
            GLES20.glDisableVertexAttribArray(posAttrib)
        }

        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 u_Mvp;
            attribute vec3 a_Position;
            varying vec2 v_LocalXZ;
            void main() {
                v_LocalXZ = a_Position.xz;
                gl_Position = u_Mvp * vec4(a_Position, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            varying vec2 v_LocalXZ;
            uniform vec4 u_FillColor;
            uniform vec4 u_GridColor;
            void main() {
                vec2 grid = abs(fract(v_LocalXZ * 5.0 - 0.5) - 0.5);
                float line = min(grid.x, grid.y);
                float mask = 1.0 - smoothstep(0.0, 0.045, line);
                gl_FragColor = mix(u_FillColor, u_GridColor, mask);
            }
        """
    }
}
