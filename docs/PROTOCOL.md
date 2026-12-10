# HA CAM USB protocol

The Huawei EnVizion 360 (model CV60) appears as USB `12d1:109b`, named "ABILITY HA CAM".
It exposes one vendor-class (`0xff`) interface that speaks USB mass-storage
**Bulk-Only Transport** (BOT). Bulk OUT is `0x03` and bulk IN is `0x82`. Commands are
vendor SCSI CDBs inside standard 31-byte CBWs.

| CDB byte 0 | Direction |
|-----------:|-----------|
| `0x7a` | read (device → host), CBW flags `0x80` |
| `0x7b` | write (host → device), CBW flags `0x00` |

Read requests ask for 65 536 bytes. The device answers with up to 16 KiB chunks
and then a 13-byte CSW (`USBS` + tag). Some replies put the CSW at the end of the
last data chunk, so look for it at the tail of every chunk.

Reset with the class request `bmRequestType 0x21, bRequest 0xff` (BOT Mass Storage Reset).

## Session

| CDB (`7a b1 b2 …`) | Meaning | Reply |
|---|---|---|
| `7a 00 01` | open session | byte 0: `0` ok, `1` busy (retry every 100 ms) |
| `7a 00 02`, byte 8 = 1, bytes 12–15 = LE u32 `300` | close session | — |
| `7a 03 ff` | keep-alive, send every 500 ms | — |
| any command returning `0xff` | camera dozed off: reopen and retry once | |

## Info

| CDB | Reply |
|---|---|
| `7a 03 01` | model string at offset 1, firmware string at offset 97 (NUL-terminated) |
| `7a 03 02` | SCSI/protocol version string at offset 1 |
| `7a 03 30` | byte 1 execution status, byte 4 thermal status |

## Live view

`7a 01 01` with byte 9 set to the resolution code starts the stream. `7a 01 02` stops it.

| Code | Frame |
|-----:|-------|
| 10 | 1280 × 640 |
| 9 | 1920 × 960 |
| 11 | 3840 × 1920 |

`7a 05 01` returns one chunk of the current H.264 access unit:

| Offset | Field |
|---:|---|
| 0 | status: `0` ok, `1` nothing ready yet |
| 1 | `1` = last chunk of the access unit |
| 4 | resolution code |
| 20 | thermal state |
| 28 | LE u32 payload length *n* |
| 32 | *n* bytes of Annex-B H.264 |

The frames are already-stitched **equirectangular** 2:1 video: the camera stitches in
firmware. The client only decodes and re-projects them.

## Still photo

1. `7a 01 85` clears the picture buffer (optional).
2. `7a 01 05`, byte 8 = orientation, fires the shutter.
3. Poll `7a 02 05`. Byte 0: `1` busy, `0` thumbnail ready, `3` capture done.
4. Repeat `7a 05 02` until byte 1 = 1. The payload length is a LE u32 at offset 16 and the JPEG bytes start at offset 20.
5. `7a 05 82` acknowledges the download.

## Power

`7a 01 f0` powers the camera off.
