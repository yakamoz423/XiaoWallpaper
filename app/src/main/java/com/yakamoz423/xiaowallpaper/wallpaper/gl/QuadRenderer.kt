package com.yakamoz423.xiaowallpaper.wallpaper.gl

import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import com.yakamoz423.xiaowallpaper.data.settings.ScaleMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Draws a textured full-screen quad (2D or external OES) scaled to crop/fit, with alpha. */
class QuadRenderer {
    private val program2d = Program(FRAGMENT_2D)
    private val programOes = Program(FRAGMENT_OES)
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    private val positions = floatBuffer(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    /** Bitmaps are uploaded top row first, so flip V for GL's bottom-left origin. */
    private val texCoords2d = floatBuffer(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)
    /** SurfaceTexture's transform matrix already handles orientation. */
    private val texCoordsOes = floatBuffer(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)

    fun drawTexture2d(texture: Int, contentW: Int, contentH: Int, viewW: Int, viewH: Int, mode: ScaleMode, alpha: Float) {
        draw(program2d, GLES20.GL_TEXTURE_2D, texture, identity, texCoords2d, contentW, contentH, viewW, viewH, mode, alpha)
    }

    fun drawOes(texture: Int, texMatrix: FloatArray, contentW: Int, contentH: Int, viewW: Int, viewH: Int, mode: ScaleMode, alpha: Float) {
        draw(programOes, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture, texMatrix, texCoordsOes, contentW, contentH, viewW, viewH, mode, alpha)
    }

    fun release() {
        program2d.release()
        programOes.release()
    }

    private fun draw(
        program: Program, target: Int, texture: Int, texMatrix: FloatArray, texCoords: FloatBuffer,
        contentW: Int, contentH: Int, viewW: Int, viewH: Int, mode: ScaleMode, alpha: Float,
    ) {
        if (contentW <= 0 || contentH <= 0 || viewW <= 0 || viewH <= 0) return
        val contentAspect = contentW.toFloat() / contentH
        val viewAspect = viewW.toFloat() / viewH
        val wider = contentAspect > viewAspect
        val (sx, sy) = when (mode) {
            ScaleMode.CROP -> if (wider) contentAspect / viewAspect to 1f else 1f to viewAspect / contentAspect
            ScaleMode.FIT -> if (wider) 1f to viewAspect / contentAspect else contentAspect / viewAspect to 1f
        }

        GLES20.glUseProgram(program.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(target, texture)
        GLES20.glUniform1i(program.uTex, 0)
        GLES20.glUniform1f(program.uAlpha, alpha)
        GLES20.glUniform2f(program.uScale, sx, sy)
        GLES20.glUniformMatrix4fv(program.uTexMatrix, 1, false, texMatrix, 0)
        GLES20.glEnableVertexAttribArray(program.aPosition)
        GLES20.glVertexAttribPointer(program.aPosition, 2, GLES20.GL_FLOAT, false, 0, positions)
        GLES20.glEnableVertexAttribArray(program.aTexCoord)
        GLES20.glVertexAttribPointer(program.aTexCoord, 2, GLES20.GL_FLOAT, false, 0, texCoords)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(program.aPosition)
        GLES20.glDisableVertexAttribArray(program.aTexCoord)
        GLES20.glBindTexture(target, 0)
    }

    private class Program(fragment: String) {
        val id: Int = buildProgram(VERTEX, fragment)
        val aPosition = GLES20.glGetAttribLocation(id, "aPosition")
        val aTexCoord = GLES20.glGetAttribLocation(id, "aTexCoord")
        val uTexMatrix = GLES20.glGetUniformLocation(id, "uTexMatrix")
        val uScale = GLES20.glGetUniformLocation(id, "uScale")
        val uAlpha = GLES20.glGetUniformLocation(id, "uAlpha")
        val uTex = GLES20.glGetUniformLocation(id, "uTex")

        fun release() = GLES20.glDeleteProgram(id)
    }

    companion object {
        fun createTexture2d(bitmap: Bitmap): Int {
            val tex = genTexture(GLES20.GL_TEXTURE_2D)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            return tex
        }

        fun createTextureOes(): Int = genTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES).also {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
        }

        /** An empty RGBA texture to render into. */
        fun createRenderTexture(width: Int, height: Int): Int = genTexture(GLES20.GL_TEXTURE_2D).also {
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
            )
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }

        fun deleteTexture(texture: Int) = GLES20.glDeleteTextures(1, intArrayOf(texture), 0)

        fun buildProgram(vertex: String, fragment: String): Int =
            link(compile(GLES20.GL_VERTEX_SHADER, vertex), compile(GLES20.GL_FRAGMENT_SHADER, fragment))

        fun maxTextureSize(): Int {
            val value = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, value, 0)
            return value[0].takeIf { it > 0 } ?: 4096
        }

        private fun genTexture(target: Int): Int {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            GLES20.glBindTexture(target, ids[0])
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            return ids[0]
        }

        private fun compile(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            check(status[0] != 0) { "Shader compile failed: ${GLES20.glGetShaderInfoLog(shader)}" }
            return shader
        }

        private fun link(vertex: Int, fragment: Int): Int {
            val program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, vertex)
            GLES20.glAttachShader(program, fragment)
            GLES20.glLinkProgram(program)
            val status = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
            check(status[0] != 0) { "Program link failed: ${GLES20.glGetProgramInfoLog(program)}" }
            GLES20.glDeleteShader(vertex)
            GLES20.glDeleteShader(fragment)
            return program
        }

        fun floatBuffer(vararg values: Float): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(values)
                position(0)
            }

        private const val VERTEX = """
            uniform mat4 uTexMatrix;
            uniform vec2 uScale;
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = vec4(aPosition.xy * uScale, 0.0, 1.0);
                vTexCoord = (uTexMatrix * aTexCoord).xy;
            }
        """

        private const val FRAGMENT_2D = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D uTex;
            uniform float uAlpha;
            void main() {
                vec4 c = texture2D(uTex, vTexCoord);
                gl_FragColor = vec4(c.rgb, uAlpha);
            }
        """

        private const val FRAGMENT_OES = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES uTex;
            uniform float uAlpha;
            void main() {
                vec4 c = texture2D(uTex, vTexCoord);
                gl_FragColor = vec4(c.rgb, uAlpha);
            }
        """
    }
}
