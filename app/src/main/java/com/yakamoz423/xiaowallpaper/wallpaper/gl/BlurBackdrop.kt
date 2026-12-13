package com.yakamoz423.xiaowallpaper.wallpaper.gl

import android.opengl.GLES20
import com.yakamoz423.xiaowallpaper.data.settings.ScaleMode
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Fills the letterbox bars of [ScaleMode.FIT] with a heavily blurred, slightly dimmed cover-scaled
 * copy of the same content. The blur runs at 1/16 of the view size, so it is cheap enough to redo
 * for every video frame. All methods must be called on the GL thread.
 */
class BlurBackdrop {
    private val downsample = Pass(FRAGMENT_DOWNSAMPLE)
    private val blur = Pass(FRAGMENT_BLUR)
    private val composite = Pass(FRAGMENT_COMPOSITE)
    private val positions = QuadRenderer.floatBuffer(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    private val texCoords = QuadRenderer.floatBuffer(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)

    private var targetsFor = 0 to 0
    private var mid: RenderTarget? = null
    private var small = emptyList<RenderTarget>()

    /** Draws the backdrop for [layer] into the default framebuffer, which must be [viewW]×[viewH]. */
    fun draw(quad: QuadRenderer, layer: Layer, viewW: Int, viewH: Int, alpha: Float) {
        ensureTargets(viewW, viewH)
        val mid = mid ?: return
        GLES20.glDisable(GLES20.GL_BLEND)

        mid.bind()
        layer.draw(quad, mid.width, mid.height, ScaleMode.CROP, 1f)

        var src = small[0]
        var dst = small[1]
        src.bind()
        drawPass(downsample, mid.texture, 1f / mid.width, 1f / mid.height)
        // Widening each round approximates a much larger Gaussian for the same taps.
        for (spread in BLUR_SPREADS) {
            dst.bind()
            drawPass(blur, src.texture, spread / src.width, 0f)
            src = dst.also { dst = src }
            dst.bind()
            drawPass(blur, src.texture, 0f, spread / src.height)
            src = dst.also { dst = src }
        }

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, viewW, viewH)
        GLES20.glEnable(GLES20.GL_BLEND)
        drawPass(composite, src.texture, 0f, 0f, alpha)
    }

    fun release() {
        releaseTargets()
        listOf(downsample, blur, composite).forEach { GLES20.glDeleteProgram(it.id) }
    }

    private fun ensureTargets(viewW: Int, viewH: Int) {
        if (targetsFor == viewW to viewH && mid != null) return
        releaseTargets()
        val midScale = MID_SIZE / max(viewW, viewH).toFloat()
        val midW = (viewW * midScale).roundToInt().coerceAtLeast(4)
        val midH = (viewH * midScale).roundToInt().coerceAtLeast(4)
        mid = RenderTarget(midW, midH)
        small = List(2) { RenderTarget(midW / 4, midH / 4) }
        targetsFor = viewW to viewH
    }

    private fun releaseTargets() {
        mid?.release()
        small.forEach { it.release() }
        mid = null
        small = emptyList()
    }

    private fun drawPass(pass: Pass, texture: Int, texelX: Float, texelY: Float, alpha: Float = 1f) {
        GLES20.glUseProgram(pass.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(pass.uTex, 0)
        GLES20.glUniform2f(pass.uTexel, texelX, texelY)
        GLES20.glUniform1f(pass.uAlpha, alpha)
        GLES20.glEnableVertexAttribArray(pass.aPosition)
        GLES20.glVertexAttribPointer(pass.aPosition, 2, GLES20.GL_FLOAT, false, 0, positions)
        GLES20.glEnableVertexAttribArray(pass.aTexCoord)
        GLES20.glVertexAttribPointer(pass.aTexCoord, 2, GLES20.GL_FLOAT, false, 0, texCoords)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(pass.aPosition)
        GLES20.glDisableVertexAttribArray(pass.aTexCoord)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    private class Pass(fragment: String) {
        val id = QuadRenderer.buildProgram(VERTEX, fragment)
        val aPosition = GLES20.glGetAttribLocation(id, "aPosition")
        val aTexCoord = GLES20.glGetAttribLocation(id, "aTexCoord")
        val uTex = GLES20.glGetUniformLocation(id, "uTex")
        val uTexel = GLES20.glGetUniformLocation(id, "uTexel")
        val uAlpha = GLES20.glGetUniformLocation(id, "uAlpha")
    }

    private class RenderTarget(val width: Int, val height: Int) {
        val texture = QuadRenderer.createRenderTexture(width, height)
        private val framebuffer = IntArray(1).also {
            GLES20.glGenFramebuffers(1, it, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, it[0])
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0,
            )
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }[0]

        fun bind() {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer)
            GLES20.glViewport(0, 0, width, height)
        }

        fun release() {
            GLES20.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
            QuadRenderer.deleteTexture(texture)
        }
    }

    private companion object {
        /** Long side of the intermediate target; the blur itself runs at a quarter of that. */
        const val MID_SIZE = 640f
        val BLUR_SPREADS = floatArrayOf(1f, 2f, 3f)

        const val VERTEX = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = aTexCoord;
            }
        """

        /** 4×4 box filter from four bilinear taps, for an exact quarter-size reduction. */
        const val FRAGMENT_DOWNSAMPLE = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D uTex;
            uniform vec2 uTexel;
            void main() {
                vec4 c = texture2D(uTex, vTexCoord + vec2(-uTexel.x, -uTexel.y))
                       + texture2D(uTex, vTexCoord + vec2( uTexel.x, -uTexel.y))
                       + texture2D(uTex, vTexCoord + vec2(-uTexel.x,  uTexel.y))
                       + texture2D(uTex, vTexCoord + vec2( uTexel.x,  uTexel.y));
                gl_FragColor = c * 0.25;
            }
        """

        /** 9-tap Gaussian along [uTexel] using 5 linearly interpolated fetches. */
        const val FRAGMENT_BLUR = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D uTex;
            uniform vec2 uTexel;
            void main() {
                vec2 o1 = uTexel * 1.3846153846;
                vec2 o2 = uTexel * 3.2307692308;
                vec4 c = texture2D(uTex, vTexCoord) * 0.2270270270
                       + (texture2D(uTex, vTexCoord + o1) + texture2D(uTex, vTexCoord - o1)) * 0.3162162162
                       + (texture2D(uTex, vTexCoord + o2) + texture2D(uTex, vTexCoord - o2)) * 0.0702702703;
                gl_FragColor = c;
            }
        """

        /** Dims and slightly saturates the blur; dithering hides banding once it is upscaled. */
        const val FRAGMENT_COMPOSITE = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vTexCoord;
            uniform sampler2D uTex;
            uniform float uAlpha;
            void main() {
                vec3 c = texture2D(uTex, vTexCoord).rgb;
                float luma = dot(c, vec3(0.299, 0.587, 0.114));
                c = mix(vec3(luma), c, 1.15) * 0.72;
                float noise = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453);
                c += (noise - 0.5) / 255.0;
                gl_FragColor = vec4(c, uAlpha);
            }
        """
    }
}
