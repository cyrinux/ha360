// WebUSB driver for the Huawei EnVizion 360 camera (CV60, USB 12d1:109b "HA CAM").
// Vendor SCSI commands (0x7a read / 0x7b write) over USB Bulk-Only Transport.

export const USB_FILTER = { vendorId: 0x12d1, productId: 0x109b };
export const LIVE_RES = { 1280: 10, 1920: 9, 3840: 11 };

const EP_OUT = 3;
const EP_IN = 2;
const READ_LEN = 65536;
const CHUNK = 16384;
const KEEPALIVE_MS = 500;

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// WebUSB transfers never time out on their own; race them against a timer.
function withTimeout(promise, ms, what) {
  let t;
  const timer = new Promise((_, reject) => {
    t = setTimeout(() => reject(new CameraError(`${what} timed out`)), ms);
  });
  return Promise.race([promise, timer]).finally(() => clearTimeout(t));
}

function cdb(b0, b1, b2, extra = {}) {
  const c = new Uint8Array(16);
  c[0] = b0;
  c[1] = b1;
  c[2] = b2 & 0xff;
  for (const [i, v] of Object.entries(extra)) c[Number(i)] = v & 0xff;
  return c;
}

function cbw(tag, length, flags, cmd) {
  const b = new Uint8Array(31);
  const v = new DataView(b.buffer);
  v.setUint32(0, 0x55534243, false); // "USBC"
  v.setUint32(4, tag, false);
  v.setUint32(8, length, true);
  b[12] = flags;
  b[13] = 0;
  b[14] = 16;
  b.set(cmd, 15);
  return b;
}

function endsWithCsw(buf, tag) {
  if (buf.length < 13) return false;
  const o = buf.length - 13;
  const v = new DataView(buf.buffer, buf.byteOffset + o, 13);
  return v.getUint32(0, false) === 0x55534253 && v.getUint32(4, false) === tag;
}

export class CameraError extends Error {}

export class HaCam {
  constructor(device) {
    this.dev = device;
    this.queue = Promise.resolve();
    this.keepalive = null;
    this.onLog = () => {};
  }

  static async request() {
    const dev = await navigator.usb.requestDevice({ filters: [USB_FILTER] });
    return new HaCam(dev);
  }

  static async paired() {
    const devs = await navigator.usb.getDevices();
    const dev = devs.find(
      (d) => d.vendorId === USB_FILTER.vendorId && d.productId === USB_FILTER.productId,
    );
    return dev ? new HaCam(dev) : null;
  }

  // Serialise every USB exchange: the camera handles one command at a time.
  exclusive(fn) {
    const run = this.queue.then(fn, fn);
    this.queue = run.catch(() => {});
    return run;
  }

  async readCmd(cmd, timeoutMs = 3000) {
    return this.exclusive(async () => {
      const tag = (Math.random() * 0xffffffff) >>> 0;
      const name = `cmd ${[...cmd.slice(0, 3)].map((b) => b.toString(16).padStart(2, '0')).join(' ')}`;
      await withTimeout(this.dev.transferOut(EP_OUT, cbw(tag, READ_LEN, 0x80, cmd)), timeoutMs, `${name} send`);
      const parts = [];
      let total = 0;
      const deadline = Date.now() + timeoutMs;
      for (;;) {
        if (Date.now() > deadline) throw new CameraError('USB read timeout');
        const res = await withTimeout(this.dev.transferIn(EP_IN, CHUNK), timeoutMs, `${name} reply`);
        if (res.status !== 'ok') throw new CameraError(`USB transfer ${res.status}`);
        const chunk = new Uint8Array(res.data.buffer, res.data.byteOffset, res.data.byteLength);
        if (chunk.length === 0) throw new CameraError('empty USB read');
        if (endsWithCsw(chunk, tag)) {
          parts.push(chunk.subarray(0, chunk.length - 13));
          total += chunk.length - 13;
          break;
        }
        parts.push(chunk.slice());
        total += chunk.length;
        if (total > READ_LEN) throw new CameraError('USB data overrun');
      }
      const out = new Uint8Array(total);
      let off = 0;
      for (const p of parts) {
        out.set(p, off);
        off += p.length;
      }
      return out;
    });
  }

  async connect(onStep = () => {}) {
    onStep('opening USB device');
    if (!this.dev.opened) await withTimeout(this.dev.open(), 5000, 'USB open');
    if (this.dev.configuration === null) await this.dev.selectConfiguration(1);
    onStep('claiming interface');
    await withTimeout(this.dev.claimInterface(0), 5000, 'claim interface');
    onStep('resetting transport');
    try {
      await withTimeout(this.dev.controlTransferOut({
        requestType: 'class', recipient: 'interface', request: 0xff, value: 0, index: 0,
      }), 2000, 'transport reset');
    } catch (e) {
      this.onLog(`reset ignored: ${e.message}`);
    }
    onStep('opening camera session');
    await this.openCommunication();
    this.keepalive = setInterval(() => {
      this.readCmd(new Uint8Array([0x7a, 0x03, 0xff])).catch(() => {});
    }, KEEPALIVE_MS);
  }

  async openCommunication() {
    for (let i = 0; i < 200; i++) {
      const r = await this.readCmd(cdb(0x7a, 0x00, 0x01));
      if (r[0] === 0) return;
      if (r[0] !== 1) throw new CameraError(`open communication failed (${r[0]})`);
      await sleep(100);
    }
    throw new CameraError('camera stayed busy');
  }

  async disconnect() {
    clearInterval(this.keepalive);
    this.keepalive = null;
    try {
      const c = cdb(0x7a, 0x00, 0x02, { 8: 1 });
      new DataView(c.buffer).setUint32(12, 300, true);
      await this.readCmd(c);
      await this.dev.releaseInterface(0);
      await this.dev.close();
    } catch (e) {
      this.onLog(`disconnect: ${e.message}`);
    }
  }

  // Simple command; reopens the session once if the camera dozed off (0xff).
  async simple(b1, b2, extra) {
    let r = await this.readCmd(cdb(0x7a, b1, b2, extra));
    if (r[0] === 0xff) {
      await this.openCommunication();
      r = await this.readCmd(cdb(0x7a, b1, b2, extra));
    }
    return r;
  }

  async info() {
    const cstr = (u8) => new TextDecoder().decode(u8.subarray(0, Math.max(0, u8.indexOf(0))));
    const i = await this.simple(0x03, 0x01);
    const v = await this.simple(0x03, 0x02);
    const s = await this.simple(0x03, 0x30);
    return {
      model: cstr(i.subarray(1, 33)),
      firmware: cstr(i.subarray(97, 129)),
      protocol: cstr(v.subarray(1, 33)),
      thermal: s[4],
    };
  }

  async clearPictureBuffer() {
    return this.simple(0x01, 0x85);
  }

  async liveStart(res = LIVE_RES[1920]) {
    const r = await this.simple(0x01, 0x01, { 9: res });
    if (r[0] !== 0) throw new CameraError(`start live view failed (${r[0]})`);
  }

  async liveStop() {
    return this.simple(0x01, 0x02);
  }

  // One H.264 access unit (Annex-B), or null when the camera has none ready.
  async frame() {
    const parts = [];
    let total = 0;
    let meta = null;
    for (;;) {
      const r = await this.readCmd(cdb(0x7a, 0x05, 0x01));
      if (r[0] === 1 && parts.length === 0) return null;
      if (r[0] !== 0) throw new CameraError(`get frame failed (${r[0]})`);
      const n = new DataView(r.buffer, r.byteOffset).getUint32(28, true);
      parts.push(r.slice(32, 32 + n));
      total += n;
      meta = { res: r[4], thermal: r[20] };
      if (r[1] === 1) break;
    }
    const data = new Uint8Array(total);
    let off = 0;
    for (const p of parts) {
      data.set(p, off);
      off += p.length;
    }
    return { data, ...meta };
  }

  // Hardware shutter; resolves with the camera's 272x272 JPEG thumbnail.
  async shutter(orientation = 0, timeoutMs = 15000) {
    const r = await this.simple(0x01, 0x05, { 8: orientation });
    if (r[0] !== 0) throw new CameraError(`take picture failed (${r[0]})`);
    const deadline = Date.now() + timeoutMs;
    let thumb = null;
    while (Date.now() < deadline) {
      const s = await this.readCmd(cdb(0x7a, 0x02, 0x05));
      if (s[0] === 0 && !thumb) {
        const t = await this.readCmd(cdb(0x7a, 0x05, 0x03));
        if (t[0] === 0) {
          const n = new DataView(t.buffer, t.byteOffset).getUint32(16, true);
          thumb = new Blob([t.slice(20, 20 + n)], { type: 'image/jpeg' });
        }
      }
      if (s[0] === 3) return thumb;
      if (![0, 1, 0xff].includes(s[0])) throw new CameraError(`capture status ${s[0]}`);
      await sleep(50);
    }
    throw new CameraError('capture timed out');
  }

  async powerOff() {
    return this.simple(0x01, 0xf0);
  }
}

export function isKeyFrame(annexB) {
  for (let i = 0; i + 4 < annexB.length; i++) {
    if (annexB[i] === 0 && annexB[i + 1] === 0 && annexB[i + 2] === 1) {
      const t = annexB[i + 3] & 0x1f;
      if (t === 5 || t === 7) return true;
    }
  }
  return false;
}
