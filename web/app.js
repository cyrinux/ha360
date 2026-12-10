import { HaCam, LIVE_RES, isKeyFrame } from './cam.js';
import { Viewer } from './viewer.js';
import { equirectJpeg, stamp, download } from './media.js';

const $ = (id) => document.getElementById(id);
const ui = {
  connect: $('connect'), gate: $('gate'), gateMsg: $('gate-msg'), status: $('status'),
  shot: $('shot'), rec: $('rec'), res: $('res'), mode: $('mode'), power: $('power'),
  toast: $('toast'), canvas: $('view'),
};

const viewer = new Viewer(ui.canvas);
let state = { cam: null, live: false, gen: 0, decoder: null, lastFrame: null, res: 1920, rec: null };
let fps = { n: 0, t: performance.now(), value: 0 };

function toast(msg, ms = 2500) {
  ui.toast.textContent = msg;
  ui.toast.hidden = false;
  clearTimeout(toast.t);
  toast.t = setTimeout(() => { ui.toast.hidden = true; }, ms);
}

function setStatus(text) {
  ui.status.textContent = text;
}

function codecFromSps(au) {
  for (let i = 0; i + 7 < au.length; i++) {
    if (au[i] === 0 && au[i + 1] === 0 && au[i + 2] === 1 && (au[i + 3] & 0x1f) === 7) {
      const hex = (b) => b.toString(16).padStart(2, '0');
      return `avc1.${hex(au[i + 4])}${hex(au[i + 5])}${hex(au[i + 6])}`;
    }
  }
  return 'avc1.640028';
}

function newDecoder() {
  const dec = new VideoDecoder({
    output: (frame) => {
      viewer.upload(frame);
      if (state.rec) state.rec.draw(frame);
      state.lastFrame?.close();
      state.lastFrame = frame;
      fps.n += 1;
    },
    error: (e) => toast(`decoder: ${e.message}`),
  });
  return { dec, configured: false, ts: 0 };
}

function decode(au) {
  const d = state.decoder;
  const key = isKeyFrame(au);
  if (!d.configured) {
    if (!key) return;
    d.dec.configure({ codec: codecFromSps(au), optimizeForLatency: true });
    d.configured = true;
  }
  if (d.dec.decodeQueueSize > 4 && !key) return; // drop rather than lag
  d.dec.decode(new EncodedVideoChunk({ type: key ? 'key' : 'delta', timestamp: d.ts, data: au }));
  d.ts += 40000;
}

async function liveLoop(gen) {
  while (state.live && state.gen === gen) {
    try {
      const f = await state.cam.frame();
      if (!f) {
        await new Promise((r) => setTimeout(r, 8));
        continue;
      }
      if (state.gen !== gen) break;
      decode(f.data);
      const now = performance.now();
      if (now - fps.t > 1000) {
        fps = { n: 0, t: now, value: Math.round((fps.n * 1000) / (now - fps.t)) };
        setStatus(`${state.info.model} · ${state.res}p · ${fps.value} fps${f.thermal ? ' · warm' : ''}`);
      }
    } catch (e) {
      if (state.live && state.gen === gen) {
        state = { ...state, live: false };
        showGate(`Lost the camera: ${e.message}`);
      }
    }
  }
}

async function startLive(res) {
  if (state.decoder && state.decoder.dec.state !== 'closed') state.decoder.dec.close();
  const gen = state.gen + 1;
  state = { ...state, res, gen, decoder: newDecoder(), live: true };
  await state.cam.clearPictureBuffer();
  await state.cam.liveStart(LIVE_RES[res]);
  liveLoop(gen);
}

async function stopLive() {
  state = { ...state, live: false };
  await state.cam.liveStop();
}

function showGate(msg) {
  ui.gateMsg.textContent = msg;
  ui.gate.hidden = false;
  document.body.classList.remove('connected');
}

let connecting = false;

async function connect(cam) {
  if (connecting) return;
  connecting = true;
  ui.connect.disabled = true;
  ui.gateMsg.textContent = 'Waking the camera…';
  try {
    cam.onLog = (m) => console.warn(m);
    await cam.connect((step) => { ui.gateMsg.textContent = `Waking the camera: ${step}…`; });
    ui.gateMsg.textContent = 'Reading camera info…';
    const info = await cam.info();
    ui.gateMsg.textContent = 'Starting live view…';
    state = { ...state, cam, info };
    ui.gate.hidden = true;
    document.body.classList.add('connected');
    setStatus(`${info.model} · firmware ${info.firmware}`);
    await startLive(state.res);
  } catch (e) {
    console.error(e);
    showGate(`Could not start the camera: ${e.message}. Unplug it, plug it back in and retry.`);
  } finally {
    connecting = false;
    ui.connect.disabled = false;
  }
}

ui.connect.addEventListener('click', async () => {
  try {
    await connect(await HaCam.request());
  } catch (e) {
    if (e.name !== 'NotFoundError') showGate(e.message);
  }
});

ui.shot.addEventListener('click', async () => {
  if (!state.lastFrame) return;
  const blob = await equirectJpeg(state.lastFrame);
  download(blob, `HA360_${stamp()}.jpg`);
  ui.shot.classList.add('flash');
  setTimeout(() => ui.shot.classList.remove('flash'), 200);
});

ui.rec.addEventListener('click', () => {
  if (state.rec) {
    state.rec.stop();
    state = { ...state, rec: null };
    ui.rec.classList.remove('on');
    return;
  }
  if (!state.lastFrame) return;
  state = { ...state, rec: startRecording(state.lastFrame.displayWidth, state.lastFrame.displayHeight) };
  ui.rec.classList.add('on');
});

function startRecording(w, h) {
  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext('2d');
  const stream = canvas.captureStream(25);
  const type = ['video/mp4;codecs=avc1', 'video/webm;codecs=vp9', 'video/webm']
    .find((t) => MediaRecorder.isTypeSupported(t));
  const rec = new MediaRecorder(stream, { mimeType: type, videoBitsPerSecond: w >= 3840 ? 40e6 : 16e6 });
  const chunks = [];
  rec.ondataavailable = (e) => chunks.push(e.data);
  rec.onstop = () => {
    const ext = type.startsWith('video/mp4') ? 'mp4' : 'webm';
    download(new Blob(chunks, { type }), `HA360_${stamp()}.${ext}`);
  };
  rec.start(1000);
  return { draw: (frame) => ctx.drawImage(frame, 0, 0, w, h), stop: () => rec.stop() };
}

ui.res.addEventListener('change', async () => {
  if (!state.cam) return;
  const res = Number(ui.res.value);
  await stopLive();
  await startLive(res);
});

ui.mode.addEventListener('click', () => {
  ui.mode.textContent = viewer.nextProjection().name;
});

ui.power.addEventListener('click', async () => {
  if (!state.cam) return;
  await stopLive().catch(() => {});
  await state.cam.powerOff().catch(() => {});
  await state.cam.disconnect();
  state = { ...state, cam: null };
  showGate('Camera powered off.');
});

window.addEventListener('pagehide', () => {
  if (state.cam) {
    state = { ...state, live: false };
    state.cam.liveStop().finally(() => state.cam.disconnect());
  }
});

navigator.usb?.addEventListener('disconnect', () => {
  state = { ...state, live: false, cam: null };
  showGate('Camera unplugged.');
});

if (!('usb' in navigator) || !('VideoDecoder' in window)) {
  ui.connect.disabled = true;
  showGate('This browser lacks WebUSB or WebCodecs. Use Chrome (Android or desktop).');
} else {
  HaCam.paired().then((cam) => cam && connect(cam));
}
