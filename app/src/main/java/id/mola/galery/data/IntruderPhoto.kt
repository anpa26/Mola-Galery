package id.mola.galery.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object MolaIntruderPhoto {
    private fun prefs(context: Context) =
        context.getSharedPreferences("mola", Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean =
        MolaCode.hasCode(context) &&
            prefs(context).getBoolean("mola_intruder_photo", false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean("mola_intruder_photo", enabled)
            .putInt("mola_intruder_wrong_count", 0)
            .apply()
    }

    fun frontAndBack(context: Context): Boolean =
        prefs(context).getBoolean("mola_intruder_front_back", false)

    fun setFrontAndBack(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("mola_intruder_front_back", value).apply()
    }

    fun wrongAttempts(context: Context): Int =
        prefs(context).getInt("mola_intruder_attempts", 1).coerceIn(1, 3)

    fun setWrongAttempts(context: Context, value: Int) {
        prefs(context).edit()
            .putInt("mola_intruder_attempts", value.coerceIn(1, 3))
            .putInt("mola_intruder_wrong_count", 0)
            .apply()
    }

    fun hasCameraPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

    fun onCorrectCode(context: Context) {
        prefs(context).edit().putInt("mola_intruder_wrong_count", 0).apply()
    }

    fun onWrongCode(context: Context) {
        if (!enabled(context) || !hasCameraPermission(context)) return
        val count = prefs(context).getInt("mola_intruder_wrong_count", 0) + 1
        if (count < wrongAttempts(context)) {
            prefs(context).edit().putInt("mola_intruder_wrong_count", count).apply()
            return
        }
        prefs(context).edit().putInt("mola_intruder_wrong_count", 0).apply()
        val appContext = context.applicationContext
        val both = frontAndBack(context)
        Thread {
            capture(appContext, CameraCharacteristics.LENS_FACING_FRONT, "front")
            if (both) {
                capture(appContext, CameraCharacteristics.LENS_FACING_BACK, "back")
            }
            prune(appContext)
        }.start()
    }

    fun photoDir(context: Context): File =
        File(context.filesDir, "intruder_photos").apply {
            mkdirs()
            runCatching { File(this, ".nomedia").createNewFile() }
        }

    fun photos(context: Context): List<File> =
        photoDir(context).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".jpg") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun deleteAll(context: Context) {
        photos(context).forEach { it.delete() }
    }

    private fun prune(context: Context) {
        photos(context).drop(50).forEach { it.delete() }
    }

    private fun capture(context: Context, facing: Int, label: String) {
        runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.LENS_FACING) == facing
            } ?: return
            val characteristics = manager.getCameraCharacteristics(cameraId)
            val sizes = characteristics
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?.getOutputSizes(ImageFormat.JPEG)
                ?.toList()
                .orEmpty()
            val size = sizes.filter { it.width >= 640 }
                .minByOrNull { it.width * it.height }
                ?: sizes.maxByOrNull { it.width * it.height }
                ?: return
            val thread = HandlerThread("mola-intruder-photo").apply { start() }
            val handler = Handler(thread.looper)
            val reader = ImageReader.newInstance(
                size.width,
                size.height,
                ImageFormat.JPEG,
                1
            )
            val done = CountDownLatch(1)
            var device: CameraDevice? = null
            var session: CameraCaptureSession? = null
            try {
                reader.setOnImageAvailableListener({ imageReader ->
                    runCatching {
                        imageReader.acquireLatestImage()?.use { image ->
                            val buffer = image.planes[0].buffer
                            val bytes = ByteArray(buffer.remaining())
                            buffer.get(bytes)
                            val file = File(
                                photoDir(context),
                                "intruder_${System.currentTimeMillis()}_$label.jpg"
                            )
                            file.writeBytes(bytes)
                        }
                    }
                    done.countDown()
                }, handler)
                manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        device = camera
                        runCatching {
                            camera.createCaptureSession(
                                listOf(reader.surface),
                                object : CameraCaptureSession.StateCallback() {
                                    override fun onConfigured(
                                        captureSession: CameraCaptureSession
                                    ) {
                                        session = captureSession
                                        runCatching {
                                            val request = camera.createCaptureRequest(
                                                CameraDevice.TEMPLATE_STILL_CAPTURE
                                            ).apply {
                                                addTarget(reader.surface)
                                                set(
                                                    CaptureRequest.JPEG_ORIENTATION,
                                                    characteristics.get(
                                                        CameraCharacteristics.SENSOR_ORIENTATION
                                                    ) ?: 0
                                                )
                                            }
                                            captureSession.capture(request.build(), null, handler)
                                        }.onFailure { done.countDown() }
                                    }

                                    override fun onConfigureFailed(
                                        captureSession: CameraCaptureSession
                                    ) {
                                        done.countDown()
                                    }
                                },
                                handler
                            )
                        }.onFailure { done.countDown() }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        done.countDown()
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        done.countDown()
                    }
                }, handler)
                done.await(6, TimeUnit.SECONDS)
            } finally {
                runCatching { session?.close() }
                runCatching { device?.close() }
                runCatching { reader.close() }
                thread.quitSafely()
            }
        }
    }
}
