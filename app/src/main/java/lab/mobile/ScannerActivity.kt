@file:Suppress("DEPRECATION")
package lab.mobile

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Camera
import android.os.Bundle
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

class ScannerActivity : Activity(), SurfaceHolder.Callback {
    private var camera: Camera? = null
    private lateinit var preview: SurfaceView
    private val decoder = QRCodeReader()
    private var active = false
    // Kamera önizlemesini hazırlar ve gerekirse kullanıcıdan kamera izni ister.
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(TextView(this).apply { text = intent.getStringExtra("durum"); textSize = 16f })
        column.addView(TextView(this).apply { text = "Ekipmanın QR kodunu kameraya göster"; textSize = 20f })
        preview = SurfaceView(this)
        preview.holder.addCallback(this)
        column.addView(preview)
        setContentView(column)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
    }
    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code,permissions,results)
        if (code == 1 && results.firstOrNull() == PackageManager.PERMISSION_GRANTED) startPreview()
        else { Toast.makeText(this,"Tarama için kamera izni gerekli.",Toast.LENGTH_LONG).show(); finish() }
    }
    override fun onResume() { super.onResume(); active = true; startPreview() }
    // Tarama ekranından ayrılınca kamerayı serbest bırakır.
    override fun onPause() { active = false; release(); super.onPause() }
    override fun surfaceCreated(holder: SurfaceHolder) = startPreview()
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) = Unit
    override fun surfaceDestroyed(holder: SurfaceHolder) = release()

    // İzin ve görüntü alanı hazırsa kamerayı açar. ZXing bir QR kodu okuyunca metni forma döndürür.
    private fun startPreview() {
        if (!active || camera != null || !preview.holder.surface.isValid ||
            checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        try {
            val info = Camera.CameraInfo()
            val ids = 0 until Camera.getNumberOfCameras()
            val id = ids.firstOrNull { Camera.getCameraInfo(it,info); info.facing == Camera.CameraInfo.CAMERA_FACING_BACK }
                ?: ids.first()
            Camera.getCameraInfo(id,info)
            val cam = Camera.open(id)
            camera = cam
            val angle = windowManager.defaultDisplay.rotation * 90
            cam.setDisplayOrientation(if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK)
                (info.orientation - angle + 360) % 360 else (360 - (info.orientation + angle) % 360) % 360)
            val params = cam.parameters
            if ("continuous-picture" in params.supportedFocusModes.orEmpty()) {
                params.focusMode = "continuous-picture"
                cam.parameters = params
            }
            val size = cam.parameters.previewSize
            cam.setPreviewDisplay(preview.holder)
            cam.setPreviewCallback { bytes, _ ->
                if (bytes != null && !isFinishing) {
                    val source = PlanarYUVLuminanceSource(bytes,size.width,size.height,0,0,size.width,size.height,false)
                    try {
                        val result = decoder.decode(BinaryBitmap(HybridBinarizer(source)))
                        setResult(RESULT_OK,Intent().putExtra("qr",result.text))
                        finish()
                    } catch (_: ReaderException) {
                        // QR kodu bu kareye tam sığmamış olabilir. Sonraki karede tekrar denenir.
                    } finally { decoder.reset() }
                }
            }
            cam.startPreview()
        } catch (_: Exception) {
            release()
            Toast.makeText(this,"Kamera açılamadı. Emülatörde QR metnini elle girebilirsin.",Toast.LENGTH_LONG).show()
            finish()
        }
    }
    // Yeni karelerin gelmesini durdurur ve kamerayı başka uygulamaların kullanımına açar.
    private fun release() {
        camera?.apply { setPreviewCallback(null); release() }
        camera = null
    }
}
