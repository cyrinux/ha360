# HA360

Open-source clients for the **Huawei EnVizion 360 camera (CV60)**. Huawei discontinued
the camera and pulled its app. HA360 brings back live 360° view, photos and video.
It talks to the camera's USB protocol directly, which was reverse-engineered for
interoperability.

[![build](https://github.com/cyrinux/ha360/actions/workflows/build.yml/badge.svg)](https://github.com/cyrinux/ha360/actions/workflows/build.yml)
[![pages](https://github.com/cyrinux/ha360/actions/workflows/pages.yml/badge.svg)](https://cyrinux.github.io/ha360/)

| Client | Where | What |
|---|---|---|
| **Web** | **<https://cyrinux.github.io/ha360/>** | WebUSB in Chrome/Chromium (Android or desktop). No install. |
| **Android** | [Releases](https://github.com/cyrinux/ha360/releases) | Native app: hardware H.264 decoding, gravity leveling, photo spheres in your gallery. |
| **Linux CLI** | [`hacam.py`](hacam.py) | Python + pyusb: camera info, raw live stream dump, full-resolution photo. |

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
```

Unless you use root, add a udev rule for `12d1:109b`:

```
SUBSYSTEM=="usb", ATTR{idVendor}=="12d1", ATTR{idProduct}=="109b", MODE="0660", TAG+="uaccess"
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
