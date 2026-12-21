package com.seen.jeoc.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * V7.2 — กล้องสังเกตการณ์ทางแสง (EO): ยืนยันด้วยตา + หาทิศ
 * ภาพสดจากกล้องหลัง + เส้นเล็ง + ทิศ (เข็มทิศ) + มุมเงย + ถ่ายภาพหลักฐาน
 * รับภาพอย่างเดียว ไม่ส่งคลื่น · เตือนความเป็นส่วนตัว: ใช้สังเกตอากาศยาน ไม่ถ่ายบุคคล
 */
@Composable
fun CameraEoScreen() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current

    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    var az by remember { mutableStateOf(0f) }
    var el by remember { mutableStateOf(0f) }
    DisposableEffect(granted) {
        if (!granted) return@DisposableEffect onDispose { }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val rv = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val rm = FloatArray(9); val rm2 = FloatArray(9); val o = FloatArray(3)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rm, e.values)
                SensorManager.remapCoordinateSystem(rm, SensorManager.AXIS_X, SensorManager.AXIS_Z, rm2)
                SensorManager.getOrientation(rm2, o)
                az = ((Math.toDegrees(o[0].toDouble()).toFloat()) + 360f) % 360f
                el = Math.toDegrees(o[1].toDouble()).toFloat()
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (rv != null) sm.registerListener(l, rv, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(l) }
    }

    val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    var status by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { runCatching { ProcessCameraProvider.getInstance(ctx).get().unbindAll() } }
    }

    fun dir8(a: Float): String {
        val names = listOf("เหนือ", "ตอน.อ.", "ตะวันออก", "ต.อ.ต.", "ใต้", "ต.ต.ต.", "ตะวันตก", "ตอน.ต.")
        return names[(((a + 22.5f) / 45f).toInt()) % 8]
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (!granted) {
            Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Ic(Ico.cam, pal.dim, 48.dp)
                Spacer(Modifier.size(14.dp))
                Text("ต้องอนุญาตกล้องก่อนใช้งานจุดสังเกตการณ์", color = Color.White, fontSize = 14.sp)
                Spacer(Modifier.size(14.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(pal.accent).clickable { launcher.launch(Manifest.permission.CAMERA) }.padding(horizontal = 18.dp, vertical = 12.dp),
                ) { Text("อนุญาตกล้อง", color = pal.onAccent, fontWeight = FontWeight.Bold) }
            }
            return@Box
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                val pv = PreviewView(c)
                pv.scaleType = PreviewView.ScaleType.FILL_CENTER
                val future = ProcessCameraProvider.getInstance(c)
                future.addListener({
                    runCatching {
                        val provider = future.get()
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                        provider.unbindAll()
                        provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
                    }
                }, ContextCompat.getMainExecutor(c))
                pv
            },
        )

        // เส้นเล็งกลางจอ
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f; val cy = size.height / 2f
            val col = Color(0xFFD4AF61)
            val r = 30.dp.toPx()
            drawCircle(col, r, center = Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
            val g = 12.dp.toPx(); val arm = 26.dp.toPx()
            drawLine(col, Offset(cx - r - arm, cy), Offset(cx - g, cy), 1.5.dp.toPx())
            drawLine(col, Offset(cx + g, cy), Offset(cx + r + arm, cy), 1.5.dp.toPx())
            drawLine(col, Offset(cx, cy - r - arm), Offset(cx, cy - g), 1.5.dp.toPx())
            drawLine(col, Offset(cx, cy + g), Offset(cx, cy + r + arm), 1.5.dp.toPx())
            drawCircle(col, 2.dp.toPx(), center = Offset(cx, cy))
        }

        // ข้อมูลมุม/ทิศ ซ้ายบน
        Column(Modifier.align(Alignment.TopStart).padding(12.dp)) {
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xCC08090D)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("ทิศ %03d° · %s".format(az.toInt(), dir8(az)), color = Color(0xFFF5E8C8), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("มุมเงย %+d° (เข็มทิศแม่เหล็ก)".format(el.toInt()), color = Color(0xFFCBD2DC), fontSize = 11.sp)
                }
            }
            Spacer(Modifier.size(8.dp))
            Row(
                Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x33D4AF61)).border(1.dp, Color(0x66D4AF61), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ic(Ico.warn, Color(0xFFD4AF61), 15.dp)
                Spacer(Modifier.width(7.dp))
                Text("ใช้สังเกตอากาศยาน — ไม่ถ่ายบุคคล · ภาพที่มีคนทำตามระเบียบหน่วย", color = Color(0xFFE6D9B6), fontSize = 10.5.sp)
            }
        }

        // ปุ่มถ่ายภาพ ล่างกลาง
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            status?.let {
                Text(it, color = Color.White, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xCC08090D)).padding(horizontal = 10.dp, vertical = 5.dp))
                Spacer(Modifier.size(10.dp))
            }
            Box(
                Modifier.size(70.dp).clip(CircleShape).background(Color(0x22FFFFFF)).border(3.dp, Color(0xFFD4AF61), CircleShape)
                    .clickable {
                        val base = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                        val folder = File(base, "sightings").apply { mkdirs() }
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                        val file = File(folder, "EO_%s_az%03d_el%+03d.jpg".format(stamp, az.toInt(), el.toInt()))
                        val opts = ImageCapture.OutputFileOptions.Builder(file).build()
                        imageCapture.takePicture(opts, ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(r: ImageCapture.OutputFileResults) { status = "บันทึกภาพการพบเห็น · ทิศ %03d° · %s".format(az.toInt(), file.name) }
                            override fun onError(e: ImageCaptureException) { status = "ถ่ายไม่สำเร็จ: ${e.message}" }
                        })
                    },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(54.dp).clip(CircleShape).background(Color.White)) }
            Spacer(Modifier.size(8.dp))
            Text("ถ่ายภาพการพบเห็น (บันทึกทิศ/เวลาในชื่อไฟล์)", color = Color(0xFFBFC6D2), fontSize = 11.sp)
        }
    }
}
