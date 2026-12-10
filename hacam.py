#!/usr/bin/env python3
"""Linux client for the Huawei EnVizion 360 camera (CV60, USB 12d1:109b "ABILITY HA CAM").

Protocol recovered from the abandoned Android app com.huawei.cvIntl60 1.9.12.20:
vendor SCSI commands (CDB byte0 0x7a = read, 0x7b = write) carried over
USB mass-storage Bulk-Only Transport on a class-0xff interface.
"""
import argparse
import random
import signal
import struct
import sys
import threading
import time

import usb.backend.libusb1
import usb.core
import usb.util

VID, PID = 0x12D1, 0x109B
EP_OUT, EP_IN = 0x03, 0x82
READ_LEN = 65536
CHUNK = 16384

RES_LIVE = {"1920": 9, "1280": 10, "3840": 11}


class CameraError(RuntimeError):
    pass


def _backend():
    """libusb backend; musl (Alpine) breaks ctypes' library lookup, so try the soname."""
    be = usb.backend.libusb1.get_backend()
    if be is None:
        be = usb.backend.libusb1.get_backend(find_library=lambda _name: "libusb-1.0.so.0")
    if be is None:
        raise CameraError("libusb-1.0 not found")
    return be


class HaCam:
    def __init__(self):
        self.dev = usb.core.find(idVendor=VID, idProduct=PID, backend=_backend())
        if self.dev is None:
            raise CameraError("camera 12d1:109b not found")
        try:
            if self.dev.is_kernel_driver_active(0):
                self.dev.detach_kernel_driver(0)
        except (NotImplementedError, usb.core.USBError):
            pass
        usb.util.claim_interface(self.dev, 0)
        self.lock = threading.Lock()
        self._ka_stop = threading.Event()
        self._ka = None

    # --- transport -------------------------------------------------------
    @staticmethod
    def _cbw(tag, length, flags, cdb):
        cdb = bytes(cdb).ljust(16, b"\0")
        return struct.pack(">I", 0x55534243) + struct.pack(">I", tag) + \
            struct.pack("<I", length) + bytes([flags, 0, 16]) + cdb

    @staticmethod
    def _is_csw(buf, tag):
        if len(buf) < 13:
            return False
        c = buf[-13:]
        return c[:4] == b"USBS" and (tag is None or c[4:8] == struct.pack(">I", tag))

    def read_cmd(self, cdb, length=READ_LEN, timeout=2000):
        """Send a vendor read command; returns the data phase bytes."""
        tag = random.getrandbits(32)
        with self.lock:
            self.dev.write(EP_OUT, self._cbw(tag, length, 0x80, cdb), timeout=timeout)
            out = bytearray()
            while True:
                chunk = bytes(self.dev.read(EP_IN, CHUNK, timeout=timeout))
                if not chunk:
                    raise CameraError("empty read")
                if self._is_csw(chunk, tag):
                    out += chunk[:-13]
                    return bytes(out)
                out += chunk
                if len(out) > length:
                    raise CameraError("data overrun")

    def write_cmd(self, cdb, data, timeout=2000):
        tag = random.getrandbits(32)
        with self.lock:
            self.dev.write(EP_OUT, self._cbw(tag, len(data), 0x00, cdb), timeout=timeout)
            for i in range(0, len(data), CHUNK):
                self.dev.write(EP_OUT, data[i:i + CHUNK], timeout=timeout)
            csw = bytes(self.dev.read(EP_IN, CHUNK, timeout=timeout))
            if not self._is_csw(csw, None):
                raise CameraError("bad CSW after write")

    def reset(self):
        # class-specific Bulk-Only Mass Storage Reset
        self.dev.ctrl_transfer(0x21, 0xFF, 0, 0, None, 2000)

    # --- session ---------------------------------------------------------
    @staticmethod
    def _cdb(b0, b1, b2, **extra):
        cdb = bytearray(16)
        cdb[0], cdb[1], cdb[2] = b0, b1, b2 & 0xFF
        for k, v in extra.items():
            cdb[int(k[1:])] = v & 0xFF
        return cdb

    def open(self, reset=True):
        if reset:
            try:
                self.reset()
            except usb.core.USBError as e:
                print(f"reset failed ({e}), continuing", file=sys.stderr)
        for _ in range(200):
            r = self.read_cmd(self._cdb(0x7A, 0x00, 0x01))
            if r[0] == 0:
                self._start_keepalive()
                return
            if r[0] != 1:
                raise CameraError(f"open communication failed: {r[0]}")
            time.sleep(0.1)
        raise CameraError("camera stayed busy")

    def close(self):
        self._ka_stop.set()
        cdb = self._cdb(0x7A, 0x00, 0x02, b8=1)
        cdb[12:16] = struct.pack("<I", 300)
        try:
            self.read_cmd(cdb)
        finally:
            usb.util.release_interface(self.dev, 0)

    def _start_keepalive(self):
        def loop():
            while not self._ka_stop.wait(0.5):
                try:
                    self.read_cmd(bytes([0x7A, 0x03, 0xFF]))
                except usb.core.USBError:
                    pass
        self._ka = threading.Thread(target=loop, daemon=True)
        self._ka.start()

    def simple(self, b1, b2, **extra):
        r = self.read_cmd(self._cdb(0x7A, b1, b2, **extra))
        if r and r[0] == 0xFF:  # power-save: reopen and retry once
            self.open(reset=False)
            r = self.read_cmd(self._cdb(0x7A, b1, b2, **extra))
        return r

    # --- commands --------------------------------------------------------
    def info(self):
        r = self.simple(0x03, 0x01)
        fw = r[97:].split(b"\0")[0].decode(errors="replace")
        v = self.simple(0x03, 0x02)
        scsi = v[1:].split(b"\0")[0].decode(errors="replace")
        s = self.simple(0x03, 0x30)
        return {"fw_version": fw, "scsi_version": scsi,
                "execution_status": s[1], "thermal_status": s[4], "raw_info": r[:128].hex()}

    def live_start(self, res=10):
        r = self.simple(0x01, 0x01, b9=res)
        if r[0] not in (0,):
            raise CameraError(f"start live view failed: {r[0]}")

    def live_stop(self):
        self.simple(0x01, 0x02)

    def frame(self):
        """Fetch one live-view frame (reassembled from chunks)."""
        buf = bytearray()
        meta = None
        while True:
            r = self.read_cmd(self._cdb(0x7A, 0x05, 0x01))
            if r[0] == 1:
                return None, None  # busy / not ready
            if r[0] != 0:
                raise CameraError(f"get frame error {r[0]}")
            n = struct.unpack_from("<I", r, 28)[0]
            buf += r[32:32 + n]
            meta = {"res": r[4], "thermal": r[20], "hdr": r[:32].hex()}
            if r[1] == 1:
                return bytes(buf), meta


    def take_picture(self, orientation=0, timeout_s=20):
        """Shutter (7a 01 05) then download the JPEG via 7a 05 02 chunks."""
        r = self.simple(0x01, 0x05, b8=orientation)
        if r[0] != 0:
            raise CameraError(f"take picture failed: {r[0]}")
        deadline = time.time() + timeout_s
        # poll capture status: 1 = busy, 0 = thumbnail ready, 3 = capture done
        last = None
        while True:
            if time.time() > deadline:
                raise CameraError("capture never completed")
            s = self.read_cmd(self._cdb(0x7A, 0x02, 0x05))
            if s[:4] != last:
                last = s[:4]
                print(f"capture status {s[:12].hex()}", file=sys.stderr)
            if s[0] == 3:
                break
            if s[0] not in (0, 1, 0xFF):
                raise CameraError(f"capture status error {s[0]}")
            time.sleep(0.05)
        buf = bytearray()
        while time.time() < deadline:
            r = self.read_cmd(self._cdb(0x7A, 0x05, 0x02), timeout=5000)
            if r[0] == 1:
                time.sleep(0.05)
                continue
            if r[0] != 0:
                raise CameraError(f"get picture failed: {r[0]}")
            n = struct.unpack_from("<I", r, 16)[0]
            buf += r[20:20 + n]
            if r[1] == 1:
                self.read_cmd(self._cdb(0x7A, 0x05, 0x82))  # picture done
                return bytes(buf)
        raise CameraError("picture download timed out")


class _Stop(Exception):
    pass


def stream(cam, res, out, idle_timeout_s=10.0):
    """Write the live view as an endless Annex-B H.264 bitstream to [out].

    Meant for go2rtc's exec pipe source; stops cleanly on SIGTERM/SIGINT or
    when the reader goes away, and fails if the camera stops sending frames.
    """
    def stop(_sig, _frm):
        raise _Stop()

    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    cam.live_start(res)
    frames, last = 0, time.monotonic()
    try:
        while True:
            data, _ = cam.frame()
            now = time.monotonic()
            if data is None:
                if now - last > idle_timeout_s:
                    raise CameraError(f"no frame for {idle_timeout_s:.0f}s")
                time.sleep(0.005)
                continue
            out.write(data)
            out.flush()
            frames, last = frames + 1, now
            if frames == 1:
                print("streaming", file=sys.stderr)
    except (_Stop, BrokenPipeError):
        pass
    finally:
        signal.signal(signal.SIGTERM, signal.SIG_DFL)
        signal.signal(signal.SIGINT, signal.SIG_DFL)
        try:
            cam.live_stop()
        except (CameraError, usb.core.USBError) as e:
            print(f"live stop failed: {e}", file=sys.stderr)


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("info")
    lv = sub.add_parser("live")
    lv.add_argument("-n", type=int, default=30)
    lv.add_argument("-r", choices=RES_LIVE, default="1280")
    lv.add_argument("-o", default="live.bin")
    st = sub.add_parser("stream", help="endless H.264 on stdout (go2rtc exec source)")
    st.add_argument("-r", choices=RES_LIVE, default="1920")
    ph = sub.add_parser("photo")
    ph.add_argument("-o", default="photo.jpg")
    a = ap.parse_args()

    cam = HaCam()
    cam.open()
    try:
        # stdout carries video in stream mode, so diagnostics go to stderr.
        print(cam.info(), file=sys.stderr if a.cmd == "stream" else sys.stdout)
        if a.cmd == "stream":
            stream(cam, RES_LIVE[a.r], sys.stdout.buffer)
        elif a.cmd == "live":
            cam.live_start(RES_LIVE[a.r])
            got = 0
            with open(a.o, "wb") as f:
                t0 = time.time()
                while got < a.n:
                    data, meta = cam.frame()
                    if data is None:
                        time.sleep(0.01)
                        continue
                    if got < 3:
                        print(len(data), meta, data[:16].hex())
                    f.write(data)
                    got += 1
                print(f"{got} frames in {time.time() - t0:.1f}s -> {a.o}")
            cam.live_stop()
        elif a.cmd == "photo":
            cam.live_start(RES_LIVE["1280"])
            for _ in range(5):  # let exposure settle
                cam.frame()
            jpg = cam.take_picture()
            with open(a.o, "wb") as f:
                f.write(jpg)
            print(f"photo {len(jpg)} bytes, head {jpg[:4].hex()} -> {a.o}")
            cam.live_stop()
    finally:
        cam.close()


if __name__ == "__main__":
    main()
