package com.kkmc.skin3d.render

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Minimal column-major 4x4 matrix maths (OpenGL convention). */
object Mat4 {
    fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (c in 0..3) {
            for (row in 0..3) {
                r[c * 4 + row] =
                    a[0 * 4 + row] * b[c * 4 + 0] + a[1 * 4 + row] * b[c * 4 + 1] +
                    a[2 * 4 + row] * b[c * 4 + 2] + a[3 * 4 + row] * b[c * 4 + 3]
            }
        }
        return r
    }

    fun translation(x: Float, y: Float, z: Float): FloatArray {
        val m = identity()
        m[12] = x; m[13] = y; m[14] = z
        return m
    }

    fun scaling(x: Float, y: Float, z: Float): FloatArray {
        val m = identity()
        m[0] = x; m[5] = y; m[10] = z
        return m
    }

    fun rotateX(a: Float): FloatArray {
        val c = cos(a); val s = sin(a)
        val m = identity()
        m[5] = c; m[6] = s; m[9] = -s; m[10] = c
        return m
    }

    fun rotateY(a: Float): FloatArray {
        val c = cos(a); val s = sin(a)
        val m = identity()
        m[0] = c; m[2] = -s; m[8] = s; m[10] = c
        return m
    }

    fun rotateZ(a: Float): FloatArray {
        val c = cos(a); val s = sin(a)
        val m = identity()
        m[0] = c; m[1] = s; m[4] = -s; m[5] = c
        return m
    }

    /** Joint matrix used by both the solver and the renderer: Rx(pitch) * Rz(roll) * Ry(yaw). */
    fun joint(pitch: Float, yaw: Float, roll: Float): FloatArray =
        multiply(rotateX(pitch), multiply(rotateZ(roll), rotateY(yaw)))

    fun perspective(fovYDeg: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = 1f / tan(Math.toRadians(fovYDeg.toDouble() / 2.0)).toFloat()
        val m = FloatArray(16)
        m[0] = f / aspect
        m[5] = f
        m[10] = (far + near) / (near - far)
        m[11] = -1f
        m[14] = 2f * far * near / (near - far)
        return m
    }

    fun lookAt(eye: FloatArray, center: FloatArray, up: FloatArray): FloatArray {
        val fx = center[0] - eye[0]; val fy = center[1] - eye[1]; val fz = center[2] - eye[2]
        var fl = kotlin.math.sqrt(fx * fx + fy * fy + fz * fz)
        if (fl == 0f) fl = 1f
        val f = floatArrayOf(fx / fl, fy / fl, fz / fl)
        // s = f x up
        var sx = f[1] * up[2] - f[2] * up[1]
        var sy = f[2] * up[0] - f[0] * up[2]
        var sz = f[0] * up[1] - f[1] * up[0]
        var sl = kotlin.math.sqrt(sx * sx + sy * sy + sz * sz)
        if (sl == 0f) sl = 1f
        sx /= sl; sy /= sl; sz /= sl
        // u = s x f
        val ux = sy * f[2] - sz * f[1]
        val uy = sz * f[0] - sx * f[2]
        val uz = sx * f[1] - sy * f[0]
        val m = identity()
        m[0] = sx; m[4] = sy; m[8] = sz
        m[1] = ux; m[5] = uy; m[9] = uz
        m[2] = -f[0]; m[6] = -f[1]; m[10] = -f[2]
        m[12] = -(sx * eye[0] + sy * eye[1] + sz * eye[2])
        m[13] = -(ux * eye[0] + uy * eye[1] + uz * eye[2])
        m[14] = f[0] * eye[0] + f[1] * eye[1] + f[2] * eye[2]
        return m
    }

    fun transformPoint(m: FloatArray, x: Float, y: Float, z: Float): FloatArray {
        val w = m[3] * x + m[7] * y + m[11] * z + m[15]
        val iw = if (w != 0f) 1f / w else 1f
        return floatArrayOf(
            (m[0] * x + m[4] * y + m[8] * z + m[12]) * iw,
            (m[1] * x + m[5] * y + m[9] * z + m[13]) * iw,
            (m[2] * x + m[6] * y + m[10] * z + m[14]) * iw,
        )
    }
}
