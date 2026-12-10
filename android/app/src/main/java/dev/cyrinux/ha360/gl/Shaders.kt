package dev.cyrinux.ha360.gl

import android.opengl.GLES20

/** Equirectangular viewer: a full-screen quad that ray-casts into the 360° frame. */
internal object Shaders {
    const val VERT = """
attribute vec2 p;
varying vec2 v;
void main() { v = p; gl_Position = vec4(p, 0.0, 1.0); }
"""

    // Texture coordinates follow the GL convention (t = 0 at the bottom of the
    // picture); the SurfaceTexture matrix [st] maps them into the decoder buffer.
    const val FRAG = """
#extension GL_OES_EGL_image_external : require
precision highp float;
varying vec2 v;
uniform samplerExternalOES tex;
uniform mat4 st;
uniform mat3 level; // world -> camera (gravity leveling)
uniform float yaw, pitch, fov, aspect, flatMode;
// Orbit camera (see Projection): eye [dist] radii behind the view direction,
// sampling the near (nearHit = 1) or far ray/sphere intersection.
uniform float dist, nearHit;
const float PI = 3.14159265;
const vec4 BG = vec4(0.04, 0.05, 0.07, 1.0);
vec4 px(vec2 uv) { return texture2D(tex, (st * vec4(uv, 0.0, 1.0)).xy); }
vec3 orient(vec3 p) {
  float cp = cos(pitch), sp = sin(pitch);
  p = vec3(p.x, p.y * cp + p.z * sp, -p.y * sp + p.z * cp);
  float cy = cos(yaw), sy = sin(yaw);
  return vec3(p.x * cy - p.z * sy, p.y, p.x * sy + p.z * cy);
}
void main() {
  vec3 d;
  if (flatMode > 0.5) {
    // Leveled equirectangular output: screen x -> longitude, y -> latitude.
    float lo = v.x * PI, la = v.y * PI * 0.5;
    d = vec3(cos(la) * sin(lo), sin(la), -cos(la) * cos(lo));
  } else {
    float t = tan(fov * 0.5);
    d = orient(normalize(vec3(v.x * t * aspect, v.y * t, -1.0)));
    if (dist > 0.0) {
      // |o + s d| = 1 on the unit sphere, d normalized.
      vec3 o = orient(vec3(0.0, 0.0, dist));
      float b = dot(o, d);
      float disc = b * b - dot(o, o) + 1.0;
      if (disc < 0.0) { gl_FragColor = BG; return; }
      float s = nearHit > 0.5 ? -b - sqrt(disc) : -b + sqrt(disc);
      if (s <= 0.0) { gl_FragColor = BG; return; }
      d = o + s * d;
    }
  }
  d = level * d;
  float lon = atan(d.x, -d.z);
  float lat = asin(clamp(d.y, -1.0, 1.0));
  gl_FragColor = px(vec2(lon / (2.0 * PI) + 0.5, 0.5 + lat / PI));
}
"""

    fun program(): Int {
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, compile(GLES20.GL_VERTEX_SHADER, VERT))
        GLES20.glAttachShader(prog, compile(GLES20.GL_FRAGMENT_SHADER, FRAG))
        GLES20.glLinkProgram(prog)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "shader link failed: ${GLES20.glGetProgramInfoLog(prog)}" }
        return prog
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "shader compile failed: ${GLES20.glGetShaderInfoLog(s)}" }
        return s
    }
}
