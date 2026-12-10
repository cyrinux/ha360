# HA360 360° camera

This add-on runs [go2rtc](https://github.com/AlexxIT/go2rtc) together with the HA360
USB client. Plug the Huawei EnVizion 360 (CV60) into a USB port of the Home Assistant
host and start the add-on.

## Streams

| Stream | What |
|---|---|
| `rtsp://<home-assistant-host>:8554/ha360` | Equirectangular 2:1 H.264 straight from the camera (no transcoding) |
| `rtsp://<home-assistant-host>:8554/ha360_flat` | 16:9 rectilinear front view (ffmpeg, only while watched). Requires *Flat front view* |

Each stream starts only while something watches it; the camera is released when nobody does.

## Add the camera to Home Assistant

1. **Settings → Devices & services → Add integration → Generic Camera**.
2. Leave *Still image URL* empty.
3. Set *Stream source* to `rtsp://<home-assistant-host>:8554/ha360_flat` for a normal
   picture, or `/ha360` for the full 360° frame.
4. If you set RTSP credentials, enter them as the stream's username and password.

Home Assistant's built-in go2rtc then serves the stream to the dashboard over WebRTC.

## Options

- **Resolution**: 1280, 1920 or 3840 px wide. 1920 is a good default; 3840 is heavy for most viewers.
- **Flat front view**: publish `ha360_flat`. Transcoding costs CPU only while it is watched.
- **Flat view direction**: heading of the flat view in degrees, from -180 to 180 (0 = camera front).
- **RTSP username / password**: protect both streams (set both or neither).
- **Expose go2rtc web UI**: serve the go2rtc UI on port 1984 (also map the port in the
  *Network* section). It has no authentication, so keep it off on untrusted networks.

## Troubleshooting

- `camera 12d1:109b not found`: the camera is not plugged in, or not powered on. Unplug it and plug it back in.
- Set *Log level* to `debug` for go2rtc details.
