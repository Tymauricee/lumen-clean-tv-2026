package app.lumen.launcher

import android.content.res.AssetManager
import android.opengl.GLES20

/**
 * Shader sources live in assets/shaders and are shared with the browser
 * preview, so both run exactly the same code. Every fragment shader gets the
 * precision header and common.glsl prepended.
 */
object ShaderSource {
    private const val HEADER =
        "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n"

    fun vertex(assets: AssetManager, name: String) = read(assets, name)

    fun fragment(assets: AssetManager, name: String) =
        HEADER + read(assets, "common.glsl") + "\n" + read(assets, name)

    private fun read(assets: AssetManager, name: String) =
        assets.open("shaders/$name").bufferedReader().use { it.readText() }
}

class GlProgram(vs: String, fs: String, private val label: String) {
    val id: Int = GLES20.glCreateProgram()
    private val locations = HashMap<String, Int>()

    init {
        val v = compile(GLES20.GL_VERTEX_SHADER, vs)
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
        GLES20.glAttachShader(id, v)
        GLES20.glAttachShader(id, f)
        GLES20.glBindAttribLocation(id, 0, "aPos")
        GLES20.glBindAttribLocation(id, 1, "aId")
        GLES20.glLinkProgram(id)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "$label link: " + GLES20.glGetProgramInfoLog(id) }
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)
    }

    fun use() = GLES20.glUseProgram(id)

    private fun u(name: String): Int = locations.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }

    fun f1(n: String, a: Float) = GLES20.glUniform1f(u(n), a)
    fun f2(n: String, a: Float, b: Float) = GLES20.glUniform2f(u(n), a, b)
    fun f3(n: String, a: Float, b: Float, c: Float) = GLES20.glUniform3f(u(n), a, b, c)
    fun f4(n: String, a: Float, b: Float, c: Float, d: Float) = GLES20.glUniform4f(u(n), a, b, c, d)
    fun i1(n: String, a: Int) = GLES20.glUniform1i(u(n), a)

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "$label compile: " + GLES20.glGetShaderInfoLog(s) }
        return s
    }
}
