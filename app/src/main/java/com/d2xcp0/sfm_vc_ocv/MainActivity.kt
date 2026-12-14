// MI-jeloles [AI4] (OE MI-szabalyzat, 1. sz. melleklet III.): a fajlban
// Anthropic Claude (Claude Code, Opus 5.5) segitsegevel keszult:
//   - a vegso bundle adjustment lepes atnezese es rendezese (2026.10.25.)
//   - a kod atrendezese a unit tesztekhez (fuggvenyek kiemelese, 2026.11.22.)
//   - a felhasznaloi felulet atdolgozasa (2026.11.28.)
//   - a kommentek rendezese (2026.12.13.)
// Sajat atnezessel es a tesztek futtatasaval ellenorizve. Reszletek: README.md, "AI usage".

package com.d2xcp0.sfm_vc_ocv

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import com.d2xcp0.sfm_vc_ocv.ui.theme.Beige
import com.d2xcp0.sfm_vc_ocv.ui.theme.BeigeDark
import com.d2xcp0.sfm_vc_ocv.ui.theme.Sfm_vcTheme
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.app.ActivityCompat
import com.d2xcp0.sfm_vc_ocv.screens.GalleryScreen
import com.d2xcp0.sfm_vc_ocv.screens.MainScreen
import com.d2xcp0.sfm_vc_ocv.sfm.*
import com.d2xcp0.sfm_vc_ocv.utils.StorageUtils
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import android.util.Log
import android.os.SystemClock
import com.d2xcp0.sfm_vc_ocv.camera.Camera2CalibrationProvider
import com.d2xcp0.sfm_vc_ocv.camera.ExifCalibrationProvider
import com.d2xcp0.sfm_vc_ocv.camera.CaptureLock
import com.d2xcp0.sfm_vc_ocv.camera.Camera2CaptureManager
import com.d2xcp0.sfm_vc_ocv.camera.CameraCalibrator
import com.d2xcp0.sfm_vc_ocv.pointcloud.PointCloudExporter
import com.d2xcp0.sfm_vc_ocv.pointcloud.PointCloudHolder
import com.d2xcp0.sfm_vc_ocv.helper.TrackTriangulator
import com.d2xcp0.sfm_vc_ocv.helper.SfmRunLog
import com.d2xcp0.sfm_vc_ocv.helper.KeypointUndistortion
import org.opencv.android.OpenCVLoader
import org.opencv.core.Mat
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.core.*
import org.opencv.calib3d.Calib3d
import org.opencv.imgproc.Imgproc
import com.d2xcp0.sfm_vc_ocv.screens.CameraPreviewScreen
import com.d2xcp0.sfm_vc_ocv.screens.DebugGalleryScreen
import kotlin.math.max
import kotlin.math.pow


class MainActivity : AppCompatActivity() {

    private val CAMERA_PERMISSION_CODE = 100
    private var latestPhotoUri: Uri? = null
    private val savedImages = mutableStateListOf<Uri>()

    // Igaz, ha minden kep a loadTestImages() altal masolt teszt kepek kozul valo
    private val usingTestImages: Boolean
        get() {
            val testDir = File(cacheDir, "test_images").absolutePath
            return savedImages.isNotEmpty() && savedImages.all {
                it.scheme == "file" && it.path?.startsWith(testDir) == true
            }
        }
    private var reconstructedCloud: List<Point3>? = null
    private var reconstructedColors: List<FloatArray>? = null
    private var K: Mat? = null
    private var D: Mat? = null
    private lateinit var camera2CaptureManager: Camera2CaptureManager

    companion object {
        init { System.loadLibrary("native-lib") }

        // Ablakos parositas merete: i-(i+1) ... i-(i+MATCH_WINDOW). 1 = csak szomszedos parok
        private const val MATCH_WINDOW = 3

        // Jellemzo tipus: ORB, SIFT vagy ROOT_SIFT
        // ORB: tobb pont ezen a jelenetben (2133 vs 824), ROOT_SIFT: kisebb hiba (0.543 vs 0.766 px)
        private val FEATURE_TYPE = FeatureType.ORB
    }
    external fun nativeTest(): String

    private val cameraLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            latestPhotoUri?.let { savedImages.add(it) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        //camera2CaptureManager = Camera2CaptureManager(this)
        //camera2CaptureManager.initializeCalibrationOnly()

        if (OpenCVLoader.initDebug())
            Log.i("OpenCV", "OpenCV loaded successfully!")
        else
            Log.e("OpenCV", "OpenCV FAILED!")

        // A fejlec (TopAppBar) a rendszersavok moge rajzol; sotet ikonok a vilagos sav szinein
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(BeigeDark.toArgb(), BeigeDark.toArgb()),
            navigationBarStyle = SystemBarStyle.light(Beige.toArgb(), Beige.toArgb())
        )

        setContent {
            var showGallery by remember { mutableStateOf(false) }
            var showDebug   by remember { mutableStateOf(false) }
            var showCamera by remember { mutableStateOf(false) }

            Sfm_vcTheme {
            when {
                showCamera -> {
                    CameraPreviewScreen(
                        onPhotoCaptured = { uri ->
                            savedImages.add(uri)
                            showCamera = false
                        },
                        onBack = {
                            showCamera = false
                        }
                    )
                }
                showDebug -> {
                    var debugFiles by remember { mutableStateOf(StorageUtils.loadDebugImages(this)) }
                    DebugGalleryScreen(
                        debugFiles = debugFiles,
                        onBack = { showDebug = false },
                        onClearDebug = {
                            StorageUtils.clearDebugImages(this)
                            debugFiles = StorageUtils.loadDebugImages(this)
                        }
                    )
                }
                showGallery -> {
                    GalleryScreen(
                        onBack = { showGallery = false },
                        images = savedImages.toList()
                    )
                }
                else -> {
                    MainScreen(
                        onOpenGallery = { showGallery = true },
                        onOpenDebug = { showDebug = true },

                        onOpenCamera = {
                            if (checkCameraPermission()) {
                                showCamera = true
                            } else {
                                requestCameraPermission()
                            }
                        },

                        onRunSfM = { runSfM() },
                        onShowSfMResult = { showSfMResult() },
                        onClearGallery = { clearGallery() },
                        onExportPointCloud = { exportPointCloud() },
                        onSaveSession = {saveSession()},
                        onLoadSession = {loadSession()},
                        onLoadTestImages = {loadTestImages()}
                    )
                }
            }
            }
        }

    }

    private fun runCalibration() {
        Thread {
            val calibrator = CameraCalibrator(this)
            val imgs = calibrator.loadCalibrationImages()

            if (imgs.isEmpty()) {
                runOnUiThread {
                    Toast.makeText(this, "No calibration images found!", Toast.LENGTH_LONG).show()
                }
                return@Thread
            }

            val ok = calibrator.calibrate(imgs)

            if (ok) {
                // Reload K and D right after calibration so the
                // next SfM run uses the freshly computed values without restart.
                val reloaded = CalibrationStorage.load(this)
                if (reloaded != null) {
                    K = reloaded.first
                    D = reloaded.second
                    Log.i("CALIB", "Calibration reloaded into memory")
                }
            }

            runOnUiThread {
                if (ok) Toast.makeText(this, "Calibration SUCCESS", Toast.LENGTH_LONG).show()
                else    Toast.makeText(this, "Calibration FAILED",  Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun runSfM() {
        //legalabb 2 kepet kellett csinalni hogy lehessenfuttatni
        if (savedImages.size < 2) {
            Toast.makeText(this, "Need at least 2 images!", Toast.LENGTH_SHORT).show()
            return
        }

        Thread {
            // Meresi naplo: SFM_TIMING (lepesenkenti ido) es SFM_SUMMARY (egy sor a fo szamokkal)
            val runLog = SfmRunLog()
            try {
                //kepek:
                val rawImgs = savedImages.map { uri -> uriToMat(uri) }
                runLog.step("load")

                //egyelore elso 3
                /*val rawImgs = savedImages
                    .take(6)        //5el talan
                    .map { uri -> uriToMat(uri) }
                Log.i("SFM_TEST", "Two-image test enabled: rawImgs=${rawImgs.size}")*/

                rawImgs.forEachIndexed { idx, img ->
                    Log.i("SFM", "Raw Images size raw[$idx] = ${img.cols()} x ${img.rows()}")
                }

                val firstImg = rawImgs.first()

                //kamera kalibracio
                // Teszt kepeknel mindig EXIF: a kepeket nem feltetlenul ez a keszulek keszitette.
                // Egyebkent Camera2, es ha a keszulek nem adja meg, EXIF fallback.
                val calib = if (usingTestImages) {
                    ExifCalibrationProvider.loadFromImage(
                        this, savedImages.first(), firstImg.cols(), firstImg.rows()
                    )
                } else {
                    try {
                        Camera2CalibrationProvider.loadBackCameraCalibration(
                            context = this,
                            targetWidth = firstImg.cols(),
                            targetHeight = firstImg.rows()
                        )
                    } catch (e: IllegalStateException) {
                        Log.w("SFM", "Camera2 calibration unavailable (${e.message}) -> EXIF fallback")
                        ExifCalibrationProvider.loadFromImage(
                            this, savedImages.first(), firstImg.cols(), firstImg.rows()
                        )
                    }
                }

                val K = calib.K
                val Draw = calib.D

                Log.i("SFM", "Calibration source=${calib.cameraId} K=${K.dump()}")
                Log.i("SFM", "Calibration source=${calib.cameraId} D=${Draw.dump()}")

                // Ellenorzes: a Camera2 fokusztavolsag nagysagrendileg egyezzen az EXIF-bol becsulttel
                if (calib.cameraId != "exif") {
                    try {
                        val exifK = ExifCalibrationProvider.loadFromImage(
                            this, savedImages.first(), firstImg.cols(), firstImg.rows()
                        ).K
                        val fxCam = K.get(0, 0)[0]
                        val fxExif = exifK.get(0, 0)[0]
                        val diff = Math.abs(fxCam - fxExif) / fxExif * 100.0
                        Log.i("SFM", "Calibration check: fx camera2=${"%.1f".format(fxCam)} exif=${"%.1f".format(fxExif)} diff=${"%.1f".format(diff)}%")
                        if (diff > 10.0) {
                            Log.w("SFM", "Calibration check: Camera2 and EXIF focal length differ by more than 10% - check K scaling")
                        }
                    } catch (e: Exception) {
                        Log.w("SFM", "Calibration check skipped: ${e.message}")
                    }
                }

                // A kulcspontokat egyszer, kivonas utan torzitasmentesitjuk (lent),
                // utana mindenhol pinhole modell: D = 0. Igy a pozbecsles, triangulacio,
                // PnP es reprojekcios hiba ugyanazt a kameramodellt hasznalja.
                val hasDistortion = Core.norm(Draw) > 1e-12
                val D = Mat.zeros(1, 5, CvType.CV_64F)
                runLog.step("calibration")

                runLog.set("images", rawImgs.size)
                runLog.set("first_image", savedImages.first().lastPathSegment)
                runLog.set("test_images", usingTestImages)
                runLog.set("resolution", "${firstImg.cols()}x${firstImg.rows()}")
                runLog.set("calib", calib.cameraId)
                runLog.set("fx", "%.1f".format(K.get(0, 0)[0]))
                runLog.set("undistorted", hasDistortion)

                val imgs = rawImgs

                //peldanyostunk OK
                val extractor     = FeatureExtractor(FEATURE_TYPE)
                Log.i("SfM", "Feature type: $FEATURE_TYPE")
                val matcher       = FeatureMatcher()
                val poseEstimator = PoseEstimator(K)
                val triangulator  = Triangulator(K)
                val poseRefiner   = PoseRefiner(K, D)
                //val anchorMatcher = AnchorMatcher()
                val trackBuilder = TrackBuilder()

                // minden keprol jellemzo kivon
                Log.i("SfM", "Extracting features for all frames...")
                val allFeatures = imgs.map { img ->
                    val (kp, desc) = extractor.compute(img)
                    if (hasDistortion) KeypointUndistortion.undistortKeypoints(kp, K, Draw) to desc else kp to desc
                }
                Log.i("SfM", "Keypoints undistorted: $hasDistortion")
                runLog.step("extraction")
                runLog.set("feature", FEATURE_TYPE)
                runLog.set("keypoints_avg", allFeatures.map { it.first.rows() }.average().toInt())

                //legjobb par kivalaszt Miert?
                //val bestPair = findBestInitialPair(imgs, allFeatures, matcher)
                //Log.i("SfM", "Best initial pair = $bestPair-${bestPair + 1}")

                //identity matrix cretion
                val rotations    = mutableListOf<Mat>()
                val translations = mutableListOf<Mat>()
                rotations.add(Mat.eye(3, 3, CvType.CV_64F))
                translations.add(Mat.zeros(3, 1, CvType.CV_64F))

                val allPoints = mutableListOf<Point3>()

                // BA observation map: pointIndex -> list of (frameIndex, 2D point)
                // Built during the SfM loop, consumed by BA at the end.
                val observations = mutableMapOf<Int, MutableList<Pair<Int, Point>>>()
                var globalPointIndex = 0

                //var anchorCloud: List<Point3>? = null
                //var anchorDescriptors: Mat?    = null

                // true: PnP alapu inkrementalis regisztracio (IncrementalReconstructor)
                // false: regi paronkenti pozlancolas (osszehasonlitashoz megtartva)
                val useIncremental = true
                // true: SparseBundleAdjuster az inkrementalis regisztracio kozben es vegen,
                // a megjelenitett felho a BA-val finomitott pontokbol all
                val useIncrementalBA = true
                var incrementalCloud: List<Point3>? = null
                var incrementalColors: List<FloatArray>? = null
                // a toasthoz: az inkrementalis vegso BA RMS-e (ugyanaz, mint SFM_SUMMARY final_rms_px)
                var incrementalFinalRms: Double? = null
                // parok relativ pozai az init par valasztasahoz: i -> (R, t, inlierek, rel. szog)
                data class PairPose(val R: Mat, val t: Mat, val inliers: Int, val angle: Double)
                val pairPoses = mutableMapOf<Int, PairPose>()

                runLog.set("incremental", useIncremental)
                runLog.set("ba", useIncrementalBA)
                runLog.set("window", MATCH_WINDOW)

                //kepenkent parositunk
                for (i in 0 until imgs.size - 1) {

                    val (kp1, desc1) = allFeatures[i]
                    val (kp2, desc2) = allFeatures[i + 1]

                    val matches = matcher.match(desc1, desc2, kp1, kp2)
                    Log.i("SfM", "Pair $i-${i+1}: ${matches.size} matches")

                    //ez lehet nagyon lecsokkenti a parokat, miert kell
                    if (matches.size < 20) {
                        Log.w("SfM", "Skipping pair $i-${i+1}: too few matches (${matches.size})")
                        Log.w("SfM", "Pair $i SKIPPED: only ${matches.size} matches")

                        // A lancolas nem tudja athidalni a hianyzo part: continue eseten
                        // rotations[k] mar nem a k. framehez tartozna.
                        // Inkrementalis modban nincs lanc, a par egyszeruen kimarad.
                        if (useIncremental) continue else break
                    }

                    //R,T eloallit
                    //kulso kamera parameterek: relativ rotation es realtive translation
                    val (Rrel, trel) = poseEstimator.estimatePose(matches)

                    Log.i(
                        "SFM_POSE_CHAIN",
                        "pair $i-${i+1} trel=[" +
                                "${"%.3f".format(trel.get(0,0)[0])}, " +
                                "${"%.3f".format(trel.get(1,0)[0])}, " +
                                "${"%.3f".format(trel.get(2,0)[0])}]"
                    )


                    // Sikertelen pozbecsles eseten identity jon vissza, es a matchek
                    // nincsenek RANSAC-cal szurve: ezek nem kerulhetnek a trackekbe
                    if (isIdentityFallback(trel)) {
                        Log.w("SfM", "Pair $i-${i+1}: pose estimation failed -> pair not used")
                        if (useIncremental) continue else break
                    }

                    trackBuilder.addPairMatches(i, i + 1, matches)

                    val debugStart = SystemClock.elapsedRealtime()
                    DebugVisualizer.saveMatchesImage(
                        this,
                        imgs[i],
                        imgs[i + 1],
                        kp1,
                        kp2,
                        matches.toListOfPairs(),
                        "pair_${i}_${i+1}_01_pose_inliers"
                    )
                    // a debug kepek mentese nem resze a rekonstrukcionak, kulon merjuk
                    runLog.detail("matching_neighbors.debug_images", SystemClock.elapsedRealtime() - debugStart)

                    // Inkrementalis modban a par csak trackeket es init-par jeloltet ad,
                    // a pozokat kesobb a PnP szamolja
                    if (useIncremental) {
                        pairPoses[i] = PairPose(Rrel, trel, matches.size, rotationAngleDeg(Rrel))
                        Log.i("SfM", "Pair $i-${i+1}: inliers=${matches.size} relRot=${"%.1f".format(rotationAngleDeg(Rrel))} deg")
                        continue
                    }


                    Log.i("SfM", "Pose estimation: Pair $i pose: R=${Rrel.dump()}, t=${trel.dump()}")

                    //az utolso pozt veszi csak figyelembe?
                    val Rprev = rotations.last()
                    val tprev = translations.last()

                    val Rglobal = Mat()
                    Core.gemm(Rrel, Rprev, 1.0, Mat(), 0.0, Rglobal)

                    // After estimatePose, log the RELATIVE rotation angle (this should be 10-15 deg)
                    val relAngle = rotationAngleDeg(Rrel)

                    // After computing Rglobal, log the GLOBAL rotation angle (this shows drift)
                    val globalAngle = rotationAngleDeg(Rglobal)

                    Log.i("SfM", "Global Rotation: Pair $i: relRot=${relAngle.toInt()} deg globalRot=${globalAngle.toInt()} deg")

                    if (relAngle > 25.0) {
                        Log.w("SfM", "Skipping if relative rotation to large : Pair $i SKIPPED: relative rotation too large (${relAngle.toInt()} deg)")
                        break //continue
                    }

                    val temp = Mat()
                    Core.gemm(Rrel, tprev, 1.0, Mat(), 0.0, temp)
                    val tglobal = Mat()
                    Core.add(temp, trel, tglobal)

                    Log.i(
                        "SFM_POSE_CHAIN",
                        "frame ${i+1} tglobal=[" +
                                "${"%.3f".format(tglobal.get(0,0)[0])}, " +
                                "${"%.3f".format(tglobal.get(1,0)[0])}, " +
                                "${"%.3f".format(tglobal.get(2,0)[0])}]"
                    )

                    //triangulacio globalis rotation és translation matrixxal

                    val tri = triangulator.triangulate(matches, Rprev, tprev, Rglobal, tglobal)

                    val coarseCloud = tri.points3D
                    val pts1Triangulated = tri.points2DLeft
                    val pts2Triangulated = tri.points2DRight

                    Log.i("SFM_PAIRING", "tri 3D=${coarseCloud.size}")
                    Log.i("SFM_PAIRING", "tri 2D left=${pts1Triangulated.size}")
                    Log.i("SFM_PAIRING", "tri 2D right=${pts2Triangulated.size}")
                    Log.i("SFM_PAIRING", "tri matchIndices=${tri.matchIndices.take(10)}")

                    var (refinedCloud, Rref, tref) = poseRefiner.refine(
                        coarseCloud,
                        pts2Triangulated,
                        Rglobal,
                        tglobal
                    )

                    //val (pts1matched, pts2matched) = matches.getMatchedPoints()
                    Log.i("SfM", "Coarse and Refined cloud size: Pair $i: matches=${matches.size}, " +
                            "coarse=${coarseCloud.size}, refined=${refinedCloud.size}")


                    if (!translationIsValid(tref)) {
                        Log.w("SfM", "Invalid translation at frame ${i+1} -> skipping")
                        Log.w("SfM", "Pair $i SKIPPED: invalid translation mag=" +
                                "${Math.sqrt(tref.get(0,0)[0].pow(2) + tref.get(1,0)[0].pow(2) + tref.get(2,0)[0].pow(2))}")
                        break//continue
                    }

                    rotations.add(Rref)
                    translations.add(tref)

                    // Observations are built after all pose updates, with both frame indices.
                    val frameIndexLeft  = i
                    val frameIndexRight = rotations.size - 1  // actual index of the new frame

                    /*for (k in refinedCloud.indices) {
                        val ptIdx = globalPointIndex + k

                        // Clamp k to valid range for both point lists
                        val obs2Didx = minOf(k, pts2matched.size - 1)
                        val obs2D1   = if (k < pts1matched.size) pts1matched[k] else pts1matched.last()
                        val obs2D2   = if (obs2Didx < pts2matched.size) pts2matched[obs2Didx] else pts2matched.last()

                        observations.getOrPut(ptIdx) { mutableListOf() }.apply {
                            add(frameIndexLeft  to obs2D1)
                            add(frameIndexRight to obs2D2)
                        }
                    }*/

                    if (refinedCloud.size != tri.points.size) {
                        Log.e(
                            "SFM_BA_INPUT",
                            "Cannot safely build observations: refinedCloud.size=${refinedCloud.size}, tri.points.size=${tri.points.size}"
                        )
                        break //continue
                    }

                    /*for (k in refinedCloud.indices) {
                        if (k >= tri.points.size) {
                            Log.e("SFM_BA_INPUT", "refinedCloud larger than tri.points at k=$k")
                            break
                        }

                        val ptIdx = globalPointIndex + k
                        val tp = tri.points[k]

                        observations.getOrPut(ptIdx) { mutableListOf() }.apply {
                            add(frameIndexLeft to tp.point2DLeft)
                            add(frameIndexRight to tp.point2DRight)
                        }
                    }*/
                    for (k in refinedCloud.indices) {
                        val ptIdx = globalPointIndex + k
                        val tp = tri.points[k]

                        observations.getOrPut(ptIdx) { mutableListOf() }.apply {
                            add(frameIndexLeft to tp.point2DLeft)
                            add(frameIndexRight to tp.point2DRight)
                        }
                    }

                    globalPointIndex += refinedCloud.size
                    allPoints.addAll(refinedCloud)

                    Log.i("SfM", "Frame ${i+1} added. Total points so far: ${allPoints.size}")
                }

                Log.i("SfM", "Sequential SfM done. Raw points: ${allPoints.size}, " +
                        "frames: ${rotations.size}, observations: ${observations.size}")
                runLog.step("matching_neighbors")
                if (useIncremental) runLog.set("neighbor_pairs_ok", "${pairPoses.size}/${imgs.size - 1}")
                var windowPairsOk = 0
                var windowPairsAll = 0

                // Ablakos parositas: i-(i+2) es i-(i+3) parok is a trackekbe kerulnek.
                // Hosszabb trackek (tobb 2D-3D par a PnP-hez), nagyobb bazis a triangulaciohoz,
                // es egy kiesett szomszedos par (pl. 12-13) is athidalhato.
                if (useIncremental) {
                    for (gap in 2..MATCH_WINDOW) {
                        for (i in 0 until imgs.size - gap) {
                            windowPairsAll++
                            val (kp1, desc1) = allFeatures[i]
                            val (kp2, desc2) = allFeatures[i + gap]
                            val m = matcher.match(desc1, desc2, kp1, kp2)
                            if (m.size < 20) {
                                Log.i("SfM", "Window pair $i-${i + gap}: only ${m.size} matches, skipped")
                                continue
                            }
                            // estimatePose RANSAC-cal szuri a matcheket (csak inlierek maradnak)
                            val (_, t) = poseEstimator.estimatePose(m)
                            if (isIdentityFallback(t)) {
                                Log.i("SfM", "Window pair $i-${i + gap}: pose failed, skipped")
                                continue
                            }
                            trackBuilder.addPairMatches(i, i + gap, m)
                            windowPairsOk++
                            Log.i("SfM", "Window pair $i-${i + gap}: ${m.size} inliers added to tracks")
                        }
                    }
                    runLog.set("window_pairs_ok", "$windowPairsOk/$windowPairsAll")
                }
                runLog.step("matching_window")

                if (!useIncremental && allPoints.isEmpty()) {
                    runLog.finish("failed: no points reconstructed")
                    runOnUiThread {
                        Toast.makeText(this, "SfM failed: no points reconstructed", Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }

                Log.i("SFM_TRACK_CLOUD", "MARKER A: reached after pair loop")

                trackBuilder.logStats()
                runLog.set("tracks", trackBuilder.getTracks().size)
                runLog.set("tracks_3plus", trackBuilder.getGoodTracks(minLength = 3).size)

                if (useIncremental) {
                    // Init par: eleg nagy bazis (>= 3 deg relativ forgas), azon belul a legtobb inlier.
                    // Ha egyik par sem eri el a 3 deg-ot, a legtobb inlieres par.
                    val initEntry = pairPoses.entries
                        .filter { it.value.angle in 3.0..25.0 }
                        .maxByOrNull { it.value.inliers }
                        ?: pairPoses.entries.maxByOrNull { it.value.inliers }

                    if (initEntry == null) {
                        runLog.finish("failed: no usable image pair")
                        runOnUiThread {
                            Toast.makeText(this, "SfM failed: no usable image pair", Toast.LENGTH_LONG).show()
                        }
                        return@Thread
                    }

                    val initA = initEntry.key
                    val init = initEntry.value
                    Log.i("SFM_INCREMENTAL", "init pair $initA-${initA + 1}: inliers=${init.inliers} relRot=${"%.1f".format(init.angle)} deg")

                    val incremental = IncrementalReconstructor(K, useIncrementalBA).reconstruct(
                        numFrames = imgs.size,
                        tracks = trackBuilder.getTracks(),
                        initFrameA = initA,
                        initFrameB = initA + 1,
                        initR = init.R,
                        initT = init.t
                    )
                    runLog.step("reconstruction")
                    runLog.detail("reconstruction.local_ba", incremental.localBAMillis)
                    incremental.finalBA?.let { runLog.detail("reconstruction.final_ba", it.millis) }

                    runLog.set("init_pair", "$initA-${initA + 1}")
                    runLog.set("registered", "${incremental.registeredFrames}/${imgs.size}")
                    runLog.set(
                        "unregistered",
                        (0 until imgs.size).filter { incremental.rotations[it] == null }
                            .joinToString(",").ifEmpty { "-" }
                    )
                    runLog.set("points_reconstructed", incremental.points.size)
                    runLog.set("final_rms_px", incremental.finalBA?.let { "%.3f".format(it.finalRms) })
                    incrementalFinalRms = incremental.finalBA?.finalRms

                    // A pozokat frame index szerint taroljuk; nem regisztralt frame = ures Mat,
                    // ezt a TrackTriangulator es a reprojekcios hiba szamitas kihagyja
                    rotations.clear()
                    translations.clear()
                    for (f in 0 until imgs.size) {
                        rotations.add(incremental.rotations[f] ?: Mat())
                        translations.add(incremental.translations[f] ?: Mat())
                    }

                    Log.i(
                        "SFM_INCREMENTAL",
                        "poses for final cloud: registered=${incremental.registeredFrames}/${imgs.size}, " +
                                "unregistered=${(0 until imgs.size).filter { incremental.rotations[it] == null }}"
                    )

                    // BA utan a finomitott pontok kozvetlenul a megjelenitett felho;
                    // linearis ujratriangulalas elvesztene a BA javitasat.
                    // Legalabb 3 kep: ugyanaz a kuszob, mint a track felhonel.
                    if (useIncrementalBA) {
                        val withTracks = incremental.cloudWithTracks(minViews = 3)
                        incrementalCloud = withTracks.map { it.first }
                        incrementalColors = withTracks.map { (_, track) -> trackColor(track, imgs) }
                        runLog.set("points_3views", incrementalCloud!!.size)
                        runLog.step("coloring")
                        Log.i(
                            "SFM_INCREMENTAL",
                            "BA cloud: ${incrementalCloud!!.size} points (>=3 views) of ${incremental.points.size}, " +
                                    "final BA rms=${incremental.finalBA?.finalRms?.let { "%.3f".format(it) }} px"
                        )
                    }
                }

                val tracks = trackBuilder.getTracks()
                val goodTracks = trackBuilder.getGoodTracks(minLength = 3)

                Log.i("SFM_TRACKS", "goodTracks len>=3=${goodTracks.size}")
                Log.i("SFM_TRACK_CLOUD", "MARKER B: before triangulation, goodTracks=${goodTracks.size}")


                val trackTriangulator = TrackTriangulator(K)

                val trackPoints = mutableListOf<Point3>()
                val trackPointTracks = mutableListOf<FeatureTrack>()
                var failedTracks = 0

                // A track felho csak akkor kell, ha nincs BA felho (regi lancolas, vagy
                // inkrementalis mod BA nelkul). Inkrementalis + BA modban a megjelenitett
                // felho a BA pontokbol all, ezert a triangulacio kimarad (futasido).
                val needTrackCloud = incrementalCloud == null
                runLog.set("track_cloud", if (needTrackCloud) "computed" else "skipped")
                if (!needTrackCloud) {
                    Log.i("SFM_TRACK_CLOUD", "Track cloud skipped: BA cloud is used for display")
                }

                for (track in if (needTrackCloud) goodTracks else emptyList()) {
                    val p: Point3? = trackTriangulator.triangulateTrack(
                        track,
                        rotations,
                        translations
                    )


                    if (p != null) {
                        trackPoints.add(p)
                        trackPointTracks.add(track)
                    } else {
                        failedTracks++
                    }
                }

                Log.i(
                    "SFM_TRACK_CLOUD",
                    "triangulated track points=${trackPoints.size}/${goodTracks.size}, failed=$failedTracks " +
                            "(angle<2 deg=${trackTriangulator.rejectedAngle}, behind=${trackTriangulator.rejectedBehind})"
                )

                val trackErrors = mutableListOf<Double>()
                val keptTrackFrameHist = mutableMapOf<String, Int>()

                for (idx in trackPoints.indices) {
                    val err = computeTrackReprojectionError(
                        point3D = trackPoints[idx],
                        track = trackPointTracks[idx],
                        rotations = rotations,
                        translations = translations,
                        K = K,
                        D = D
                    )

                    if (err.isFinite()&& err < 5.0) {
                        trackErrors.add(err)
                        val obs = trackPointTracks[idx].observations.sortedBy { it.frameIndex }
                        val key = "${obs.first().frameIndex}-${obs.last().frameIndex}"
                        keptTrackFrameHist[key] = (keptTrackFrameHist[key] ?: 0) + 1
                    }
                }

                if (trackErrors.isNotEmpty()) {
                    val sorted = trackErrors.sorted()
                    val median = sorted[sorted.size / 2]
                    val avg = trackErrors.average()
                    val max = sorted.last()

                    Log.i(
                        "SFM_TRACK_REPROJ",
                        "track reproj error: count=${trackErrors.size}, " +
                                "avg=${"%.2f".format(avg)} px, " +
                                "median=${"%.2f".format(median)} px, " +
                                "max=${"%.2f".format(max)} px"
                    )
                }

                val filteredTrackPoints = mutableListOf<Point3>()

                for (idx in trackPoints.indices) {
                    val err = computeTrackReprojectionError(
                        point3D = trackPoints[idx],
                        track = trackPointTracks[idx],
                        rotations = rotations,
                        translations = translations,
                        K = K,
                        D = D
                    )

                    if (err < 7.0) {
                        filteredTrackPoints.add(trackPoints[idx])
                    }
                }

                Log.i(
                    "SFM_TRACK_CLOUD",
                    "filtered track cloud=${filteredTrackPoints.size}/${trackPoints.size} using reproj<7px"
                )



                // Bundle adjustment - jointly optimizes all poses and 3D points
                val bundleAdjuster = BundleAdjuster(K, D)
                val useBundleAdjustment = false
                val useTrackCloud = true

                val totalObs = observations.values.sumOf { it.size }

                val badPointKeys = observations.keys.count { it < 0 || it >= allPoints.size }

                val badFrameObs = observations.values.flatten().count { (frameIdx, _) ->
                    frameIdx < 0 || frameIdx >= rotations.size
                }

                val obsCounts = observations.mapValues { it.value.size }

                Log.i("SFM_BA_INPUT", "allPoints=${allPoints.size}")
                Log.i("SFM_BA_INPUT", "rotations=${rotations.size}")
                Log.i("SFM_BA_INPUT", "translations=${translations.size}")
                Log.i("SFM_BA_INPUT", "pointsWithObs=${observations.size}")
                Log.i("SFM_BA_INPUT", "totalObs=$totalObs")

                Log.i(
                    "SFM_BA_INPUT",
                    "obsPerPoint min=${obsCounts.values.minOrNull()} " +
                            "max=${obsCounts.values.maxOrNull()} " +
                            "avg=${obsCounts.values.average()}"
                )

                Log.i("SFM_BA_INPUT", "badPointKeys=$badPointKeys badFrameObs=$badFrameObs")

                val pointsNotExactly2Obs = obsCounts.count { it.value != 2 }

                Log.i("SFM_BA_INPUT", "pointsNotExactly2Obs=$pointsNotExactly2Obs")

                if (badPointKeys != 0 || badFrameObs != 0 || pointsNotExactly2Obs != 0) {
                    Log.e("SFM_BA_INPUT", "Invalid BA input graph. Aborting before BA.")
                    runLog.finish("failed: invalid BA input graph")
                    runOnUiThread {
                        Toast.makeText(this, "Invalid BA input graph - check logs", Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }

                /*val baResult = bundleAdjuster.adjust(
                    allPoints.toMutableList(),
                    rotations,
                    translations,
                    observations
                )*/

                var finalPoints: List<Point3> = emptyList()
                var finalReprojError = -1.0

                var baResult: BundleAdjuster.BAResult? = null

                if (useBundleAdjustment) {
                    val bundleAdjuster = BundleAdjuster(K, D)

                    baResult = bundleAdjuster.adjust(
                        allPoints.toMutableList(),
                        rotations,
                        translations,
                        observations
                    )

                    Log.i(
                        "SfM",
                        "BA complete: ${baResult.points3D.size} points, " +
                                "final reprojection error=${baResult.finalReprojError}px"
                    )

                    finalPoints = baResult.points3D
                    finalReprojError = baResult.finalReprojError
                } else {
                    Log.i("SfM", "BA disabled for first validation run")

                    finalPoints = if (useTrackCloud) {
                        Log.i("SFM_TRACK_CLOUD", "Using track cloud for display: ${trackPoints.size} points")
                        trackPoints.toList()
                        filteredTrackPoints
                    } else {
                        Log.i("SFM_TRACK_CLOUD", "Using old pairwise cloud for display: ${allPoints.size} points")
                        allPoints.toList()
                    }

                    finalReprojError = -1.0
                }

                // Track felho (TrackTriangulator, reprojekcios statisztika); inkrementalis + BA
                // modban kimarad, ilyenkor ez a lepes ~0 ms
                runLog.step("legacy_track_cloud")

                // Szin csak a BA felhohoz van (a pontok trackjeibol)
                var finalColors: List<FloatArray>? = null

                incrementalCloud?.let {
                    Log.i("SFM_TRACK_CLOUD", "Using BA cloud for display: ${it.size} points")
                    finalPoints = it
                    finalColors = incrementalColors
                }

                /*Log.i("SfM", "BA complete: ${baResult.points3D.size} points, " +
                        "final reprojection error=${baResult.finalReprojError}px")

                Log.i("SfM", "Pre-BA: ${allPoints.size} pts, " +
                        "observations=${observations.size}, frames=${rotations.size}")
                Log.i("SfM", "Post-BA: ${baResult.points3D.size} pts")

                // Warn if BA result looks wrong
                if (baResult.finalReprojError > 5.0) {
                    Log.w("SfM", "High reprojection error after BA (${baResult.finalReprojError}px) " +
                            "- consider more images with better baseline")
                }*/

                // Statistical outlier removal then normalize for display
                //val cleaned = removeStatisticalOutliers(finalPoints)
                //val normalized = normalizePointCloud(cleaned)
                // finalPoints mar a reprojekcios hibaval szurt pontok; a normalizalas
                // a legtavolabbi pontra skalaz, ezert elotte a kiugro pontokat ki kell venni
                // Indexekkel szurunk, hogy a szinek a pontokhoz igazodva maradjanak
                val kept = statisticalInlierIndices(finalPoints)
                val cleaned = kept.map { finalPoints[it] }
                val cleanedColors = finalColors?.let { c -> kept.map { c[it] } }
                val normalized = normalizePointCloud(cleaned)

                Log.i("SFM_FINAL_INPUT", "finalPoints before cleanup=${finalPoints.size}")
                Log.i("SFM_FINAL_INPUT", "normalized=${normalized.size}")

                Log.i("SfM", "Post-outlier: ${cleaned.size} pts")
                Log.i("SfM", "Post-normalize: ${normalized.size} pts")

                Log.i("SfM", "Final cloud: ${normalized.size} points " +
                        "(after outlier removal from ${baResult?.points3D?.size})")


                reconstructedCloud      = normalized
                reconstructedColors     = cleanedColors
                PointCloudHolder.points = normalized
                PointCloudHolder.colors = cleanedColors
                Log.i("SfM", "Point colors: ${if (cleanedColors != null) "yes" else "no"}")
                runLog.step("outlier_filter")
                runLog.set("points_displayed", normalized.size)
                runLog.finish("ok")

                // Inkrementalis modban a vegso BA RMS-e, a regi BA agban a baResult hibaja;
                // ha egyik sincs, a sor kimarad ("null" helyett)
                val toastReprojError = if (useIncremental) incrementalFinalRms else baResult?.finalReprojError
                val toastText = "SfM complete: ${normalized.size} points" +
                        (toastReprojError?.let { "\nReprojection error: ${"%.2f".format(it)}px" } ?: "")
                runOnUiThread {
                    Toast.makeText(this, toastText, Toast.LENGTH_LONG).show()
                }


            } catch (e: Exception) {
                Log.e("SfM", "SfM failed", e)
                runLog.finish("failed: ${e.javaClass.simpleName}")
                runOnUiThread {
                    Toast.makeText(this, "SfM failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    // Uses the features already extracted for each image
    private fun findBestInitialPair(
        imgs: List<Mat>,
        allFeatures: List<Pair<org.opencv.core.MatOfKeyPoint, Mat>>,
        matcher: FeatureMatcher
    ): Int {
        var bestIndex = 0
        var bestScore = 0.0

        for (i in 0 until imgs.size - 1) {
            val (kp1, d1) = allFeatures[i]
            val (kp2, d2) = allFeatures[i + 1]

            val matches = matcher.match(d1, d2, kp1, kp2)

            DebugVisualizer.saveMatchesImage(
                this, imgs[i], imgs[i+1], kp1, kp2,
                matches.toListOfPairs(), "pair_${i}_${i+1}"
            )

            if (matches.size < 12) break//continue

            val (pts1, pts2) = matches.getMatchedPoints()
            var sumDisp = 0.0
            for (k in pts1.indices) {
                sumDisp += Math.hypot(pts1[k].x - pts2[k].x, pts1[k].y - pts2[k].y)
            }
            val avgDisp = sumDisp / pts1.size
            val score   = matches.size * avgDisp

            Log.i("SfM", "Pair $i score=${"%.1f".format(score)} " +
                    "(matches=${matches.size}, avgDisp=${"%.1f".format(avgDisp)}px)")

            if (score > bestScore) {
                bestScore = score
                bestIndex = i
            }
        }

        Log.i("SfM", "Best pair: $bestIndex (score=${"%.1f".format(bestScore)})")
        return bestIndex
    }

    // Accepted translation norm: 0.0001..50.0 (small object scanning).
    private fun translationIsValid(t: Mat): Boolean {
        if (t.empty()) return false
        val tx = t.get(0, 0)[0]
        val ty = t.get(1, 0)[0]
        val tz = t.get(2, 0)[0]

        //return !tx.isNaN() && !ty.isNaN() && !tz.isNaN()

        if (tx.isNaN() || ty.isNaN() || tz.isNaN()) return false

        val mag = Math.sqrt(tx*tx + ty*ty + tz*tz)

        if (mag !in 0.0001..50.0) {
            Log.w("SfM", "Translation magnitude out of range: ${"%.5f".format(mag)}")
            return false
        }
        return true
    }

    private fun normalizePointCloud(points: List<Point3>): List<Point3> {
        if (points.isEmpty()) return points

        var cx = 0.0; var cy = 0.0; var cz = 0.0
        for (p in points) { cx += p.x; cy += p.y; cz += p.z }
        cx /= points.size; cy /= points.size; cz /= points.size

        val centered = points.map { p -> Point3(p.x - cx, p.y - cy, p.z - cz) }

        var maxDist = 0.0
        for (p in centered) {
            val d = Math.sqrt(p.x*p.x + p.y*p.y + p.z*p.z)
            if (d > maxDist) maxDist = d
        }

        if (maxDist < 1e-9) return centered
        val scale = 1.0 / maxDist
        return centered.map { p -> Point3(p.x*scale, p.y*scale, p.z*scale) }
    }

    // Resize to 1200px max - must match CameraCalibrator.TARGET_SIZE exactly
    private fun resizeForSfM(src: Mat): Mat {
        val maxDim = CameraCalibrator.TARGET_SIZE
        val w = src.width().toDouble()
        val h = src.height().toDouble()
        val scale = maxDim / max(w, h)
        if (scale >= 1.0) return src.clone()
        val dst = Mat()
        Imgproc.resize(src, dst, Size(w * scale, h * scale))
        return dst
    }

    // Export, image loading and helpers

    private fun exportPointCloud() {
        if (reconstructedCloud == null) {
            Toast.makeText(this, "No point cloud to export!", Toast.LENGTH_SHORT).show()
            return
        }
        val file = PointCloudExporter.exportPLY(this, reconstructedCloud!!, reconstructedColors)
        Toast.makeText(this, "Saved to:\n${file?.absolutePath}", Toast.LENGTH_LONG).show()
    }

    private fun clearGallery() {
        val dir = getExternalFilesDir("Pictures")
        dir?.listFiles()?.forEach { it.delete() }
        savedImages.clear()
        // Uj kepsorozat: a kovetkezo elso kep ujra rogziti a fokuszt/expoziciot
        CaptureLock.reset()
        Toast.makeText(this, "Gallery cleared!", Toast.LENGTH_LONG).show()
    }

    /*private fun uriToMat(uri: Uri): Mat {
        val input = contentResolver.openInputStream(uri)
        val bytes = input!!.readBytes()
        val buf   = Mat(1, bytes.size, CvType.CV_8UC1)
        buf.put(0, 0, bytes)
        return Imgcodecs.imdecode(buf, Imgcodecs.IMREAD_COLOR)
    }*/
    private fun uriToMat(uri: Uri): Mat {
        val input = contentResolver.openInputStream(uri)!!
        val bytes = input.readBytes()
        input.close()

        val buf = Mat(1, bytes.size, CvType.CV_8UC1)
        buf.put(0, 0, bytes)
        val mat = Imgcodecs.imdecode(buf, Imgcodecs.IMREAD_COLOR)

        // Read EXIF orientation and rotate accordingly
        val exifInput = contentResolver.openInputStream(uri)!!
        val exif = androidx.exifinterface.media.ExifInterface(exifInput)
        exifInput.close()

        val orientation = exif.getAttributeInt(
            androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
            androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
        )

        val rotated = when (orientation) {
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90  -> {
                val dst = Mat()
                Core.rotate(mat, dst, Core.ROTATE_90_CLOCKWISE)
                dst
            }
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> {
                val dst = Mat()
                Core.rotate(mat, dst, Core.ROTATE_180)
                dst
            }
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> {
                val dst = Mat()
                Core.rotate(mat, dst, Core.ROTATE_90_COUNTERCLOCKWISE)
                dst
            }
            else -> mat
        }

        Log.i("SFM_SIZE", "uriToMat: ${rotated.cols()}x${rotated.rows()} orientation=$orientation")
        return rotated
    }

    private fun showSfMResult() {
        val cloud = reconstructedCloud
        if (cloud == null || cloud.isEmpty()) {
            Toast.makeText(this, "No point cloud to display.", Toast.LENGTH_SHORT).show()
            return
        }
        PointCloudHolder.points = cloud
        PointCloudHolder.colors = reconstructedColors
        startActivity(Intent(this, PointCloudActivity::class.java))
    }

    private fun testImagePaths() {
        val paths = StorageUtils.getAllImageFilePaths(this)
        Toast.makeText(this, "Found ${paths.size} images\n${nativeTest()}", Toast.LENGTH_LONG).show()
    }

    private fun createImageFile(): File {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val storageDir = getExternalFilesDir("Pictures")
        return File(storageDir, "IMG_$timestamp.jpg")
    }

    private fun openCamera() {
        val imageFile = createImageFile()
        latestPhotoUri = FileProvider.getUriForFile(this, "${packageName}.provider", imageFile)
        val cameraIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        cameraIntent.putExtra(MediaStore.EXTRA_OUTPUT, latestPhotoUri)
        cameraLauncher.launch(cameraIntent)
    }

    private fun checkCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED

    private fun requestCameraPermission() {
        ActivityCompat.requestPermissions(
            this, arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION_CODE
        )
    }

    override fun onRequestPermissionsResult(req: Int, p: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(req, p, g)
        /*if (req == CAMERA_PERMISSION_CODE && g.isNotEmpty() &&
            g[0] == PackageManager.PERMISSION_GRANTED) openCamera()*/
        if (req == CAMERA_PERMISSION_CODE && g.isNotEmpty() &&
            g[0] == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Camera permission granted. Press Open Camera again.", Toast.LENGTH_SHORT).show()
        }
    }

    // A track pontjanak szine: a megfigyelesek pixelszineinek atlaga (BGR kep -> RGB 0..1).
    // Torzitas eseten a track pontok torzitasmentesitettek, ez nehany pixel eltolast jelenthet.
    private fun trackColor(track: FeatureTrack, imgs: List<Mat>): FloatArray {
        var r = 0.0; var g = 0.0; var b = 0.0
        var n = 0
        for (o in track.observations) {
            val img = imgs.getOrNull(o.frameIndex) ?: continue
            val x = Math.round(o.point2D.x).toInt()
            val y = Math.round(o.point2D.y).toInt()
            if (x < 0 || y < 0 || x >= img.cols() || y >= img.rows()) continue
            val px = img.get(y, x) ?: continue
            if (px.size < 3) continue
            b += px[0]; g += px[1]; r += px[2]
            n++
        }
        if (n == 0) return floatArrayOf(0.5f, 0.5f, 0.5f)
        return floatArrayOf((r / n / 255.0).toFloat(), (g / n / 255.0).toFloat(), (b / n / 255.0).toFloat())
    }

    // Statisztikai kiugro-szures; a megtartott pontok indexeit adja vissza,
    // igy a pontokhoz tartozo adatok (pl. szin) is szurhetok ugyanugy
    private fun statisticalInlierIndices(points: List<Point3>, neighbors: Int = 20, stdRatio: Double = 2.0): List<Int> {
        val n = points.size
        if (n < neighbors + 1) return points.indices.toList()

        // Pontonkent a k legkozelebbi szomszed atlagos tavolsaga.
        // Korabban ez O(n^2) volt (minden pontra az osszes tavolsag kiszamitasa es rendezese).
        // Most egyenletes racson keresunk, gyurunkent tagulva: a racs kivulrol meg nem
        // latogatott cellainak pontjai legalabb r * cell tavolsagra vannak, igy ha a k-adik
        // talalat ennel kozelebb van, a k legkozelebbi szomszed biztosan megvan.
        // Az eredmeny pontosan ugyanaz, mint a teljes kereses.
        val xs = DoubleArray(n) { points[it].x }
        val ys = DoubleArray(n) { points[it].y }
        val zs = DoubleArray(n) { points[it].z }
        val minX = xs.min(); val minY = ys.min(); val minZ = zs.min()
        val extX = xs.max() - minX; val extY = ys.max() - minY; val extZ = zs.max() - minZ
        val ext = maxOf(extX, extY, extZ)
        if (ext < 1e-12) return points.indices.toList()

        // Cellameret: egyenletes eloszlasnal kb. 'neighbors' pont jutna egy cellara
        val vol = maxOf(extX, ext * 1e-3) * maxOf(extY, ext * 1e-3) * maxOf(extZ, ext * 1e-3)
        val cell = maxOf(Math.cbrt(vol * neighbors / n), ext * 1e-4)
        val maxIdx = (ext / cell).toInt() + 1

        fun idx(v: Double, min: Double) = ((v - min) / cell).toInt()
        fun key(ix: Int, iy: Int, iz: Int): Long =
            (ix.toLong() shl 42) or (iy.toLong() shl 21) or iz.toLong()

        val grid = HashMap<Long, MutableList<Int>>()
        for (i in 0 until n) {
            grid.getOrPut(key(idx(xs[i], minX), idx(ys[i], minY), idx(zs[i], minZ))) { mutableListOf() }.add(i)
        }

        val meanDists = DoubleArray(n)
        val cand = ArrayList<Double>()
        for (i in 0 until n) {
            val cx = idx(xs[i], minX); val cy = idx(ys[i], minY); val cz = idx(zs[i], minZ)
            cand.clear()
            var r = 0
            while (true) {
                // Az r-edik gyuru (Chebyshev-tavolsag pontosan r) cellai
                for (dx in -r..r) for (dy in -r..r) for (dz in -r..r) {
                    if (maxOf(Math.abs(dx), Math.abs(dy), Math.abs(dz)) != r) continue
                    val list = grid[key(cx + dx, cy + dy, cz + dz)] ?: continue
                    for (j in list) {
                        if (j == i) continue
                        val ddx = xs[i] - xs[j]; val ddy = ys[i] - ys[j]; val ddz = zs[i] - zs[j]
                        cand.add(Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz))
                    }
                }
                if (cand.size >= neighbors) {
                    cand.sort()
                    if (cand[neighbors - 1] <= r * cell || r > maxIdx) break
                } else if (r > maxIdx) {
                    break
                }
                r++
            }
            meanDists[i] = cand.take(neighbors).average()
        }

        val globalMean = meanDists.average()
        val globalStd  = Math.sqrt(meanDists.map { (it - globalMean) * (it - globalMean) }.average())
        val threshold  = globalMean + stdRatio * globalStd

        val kept = points.indices.filter { meanDists[it] < threshold }
        Log.i("SfM", "Outlier removal: ${points.size} -> ${kept.size} points")
        return kept
    }

    // PoseEstimator hiba eseten t = 0 vektort ad vissza (identity fallback)
    private fun isIdentityFallback(t: Mat): Boolean {
        val tx = t.get(0, 0)[0]
        val ty = t.get(1, 0)[0]
        val tz = t.get(2, 0)[0]
        return Math.sqrt(tx * tx + ty * ty + tz * tz) < 1e-9
    }

    private fun rotationAngleDeg(R: Mat): Double {
        // Rotation angle = arccos((trace(R) - 1) / 2)
        val trace = R.get(0,0)[0] + R.get(1,1)[0] + R.get(2,2)[0]
        val cosAngle = (trace - 1.0) / 2.0
        return Math.toDegrees(Math.acos(cosAngle.coerceIn(-1.0, 1.0)))
    }

    private fun saveSession() {
        try {
            if (savedImages.isEmpty()) {
                Toast.makeText(this, "No images to save!", Toast.LENGTH_SHORT).show()
                return
            }
            val dir = getExternalFilesDir("Sessions")
            dir?.mkdirs()
            val file = File(dir, "last_session.txt")
            file.writeText(savedImages.joinToString("\n") { it.toString() })
            Toast.makeText(this, "Session saved: ${savedImages.size} images", Toast.LENGTH_SHORT).show()
            savedImages.forEachIndexed { i, uri ->
                Log.i("SESSION", "save[$i] uri=$uri scheme=${uri.scheme} path=${uri.path}")
            }
            Log.i("SESSION", "Saved ${savedImages.size} URIs to ${file.absolutePath}")
        } catch (e: Exception) {
            Log.e("SESSION", "Save failed", e)
            Toast.makeText(this, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun loadSession() {
        try {
            val file = File(getExternalFilesDir("Sessions"), "last_session.txt")
            if (!file.exists()) {
                Toast.makeText(this, "No saved session found", Toast.LENGTH_SHORT).show()
                return
            }

            savedImages.clear()
            var loaded = 0
            var skipped = 0

            file.readLines()
                .filter { it.isNotBlank() }
                .forEach { line ->
                    try {
                        val uri = Uri.parse(line)

                        val canOpen = try {
                            contentResolver.openInputStream(uri)?.use { true } ?: false
                        } catch (e: Exception) {
                            false
                        }

                        if (canOpen) {
                            savedImages.add(uri)
                            loaded++
                            Log.i("SESSION", "Loaded URI: $uri")
                        } else {
                            Log.w("SESSION", "Skipping unreadable URI: $line")
                            skipped++
                        }
                    } catch (e: Exception) {
                        Log.w("SESSION", "Failed to parse URI: $line", e)
                        skipped++
                    }
                }

            val msg = if (skipped > 0)
                "Loaded $loaded images ($skipped unreadable)"
            else
                "Loaded $loaded images"

            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            Log.i("SESSION", "Loaded $loaded URIs, skipped $skipped")
        } catch (e: Exception) {
            Log.e("SESSION", "Load failed", e)
            Toast.makeText(this, "Load failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // Ideiglenes teszt: assets/test_images kepeit a cache-be masolja, es betolti
    // a galeriaba (fajlnev szerinti sorrendben), mintha a kamerabol jottek volna
    private fun loadTestImages() {
        try {
            val names = assets.list("test_images")
                ?.filter { it.endsWith(".jpg", ignoreCase = true) }
                ?.sorted()
                .orEmpty()

            if (names.isEmpty()) {
                Toast.makeText(this, "No test images in assets/test_images", Toast.LENGTH_SHORT).show()
                return
            }

            val dir = File(cacheDir, "test_images")
            dir.mkdirs()

            savedImages.clear()
            for (name in names) {
                val out = File(dir, name)
                if (!out.exists()) {
                    assets.open("test_images/$name").use { input ->
                        out.outputStream().use { input.copyTo(it) }
                    }
                }
                savedImages.add(Uri.fromFile(out))
            }

            Log.i("SESSION", "Loaded ${names.size} test images: $names")
            Toast.makeText(this, "Loaded ${names.size} test images", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Log.e("SESSION", "Test image load failed", e)
            Toast.makeText(this, "Test image load failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun filterMatchesByMotionConsistency(
        matchSet: MatchSet,
        maxDeviationMultiplier: Double = 2.5
    ) {
        val (pts1, pts2) = matchSet.getMatchedPoints()

        if (pts1.size < 10 || pts1.size != pts2.size) return

        val dxs = pts1.indices.map { i -> pts2[i].x - pts1[i].x }
        val dys = pts1.indices.map { i -> pts2[i].y - pts1[i].y }

        fun median(values: List<Double>): Double {
            val sorted = values.sorted()
            return sorted[sorted.size / 2]
        }

        val medDx = median(dxs)
        val medDy = median(dys)

        val deviations = pts1.indices.map { i ->
            val ddx = dxs[i] - medDx
            val ddy = dys[i] - medDy
            Math.hypot(ddx, ddy)
        }

        val medDev = median(deviations)
        val threshold = maxOf(8.0, medDev * maxDeviationMultiplier)

        val kept1 = ArrayList<Point>()
        val kept2 = ArrayList<Point>()

        for (i in pts1.indices) {
            val ddx = dxs[i] - medDx
            val ddy = dys[i] - medDy
            val dev = Math.hypot(ddx, ddy)

            if (dev <= threshold) {
                kept1.add(pts1[i])
                kept2.add(pts2[i])
            }
        }

        Log.i(
            "SFM_MATCH_FILTER",
            "motion consistency: kept=${kept1.size}/${pts1.size}, " +
                    "medDx=${"%.1f".format(medDx)}, medDy=${"%.1f".format(medDy)}, " +
                    "threshold=${"%.1f".format(threshold)}"
        )

        matchSet.replaceMatches(kept1, kept2)
    }
    private fun filterMatchesByVerticalDisparity(
        matchSet: MatchSet,
        maxDyPx: Double = 8.0
    ) {
        val (pts1, pts2) = matchSet.getMatchedPoints()

        if (pts1.size != pts2.size) return

        val kept1 = ArrayList<Point>()
        val kept2 = ArrayList<Point>()

        for (i in pts1.indices) {
            val dy = Math.abs(pts2[i].y - pts1[i].y)

            if (dy <= maxDyPx) {
                kept1.add(pts1[i])
                kept2.add(pts2[i])
            }
        }

        Log.i(
            "SFM_MATCH_FILTER",
            "vertical disparity: kept=${kept1.size}/${pts1.size}, maxDy=$maxDyPx"
        )

        matchSet.replaceMatches(kept1, kept2)
    }

    private fun computeTrackReprojectionError(
        point3D: Point3,
        track: FeatureTrack,
        rotations: List<Mat>,
        translations: List<Mat>,
        K: Mat,
        D: Mat
    ): Double {
        val errors = mutableListOf<Double>()

        for (obs in track.observations) {
            val frameIdx = obs.frameIndex

            if (frameIdx !in rotations.indices || frameIdx !in translations.indices) {
                continue
            }

            val R = rotations[frameIdx]
            val t = translations[frameIdx]

            if (R.empty() || t.empty()) continue

            val rvec = Mat()
            val objectPoints = MatOfPoint3f(point3D)
            val projected = MatOfPoint2f()

            val distCoeffs = MatOfDouble()
            D.convertTo(distCoeffs, CvType.CV_64F)

            try {
                Calib3d.Rodrigues(R, rvec)

                Calib3d.projectPoints(
                    objectPoints,
                    rvec,
                    t,
                    K,
                    distCoeffs,
                    projected
                )

                val p = projected.toArray().firstOrNull() ?: continue

                val dx = p.x - obs.point2D.x
                val dy = p.y - obs.point2D.y
                val err = Math.hypot(dx, dy)

                if (err.isFinite()) {
                    errors.add(err)
                }
            } catch (e: Exception) {
                Log.w("SFM_TRACK_REPROJ", "Projection failed: ${e.message}")
            } finally {
                rvec.release()
                objectPoints.release()
                projected.release()
            }
        }

        if (errors.isEmpty()) return Double.MAX_VALUE

        return errors.average()
    }

}