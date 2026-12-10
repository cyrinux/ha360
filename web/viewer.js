// WebGL viewer for equirectangular frames: drag to look around, pinch/wheel to zoom.

const VERT = `
attribute vec2 p;
varying vec2 v;
void main() { v = p; gl_Position = vec4(p, 0.0, 1.0); }`;

// Same model as the stock Huawei player: a camera orbiting `dist` sphere radii
// from the centre. 0 = inside view, 1 = stereographic little planet, >1 = crystal ball.
export const PROJECTIONS = [
  { name: '360°', dist: 0, fov: 1.6, pitch: 0, nearHit: false, flat: false },
  { name: 'Planet', dist: 1, fov: 2.0, pitch: 1.5, nearHit: false, flat: false },
  { name: 'Ball', dist: 2.6, fov: 0.9, pitch: 0, nearHit: true, flat: false },
  { name: 'Flat', dist: 0, fov: 1.6, pitch: 0, nearHit: false, flat: true },
];

const FRAG = `
precision highp float;
varying vec2 v;
uniform sampler2D tex;
uniform float yaw, pitch, fov, aspect, flatMode, dist, nearHit;
const float PI = 3.14159265;
const vec4 BG = vec4(0.04, 0.05, 0.07, 1.0);
vec3 orient(vec3 p) {
  float cp = cos(pitch), sp = sin(pitch);
  p = vec3(p.x, p.y * cp + p.z * sp, -p.y * sp + p.z * cp);
  float cy = cos(yaw), sy = sin(yaw);
  return vec3(p.x * cy - p.z * sy, p.y, p.x * sy + p.z * cy);
}
void main() {
  if (flatMode > 0.5) {
    gl_FragColor = texture2D(tex, vec2(v.x * 0.5 + 0.5, 0.5 - v.y * 0.5));
    return;
  }
  float t = tan(fov * 0.5);
  vec3 d = orient(normalize(vec3(v.x * t * aspect, v.y * t, -1.0)));
  if (dist > 0.0) {
    // Orbit camera: eye dist radii behind the view, hit the unit sphere.
    vec3 o = orient(vec3(0.0, 0.0, dist));
    float b = dot(o, d);
    float disc = b * b - dot(o, o) + 1.0;
    if (disc < 0.0) { gl_FragColor = BG; return; }
    float s = nearHit > 0.5 ? -b - sqrt(disc) : -b + sqrt(disc);
    if (s <= 0.0) { gl_FragColor = BG; return; }
    d = o + s * d;
  }
  float lon = atan(d.x, -d.z);
  float lat = asin(clamp(d.y, -1.0, 1.0));
  gl_FragColor = texture2D(tex, vec2(lon / (2.0 * PI) + 0.5, 0.5 - lat / PI));
}`;

function compile(gl, type, src) {
  const s = gl.createShader(type);
  gl.shaderSource(s, src);
  gl.compileShader(s);
  if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) {
    throw new Error(gl.getShaderInfoLog(s) || 'shader compile failed');
  }
  return s;
}

export class Viewer {
  constructor(canvas) {
    this.canvas = canvas;
    const gl = canvas.getContext('webgl', { preserveDrawingBuffer: false });
    if (!gl) throw new Error('WebGL unavailable');
    this.gl = gl;
    const prog = gl.createProgram();
    gl.attachShader(prog, compile(gl, gl.VERTEX_SHADER, VERT));
    gl.attachShader(prog, compile(gl, gl.FRAGMENT_SHADER, FRAG));
    gl.linkProgram(prog);
    gl.useProgram(prog);
    this.u = Object.fromEntries(
      ['yaw', 'pitch', 'fov', 'aspect', 'flatMode', 'dist', 'nearHit'].map((n) => [n, gl.getUniformLocation(prog, n)]),
    );
    const buf = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, buf);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    const loc = gl.getAttribLocation(prog, 'p');
    gl.enableVertexAttribArray(loc);
    gl.vertexAttribPointer(loc, 2, gl.FLOAT, false, 0, 0);
    this.tex = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, this.tex);
    for (const [k, val] of [
      [gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR],
      [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE],
    ]) gl.texParameteri(gl.TEXTURE_2D, k, val);
    this.view = { yaw: 0, pitch: 0, fov: 1.6, proj: PROJECTIONS[0] };
    this.hasFrame = false;
    this.bindInput();
  }

  /** Cycle the projection; returns the new one. */
  nextProjection() {
    const proj = PROJECTIONS[(PROJECTIONS.indexOf(this.view.proj) + 1) % PROJECTIONS.length];
    this.view = { ...this.view, proj, fov: proj.fov, pitch: proj.pitch };
    this.draw();
    return proj;
  }

  upload(source) {
    const gl = this.gl;
    gl.bindTexture(gl.TEXTURE_2D, this.tex);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, gl.RGB, gl.UNSIGNED_BYTE, source);
    this.hasFrame = true;
    this.draw();
  }

  draw() {
    const { gl, canvas, view } = this;
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const w = Math.round(canvas.clientWidth * dpr);
    const h = Math.round(canvas.clientHeight * dpr);
    if (canvas.width !== w || canvas.height !== h) {
      canvas.width = w;
      canvas.height = h;
    }
    gl.viewport(0, 0, w, h);
    gl.uniform1f(this.u.yaw, view.yaw);
    gl.uniform1f(this.u.pitch, view.pitch);
    gl.uniform1f(this.u.fov, view.fov);
    gl.uniform1f(this.u.aspect, w / h);
    gl.uniform1f(this.u.flatMode, view.proj.flat ? 1 : 0);
    gl.uniform1f(this.u.dist, view.proj.dist);
    gl.uniform1f(this.u.nearHit, view.proj.nearHit ? 1 : 0);
    if (this.hasFrame) gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
  }

  bindInput() {
    const c = this.canvas;
    const pts = new Map();
    let pinch = null;
    c.addEventListener('pointerdown', (e) => {
      c.setPointerCapture(e.pointerId);
      pts.set(e.pointerId, { x: e.clientX, y: e.clientY });
    });
    const end = (e) => {
      pts.delete(e.pointerId);
      pinch = null;
    };
    c.addEventListener('pointerup', end);
    c.addEventListener('pointercancel', end);
    c.addEventListener('pointermove', (e) => {
      const prev = pts.get(e.pointerId);
      if (!prev) return;
      pts.set(e.pointerId, { x: e.clientX, y: e.clientY });
      if (pts.size === 2) {
        const [a, b] = [...pts.values()];
        const dist = Math.hypot(a.x - b.x, a.y - b.y);
        if (pinch) this.zoom(pinch / dist);
        pinch = dist;
        return;
      }
      const k = this.view.fov / c.clientHeight;
      const pitch = Math.max(-1.5, Math.min(1.5, this.view.pitch + (e.clientY - prev.y) * k));
      this.view = { ...this.view, yaw: this.view.yaw - (e.clientX - prev.x) * k, pitch };
      this.draw();
    });
    c.addEventListener('wheel', (e) => {
      e.preventDefault();
      this.zoom(Math.exp(e.deltaY * 0.001));
    }, { passive: false });
    window.addEventListener('resize', () => this.draw());
  }

  zoom(factor) {
    this.view = { ...this.view, fov: Math.max(0.4, Math.min(2.6, this.view.fov * factor)) };
    this.draw();
  }
}
