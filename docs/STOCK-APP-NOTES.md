# What the stock app does (and what HA360 does differently)

These notes come from static analysis of the discontinued Huawei app
`com.huawei.cvIntl60` 1.9.12.20. They describe behaviour only. No Huawei code or
assets are in this repository.

## Stitching: done by the camera

The APK ships dual-fisheye → equirectangular stitching shaders, driven by
per-lens calibration (offsets, rotations, lens ratio, a 0.45–0.55 blend band).
**No code loads them.** They are leftover resources. Live view and photos arrive
already stitched as equirectangular frames, so a client only needs to re-project
them. HA360 does the same.

The only native library with real logic, `libViewController.so`, exposes
`PanoramaPath` / `cancelStitchMatch`. These build *phone-gallery panoramas*
from ordinary phone photos (OpenCV). They play no part in the 360° pipeline.

## Player model

The stock player draws a textured sphere of radius 500 and orbits a perspective
camera around its centre:

- The eye sits at distance `l` ("focal length") along the view direction and looks
  toward the centre. The view direction comes from polar angle `90° − pitch` and
  azimuth `yaw`.
- The vertical field of view comes from `perspectiveM`. On landscape screens it is
  corrected by `atan(tan(fov/2) / aspect)`.
- The view modes change only `l` and the field of view: inside (`l = 0`),
  little-planet-like (`l ≈ R`) and crystal ball (`l > R`, about 50° fov).

HA360 uses the same model, ray-cast per pixel in one fragment shader instead of a
tessellated sphere. Distances are in sphere radii:

| Projection | Eye distance | Default fov | Sampled hit |
|---|---:|---:|---|
| 360° | 0 | 92° | far wall |
| Little planet | 1 (eye on the surface = stereographic) | 115°, looking at the nadir | far wall |
| Crystal ball | 2.6 | 52° | front surface |
| Flat | equirectangular output | — | — |

Ray-casting avoids mesh seams and pole pinching. It also lets snapshots render an
exact flat equirectangular image.

## Sensors

- The stock app uses phone sensors only for **"gyro" look-around in the gallery**:
  the rotation vector, remapped for display rotation, plus a magnetometer/accelerometer
  fallback low-passed at 0.2. It never levels the live view.
- The camera is mounted on the phone, so it moves with it. Gyro look-around would
  cancel out during live view, and HA360 does not offer it there.
- HA360 instead **levels** the live view from phone gravity (also low-passed at 0.2).
  The horizon stays flat when the phone is tilted. The stock app does not do this.

## Photo orientation

The stock player rotates *bitmaps* by EXIF orientation codes 3, 6 and 8 (180°, 90°
and 270°). It sets video orientation to 0. HA360 saves leveled
equirectangular snapshots, so it needs no EXIF rotation.
