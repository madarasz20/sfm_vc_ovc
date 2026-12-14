# sfm_vc_ocv

Structure-from-Motion on Android with OpenCV. The app takes a sequence of photos of an object and builds a colored 3D point cloud on the phone, without a server.

The original goal was indoor room reconstruction. Testing showed that classical SfM on a phone does not work well indoors (plain walls, artificial light, weak parallax), so the current target is small, textured objects photographed from a short distance.

## Pipeline

1. **Calibration.** The camera matrix K and distortion D come from the Camera2 lens data of the back camera, scaled to the image size. If the device does not report them, K is estimated from the EXIF `FocalLengthIn35mmFilm` tag. The bundled test images always use EXIF.
2. **Undistortion.** Keypoints are undistorted once after extraction. Every later step uses a pinhole model.
3. **Features.** ORB by default. SIFT and RootSIFT can be selected with `FEATURE_TYPE` in `MainActivity`.
4. **Matching.** Each image is matched with the next three (i+1, i+2, i+3). ORB uses brute-force Hamming matching, SIFT and RootSIFT use FLANN. Matches pass a ratio test, a mutual check and RANSAC on the essential matrix.
5. **Tracks.** Pairwise matches are merged into multi-view tracks. Conflicting tracks are not merged.
6. **Incremental reconstruction.** The initial pair is the one with the most inliers among pairs with at least 3 degrees of relative rotation. The remaining frames are registered with PnP, and new points are triangulated from tracks.
7. **Bundle adjustment.** Sparse Levenberg-Marquardt with a Schur complement and Huber loss. It runs during registration and once at the end.
8. **Output.** Points seen in at least 3 images are kept, colored from the source images, shown in an OpenGL viewer and exported as PLY.

## Requirements

- Android Studio with its bundled JDK (Gradle 8.13, AGP 8.13, Kotlin 2.0)
- Android SDK 36, NDK and CMake (for the small native module)
- An Android device with a back camera, Android 9 (API 28) or newer

OpenCV 4.10.0 is included as the `OpenCV` module, so no separate download is needed.

## Build and run

Open the project in Android Studio, let Gradle sync, connect a device and press Run.

From the command line:

```
./gradlew :app:assembleDebug
./gradlew :app:installDebug
```

If `java` is not on your PATH, point `JAVA_HOME` to Android Studio's JDK first, for example `C:/Program Files/Android/Android Studio/jbr`.

## Using the app

| Button | What it does |
| --- | --- |
| Open Camera | Capture photos for a new reconstruction |
| Open Gallery / Clear Gallery | Review or delete the captured photos |
| Save Session / Load Session | Store or restore the current photo list |
| Load Test Images | Load the 14 bundled test images instead of capturing |
| Run SfM | Run the full pipeline on the current images |
| View Reconstruction | Open the point cloud viewer |
| Export Point Cloud | Write the cloud to `pointcloud.ply` |
| Show Debug Matches | Show the saved match overlays for each image pair |

For a quick check, press Load Test Images and then Run SfM.

## Output

Files are written to the app's external storage folder, `/sdcard/Android/data/com.d2xcp0.sfm_vc_ocv/files/`:

- `pointcloud.ply`: the exported point cloud (XYZ and RGB)
- `Pictures/`: captured photos
- `Sessions/last_session.txt`: the saved session
- `debug/`: match overlay images

Copy the point cloud to a computer with:

```
adb pull /sdcard/Android/data/com.d2xcp0.sfm_vc_ocv/files/pointcloud.ply
```

Each run writes two log lines that can be read with `adb logcat -s SFM_TIMING SFM_SUMMARY`. `SFM_TIMING` lists the time spent in each step, `SFM_SUMMARY` gives the main numbers (registered frames, points, final reprojection error).

## Tests

JVM unit tests, no device needed. They check the EXIF intrinsics and the distortion coefficient order:

```
./gradlew :app:testDebugUnitTest
```

Instrumented tests, run on a connected device. They use synthetic scenes with known geometry to check keypoint undistortion, track building, multi-view triangulation, bundle adjustment and incremental registration:

```
./gradlew :app:connectedDebugAndroidTest
```

The report is written to `app/build/reports/androidTests/connected/debug/index.html`.

## Project layout

```
app/src/main/java/com/d2xcp0/sfm_vc_ocv/
  MainActivity.kt   UI actions and the SfM run
  camera/           Camera2 capture, calibration (Camera2, EXIF, chessboard)
  sfm/              features, matching, pose, tracks, triangulation, bundle adjustment
  helper/           keypoint undistortion, track triangulation, run logs
  pointcloud/       OpenGL viewer and PLY export
  screens/          Compose screens
app/src/main/assets/
  test_images/      14-image test sequence
  calibration/      chessboard images for CameraCalibrator
app/src/test/       JVM unit tests
app/src/androidTest/  instrumented tests on synthetic scenes
OpenCV/             OpenCV 4.10.0 Android SDK module
```

`CameraCalibrator` (9x6 chessboard, 28 mm squares) is kept in the code but is not connected to the UI. The pipeline uses Camera2 or EXIF calibration.

## AI usage

Marked according to the Óbuda University AI regulation (MI-szabályzat, Annex 1, Section III). In the thesis this is item [AI4] of the list "Használt Mesterséges Intelligencia Eszközök".

Tool: Anthropic Claude (Claude Code, Opus 5.5). Every affected file starts with a `MI-jeloles [AI4]` comment that names what was done there. All changes were reviewed by the author and checked by running the tests.

| Date | Work done with Claude | Files |
| --- | --- | --- |
| 2026-10-25 | Review and cleanup of the final bundle adjustment step | `SparseBundleAdjuster`, `IncrementalReconstructor`, `MainActivity` |
| 2026-11-22 | Unit tests U1–U10 and the synthetic test scene | `app/src/androidTest/...` tests, `SyntheticScene`, `CalibrationMathTest` |
| 2026-11-22 | Code moved out for testing (undistortion helper, calibration formulas) | `KeypointUndistortion`, `CalibrationMath`, `Camera2CalibrationProvider`, `ExifCalibrationProvider`, `MainActivity` |
| 2026-11-28 | UI rework (theme, button layout, back navigation) | `MainActivity`, `PointCloudActivity`, `screens/*`, `theme/*` |
| 2026-12-13 | Comment cleanup | files changed in that commit (see the header comments) |

The rest of the code was written by the author.

## Limitations

- Surfaces with little texture, such as white walls, give very few features.
- Artificial lighting changes the exposure between shots, which hurts matching.
- Too little camera movement gives weak parallax and an unstable essential matrix.
- Large depth ranges in one scene lead to noisy triangulation.
- Phone sensor noise lowers descriptor quality.

## Tips for good results

- Pick an object with plenty of surface texture. Avoid glossy surfaces.
- Use even, natural light.
- Move slowly around the object and keep a good overlap between consecutive photos.
- Stay about 30 to 50 cm from the object. The bundled test set has 14 photos, which is a good starting count.
