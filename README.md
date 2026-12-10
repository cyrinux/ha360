# HA360

Open-source clients for the **Huawei EnVizion 360 camera (CV60)**. Huawei discontinued
the camera and pulled its app. HA360 brings back live 360° view, photos and video.
It talks to the camera's USB protocol directly, which was reverse-engineered for
interoperability.

[![build](https://github.com/cyrinux/ha360/actions/workflows/build.yml/badge.svg)](https://github.com/cyrinux/ha360/actions/workflows/build.yml)
[![pages](https://github.com/cyrinux/ha360/actions/workflows/pages.yml/badge.svg)](https://cyrinux.github.io/ha360/)
[![addon](https://github.com/cyrinux/ha360/actions/workflows/addon.yml/badge.svg)](https://github.com/cyrinux/ha360/actions/workflows/addon.yml)

| Client | Where | What |
|---|---|---|
| **Web** | **<https://cyrinux.github.io/ha360/>** | WebUSB in Chrome/Chromium (Android or desktop). No install. |
| **Android** | [Releases](https://github.com/cyrinux/ha360/releases) | Native app: hardware H.264 decoding, gravity leveling, photo spheres in your gallery. |
| **Home Assistant** | [Add-on](ha360-go2rtc/DOCS.md) | go2rtc RTSP stream of the camera plugged into your HA host, for any dashboard. |
| **go2rtc / Docker** | [`go2rtc/`](go2rtc/) | Same container for any Linux host: `ghcr.io/cyrinux/ha360-go2rtc`. |
| **Linux CLI** | [`hacam.py`](hacam.py) | Python + pyusb: camera info, live H.264 to stdout or file, full-resolution photo. |

## Features

- Live 360° view at 1280, 1920 or 3840 px, with drag to look around and pinch to zoom.
- Four projections, following the stock player's orbit-camera model: **360°**, **Little planet**, **Crystal ball** and **Flat** (equirectangular).
- Horizon leveling from the phone's gravity sensor (Android).
- Photos saved as equirectangular JPEGs with Photo Sphere (GPano) metadata. They open as 360° in Google Photos and similar viewers.
- Video recording (web) and camera power-off.

## Use

**Web:** plug the camera into the phone's USB-C port, open the page in Chrome and
tap *Connect camera*. To run it locally instead, serve `web/` over `http://localhost`.
WebUSB needs a secure context.

**Android:** install the APK and plug the camera in. Android offers to open HA360.
Requires Android 10+ with USB host support.

**Linux:**

```sh
pip install pyusb
python3 hacam.py info
python3 hacam.py photo -o pano.jpg
python3 hacam.py live -r 1920 -n 120 -o live.h264   # Annex-B H.264, play with ffplay
python3 hacam.py stream -r 1920 | ffplay -f h264 -  # endless live view
```

Unless you use root, install the udev rule: `sudo cp go2rtc/99-ha360.rules /etc/udev/rules.d/`.

## Home Assistant

[![Open your Home Assistant instance and show the add add-on repository dialog with this repository URL pre-filled.](https://my.home-assistant.io/badges/supervisor_add_addon_repository.svg)](https://my.home-assistant.io/redirect/supervisor_add_addon_repository/?repository_url=https%3A%2F%2Fgithub.com%2Fcyrinux%2Fha360)

1. Click the button above, or add `https://github.com/cyrinux/ha360` under
   **Settings → Add-ons → Add-on store → ⋮ → Repositories**.
2. Install **HA360 360° camera**, plug the camera into the Home Assistant host, then start the add-on.
3. Add a **Generic Camera** integration with stream source
   `rtsp://<home-assistant-host>:8554/ha360_flat` (16:9 front view) or `/ha360` (full 360° frame).

Details and options: [ha360-go2rtc/DOCS.md](ha360-go2rtc/DOCS.md).

### Without Home Assistant OS (go2rtc / Docker)

```sh
docker compose -f go2rtc/docker-compose.yml up -d   # host with the camera plugged in
ffplay rtsp://localhost:8554/ha360_flat
```

Already running go2rtc (for example Frigate's) on the host with the camera? Add a stream with pyusb installed:

```yaml
streams:
  ha360: exec:python3 /path/to/hacam.py stream -r 1920#killsignal=15#killtimeout=5
```

## Build the Android app

```sh
cd android
./gradlew testDebugUnitTest assembleRelease   # JDK 17 + Android SDK 35
# or, on NixOS: NIXPKGS_ACCEPT_ANDROID_SDK_LICENSE=1 nix-shell --run 'gradle assembleRelease'
```

CI builds and tests every push. Pushing a `v*` tag publishes the APKs as a GitHub release.
To sign releases with your own key, set these repository secrets:
`HA360_KEYSTORE_BASE64`, `HA360_KEYSTORE_PASSWORD`, `HA360_KEY_ALIAS` and `HA360_KEY_PASSWORD`.
Without them, CI signs the APK with a throwaway debug key.

## How it works

- [docs/PROTOCOL.md](docs/PROTOCOL.md): the USB protocol. Vendor SCSI commands over mass-storage Bulk-Only Transport.
- [docs/STOCK-APP-NOTES.md](docs/STOCK-APP-NOTES.md): what the stock app does (the camera stitches in firmware; how the stock player projects the sphere) and where HA360 differs.

## Legal

This project is not affiliated with or endorsed by Huawei. "Huawei" and "EnVizion"
are trademarks of their owners. The protocol was documented for interoperability
with hardware the authors own. This repository contains no Huawei code, firmware
or assets. MIT licensed, see [LICENSE](LICENSE).
