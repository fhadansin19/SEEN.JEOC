package com.seen.jeoc.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import android.provider.MediaStore
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.seen.jeoc.Band
import com.seen.jeoc.GeoStore
import com.seen.jeoc.Hub
import com.seen.jeoc.Mgrs
import com.seen.jeoc.Sky
import androidx.compose.ui.graphics.nativeCanvas
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private val GOLD = Color(0xFFD4AF61)

/**
 * V7.4 — กล้องสังเกตการณ์ทางแสง (EO) · HUD มีมิติ + สลับโหมดกล้อง
 * โหมด: ปกติ / IR (ไล่สีเทอร์มอล) / เขียว (กลางคืน) — ทั้งหมดเป็นตัวกรองภาพ ไม่ใช่เซนเซอร์ความร้อนจริง
 * เส้นเล็ง + แถบเข็มทิศ + ทิศ/มุมเงย + MGRS + ละติจูด/ลองจิจูด · บีบซูม/แตะโฟกัส · รับภาพอย่างเดียว ไม่ส่งคลื่น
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

    val me by GeoStore.me.collectAsState()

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
                val raw = ((Math.toDegrees(o[0].toDouble()).toFloat()) + 360f) % 360f
                var d = raw - az; if (d > 180f) d -= 360f; if (d < -180f) d += 360f
                az = (az + 0.15f * d + 360f) % 360f
                el += 0.15f * (Math.toDegrees(o[1].toDouble()).toFloat() - el)
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (rv != null) sm.registerListener(l, rv, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(l) }
    }

    val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    var status by remember { mutableStateOf<String?>(null) }
    // โหมดกล้อง: 0 ปกติ · 1 IR · 2 เขียว
    var camMode by remember { mutableIntStateOf(0) }
    val modeFlag = remember { AtomicInteger(0) }
    var fxBmp by remember { mutableStateOf<ImageBitmap?>(null) }
    val fxRawRef = remember { AtomicReference<Bitmap?>(null) }
    val ironLut = remember { ironbowLut() }
    val greenLutArr = remember { greenLut() }
    val analysisExec = remember { Executors.newSingleThreadExecutor() }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var pvRef by remember { mutableStateOf<PreviewView?>(null) }
    var showPrivacy by remember { mutableStateOf(true) }
    // V7.8: AR ซ้อนดาวเทียม/คลื่น ในกล้อง
    val gnssSats by Sky.gnss.collectAsState()
    val leoSats by Sky.leo.collectAsState()
    var arOn by remember { mutableStateOf(false) }
    var arSat by remember { mutableStateOf(true) }
    var arGnss by remember { mutableStateOf(true) }
    var arWave by remember { mutableStateOf(false) }
    var waveMarks by remember { mutableStateOf<List<WaveMark>>(emptyList()) }
    DisposableEffect(granted) { if (granted) Sky.start(ctx); onDispose { Sky.stop() } }
    LaunchedEffect(arOn) { while (arOn) { Sky.refreshLeo(); delay(2000) } }
    LaunchedEffect(arOn, arWave) { while (arOn && arWave) { waveMarks = computeWaveMarks(); delay(2500) } }
    LaunchedEffect(Unit) { delay(5000); showPrivacy = false }

    val imageAnalysis = remember {
        ImageAnalysis.Builder().setTargetResolution(Size(320, 240)).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build().also { ia ->
            ia.setAnalyzer(analysisExec) { proxy ->
                try {
                    val m = modeFlag.get()
                    if (m != 0) yToColor(proxy, if (m == 1) ironLut else greenLutArr)?.let { b -> fxRawRef.set(b); fxBmp = b.asImageBitmap() }
                } catch (_: Throwable) {} finally { proxy.close() }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(ctx).get().unbindAll() }
            runCatching { analysisExec.shutdown() }
        }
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
            modifier = Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, zoom, _ ->
                        val cam = cameraRef ?: return@detectTransformGestures
                        val st = cam.cameraInfo.zoomState.value
                        val cur = st?.zoomRatio ?: 1f
                        val mn = st?.minZoomRatio ?: 1f; val mx = st?.maxZoomRatio ?: 1f
                        runCatching { cam.cameraControl.setZoomRatio((cur * zoom).coerceIn(mn, mx)) }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { ofs ->
                        val cam = cameraRef; val pv = pvRef
                        if (cam != null && pv != null) runCatching {
                            val pt = pv.meteringPointFactory.createPoint(ofs.x, ofs.y)
                            cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(pt).build())
                        }
                    }
                },
            factory = { c ->
                val pv = PreviewView(c)
                pv.scaleType = PreviewView.ScaleType.FILL_CENTER
                pvRef = pv
                val future = ProcessCameraProvider.getInstance(c)
                future.addListener({
                    runCatching {
                        val provider = future.get()
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                        provider.unbindAll()
                        cameraRef = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture, imageAnalysis)
                    }
                }, ContextCompat.getMainExecutor(c))
                pv
            },
        )

        // ชั้นตัวกรองภาพ (IR / เขียว) ทับภาพเมื่อเปิด
        if (camMode != 0) fxBmp?.let {
            Image(it, contentDescription = "ภาพโหมดกล้อง", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }

        // ขอบมืด (vignette)
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Transparent, Color(0x66000000)), center = center, radius = size.maxDimension * 0.62f))
        }

        // เข็มทิศริบบิ้น + กรอบมุม + เส้นเล็ง
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val ribbonY = 150f.coerceAtMost(h * 0.12f) + 24.dp.toPx()
            val pxPerDeg = w / 140f
            drawLine(Color(0x33FFFFFF), Offset(0f, ribbonY), Offset(w, ribbonY), 1f)
            var d = -70
            while (d <= 70) {
                val deg = ((az + d) % 360f + 360f) % 360f
                val x = w / 2f + d * pxPerDeg
                if (x in 0f..w) {
                    val major = (deg.toInt() % 30 == 0)
                    drawLine(if (major) GOLD else Color(0x55FFFFFF), Offset(x, ribbonY), Offset(x, ribbonY - if (major) 14.dp.toPx() else 7.dp.toPx()), if (major) 2f else 1f)
                }
                d += 10
            }
            val cxr = w / 2f
            drawLine(GOLD, Offset(cxr, ribbonY + 4.dp.toPx()), Offset(cxr, ribbonY - 20.dp.toPx()), 2.5.dp.toPx())

            val m = 16.dp.toPx(); val len = 26.dp.toPx(); val cb = GOLD.copy(alpha = 0.9f); val sw = 2.dp.toPx()
            drawLine(cb, Offset(m, m + 44.dp.toPx()), Offset(m, m + 44.dp.toPx() + len), sw); drawLine(cb, Offset(m, m + 44.dp.toPx()), Offset(m + len, m + 44.dp.toPx()), sw)
            drawLine(cb, Offset(w - m, m + 44.dp.toPx()), Offset(w - m, m + 44.dp.toPx() + len), sw); drawLine(cb, Offset(w - m, m + 44.dp.toPx()), Offset(w - m - len, m + 44.dp.toPx()), sw)
            drawLine(cb, Offset(m, h - m), Offset(m, h - m - len), sw); drawLine(cb, Offset(m, h - m), Offset(m + len, h - m), sw)
            drawLine(cb, Offset(w - m, h - m), Offset(w - m, h - m - len), sw); drawLine(cb, Offset(w - m, h - m), Offset(w - m - len, h - m), sw)

            val cx = w / 2f; val cy = h / 2f; val r = 30.dp.toPx()
            drawCircle(GOLD, r, center = Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
            val g = 12.dp.toPx(); val arm = 24.dp.toPx()
            drawLine(GOLD, Offset(cx - r - arm, cy), Offset(cx - g, cy), 1.5.dp.toPx())
            drawLine(GOLD, Offset(cx + g, cy), Offset(cx + r + arm, cy), 1.5.dp.toPx())
            drawLine(GOLD, Offset(cx, cy - r - arm), Offset(cx, cy - g), 1.5.dp.toPx())
            drawLine(GOLD, Offset(cx, cy + g), Offset(cx, cy + r + arm), 1.5.dp.toPx())
            drawCircle(GOLD, 2.dp.toPx(), center = Offset(cx, cy))
        }

        // V7.8: ชั้นซ้อน AR — ดาวเทียม/GNSS/คลื่น ตามทิศที่กล้องส่อง
        if (arOn) Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height; val cx = w / 2f; val cy = h / 2f
            val hfov = 62f; val vfov = 48f
            fun norm(d: Float): Float { var x = d; while (x > 180f) x -= 360f; while (x < -180f) x += 360f; return x }
            val paintTxt = android.graphics.Paint().apply { textSize = 26f; isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER }
            fun place(objAz: Float, objEl: Float, color: Color, label: String, sat: Boolean) {
                val dAz = norm(objAz - az); val dEl = objEl - el
                if (kotlin.math.abs(dAz) > hfov * 0.62f || kotlin.math.abs(dEl) > vfov * 0.62f) return
                val x = cx + (dAz / (hfov / 2f)) * (w / 2f)
                val y = cy - (dEl / (vfov / 2f)) * (h / 2f)
                if (sat) {
                    drawCircle(color, 11f, Offset(x, y))
                    drawCircle(Color.White.copy(alpha = 0.6f), 11f, Offset(x, y), style = Stroke(2f))
                    drawLine(color.copy(alpha = 0.5f), Offset(x - 18f, y), Offset(x - 11f, y), 3f)
                    drawLine(color.copy(alpha = 0.5f), Offset(x + 11f, y), Offset(x + 18f, y), 3f)
                } else {
                    drawCircle(color, 9f, Offset(x, y))
                }
                paintTxt.color = android.graphics.Color.argb(230, (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt())
                drawContext.canvas.nativeCanvas.drawText(label, x, y - 18f, paintTxt)
            }
            val gold = Color(0xFFE9C46A); val blue = Color(0xFF4FA3FF); val green = Color(0xFF7FE0A3)
            if (arSat) leoSats.forEach { place(it.az, it.el, gold, it.name, true) }
            if (arGnss) gnssSats.forEach { place(it.az, it.el, blue, it.name, true) }
            if (arWave) waveMarks.forEach { place(it.az, 0f, green, it.name, false) }
        }

        // แถบเทเลเมทรีแนวนอน (บนสุด) — กะทัดรัด สบายตา
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(top = 54.dp, start = 10.dp, end = 10.dp)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .clip(RoundedCornerShape(12.dp)).background(Color(0xD90C0F15)).border(1.dp, Color(0x55D4AF61), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("ทิศ %03d°·%s".format(az.toInt(), dir8(az)), color = Color(0xFFF5E8C8), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("  ·  มุมเงย %+d°".format(el.toInt()), color = Color(0xFFBFC6D2), fontSize = 12.sp)
                val ll = me
                if (ll != null) {
                    val mgrs = runCatching { Mgrs.of(ll.lat, ll.lon, 5) }.getOrNull()
                    if (mgrs != null) Text("   ·   $mgrs", color = GOLD, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    val ns = if (ll.lat >= 0) "N" else "S"; val ew = if (ll.lon >= 0) "E" else "W"
                    Text("   ·   %.5f°%s %.5f°%s ±%.0fม.".format(kotlin.math.abs(ll.lat), ns, kotlin.math.abs(ll.lon), ew, ll.acc),
                        color = Color(0xFF9FE7BD), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                } else {
                    Text("   ·   กำลังหาพิกัด GPS…", color = Color(0xFF7E8795), fontSize = 12.sp)
                }
            }
            if (showPrivacy) {
                Spacer(Modifier.size(6.dp))
                Row(
                    Modifier.clip(RoundedCornerShape(9.dp)).background(Color(0x33D4AF61)).border(1.dp, Color(0x66D4AF61), RoundedCornerShape(9.dp)).padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Ic(Ico.warn, GOLD, 13.dp); Spacer(Modifier.width(6.dp))
                    Text("สังเกตอากาศยาน — ไม่ถ่ายบุคคล (ระเบียบหน่วย)", color = Color(0xFFE6D9B6), fontSize = 10.sp)
                }
            }
            // V7.8: ปุ่มเปิด/ปิด AR + เลือกชั้น
            Spacer(Modifier.size(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ArChip("AR", arOn, GOLD) { arOn = !arOn; if (arOn) Sky.refreshLeo() }
                if (arOn) {
                    ArChip("ดาวเทียม", arSat, Color(0xFFE9C46A)) { arSat = !arSat }
                    ArChip("GNSS", arGnss, Color(0xFF4FA3FF)) { arGnss = !arGnss }
                    ArChip("คลื่น Wi-Fi", arWave, Color(0xFF7FE0A3)) { arWave = !arWave }
                }
            }
            if (arOn) Text("ยกมือถือส่องฟ้า → เห็นดาวเทียม/GNSS ตรงตำแหน่งจริง · คลื่น Wi-Fi = ทิศโดยประมาณ", color = Color(0xFF9FB0C2), fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
        }

        // ปุ่มถ่าย + สวิตช์โหมด ล่างกลาง (ใกล้ชัตเตอร์)
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            status?.let {
                Text(it, color = Color.White, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xCC0C0F15)).padding(horizontal = 10.dp, vertical = 5.dp))
                Spacer(Modifier.size(10.dp))
            }
            Row(
                Modifier.clip(RoundedCornerShape(999.dp)).background(Color(0xD90C0F15)).border(1.dp, Color(0x55D4AF61), RoundedCornerShape(999.dp)).padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                listOf("ปกติ", "IR", "เขียว").forEachIndexed { i, name ->
                    val on = camMode == i
                    Text(
                        name, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        color = if (on) Color(0xFF0C0F15) else Color(0xFFCBD2DC),
                        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(if (on) GOLD else Color.Transparent)
                            .clickable { camMode = i; modeFlag.set(i); if (i == 0) fxBmp = null }.padding(horizontal = 16.dp, vertical = 7.dp),
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(Color(0x22FFFFFF)).border(3.dp, GOLD, CircleShape)
                    .clickable {
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                        val tag = when (camMode) { 1 -> "_IR"; 2 -> "_NV"; else -> "" }
                        val fname = "SEEN_EO_%s_az%03d_el%+03d%s.jpg".format(stamp, az.toInt(), el.toInt(), tag)
                        val fxB = fxRawRef.get()
                        if (camMode != 0 && fxB != null) {
                            val ok = saveBitmapToGallery(ctx, fxB, fname)
                            status = if (ok) "บันทึกลงอัลบั้มรูปแล้ว · ทิศ %03d°".format(az.toInt()) else "บันทึกไม่สำเร็จ"
                        } else {
                            val values = ContentValues().apply {
                                put(MediaStore.Images.Media.DISPLAY_NAME, fname)
                                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SEEN.JEOC")
                            }
                            val opts = ImageCapture.OutputFileOptions.Builder(ctx.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values).build()
                            imageCapture.takePicture(opts, ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(r: ImageCapture.OutputFileResults) { status = "บันทึกลงอัลบั้มรูปแล้ว · ทิศ %03d°".format(az.toInt()) }
                                override fun onError(e: ImageCaptureException) { status = "ถ่ายไม่สำเร็จ: ${e.message}" }
                            })
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White)) }
            Spacer(Modifier.size(7.dp))
            Text("ถ่ายภาพการพบเห็น · บีบนิ้วซูม · แตะโฟกัส", color = Color(0xFFBFC6D2), fontSize = 11.sp)
        }
    }
}

/** บันทึกบิตแมป (ภาพ IR/เขียว) ลงอัลบั้มรูปของเครื่อง */
private fun saveBitmapToGallery(ctx: Context, bmp: Bitmap, name: String): Boolean = runCatching {
    val resolver = ctx.contentResolver
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SEEN.JEOC")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
        resolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0); resolver.update(uri, values, null, null)
        true
    } else {
        @Suppress("DEPRECATION")
        MediaStore.Images.Media.insertImage(resolver, bmp, name, "SEEN.JEOC EO") != null
    }
}.getOrDefault(false)

private fun dir8(a: Float): String {
    val names = listOf("เหนือ", "ตอน.อ.", "ตะวันออก", "ต.อ.ต.", "ใต้", "ต.ต.ต.", "ตะวันตก", "ตอน.ต.")
    return names[(((a + 22.5f) / 45f).toInt()) % 8]
}

/** ตารางสีเทอร์มอล (ironbow): ดำ→ม่วง→แดง→ส้ม→เหลือง→ขาว */
private fun ironbowLut(): IntArray {
    val stops = arrayOf(
        intArrayOf(0, 0, 0), intArrayOf(35, 0, 70), intArrayOf(110, 0, 130),
        intArrayOf(190, 0, 90), intArrayOf(240, 70, 0), intArrayOf(255, 160, 0),
        intArrayOf(255, 230, 110), intArrayOf(255, 255, 255),
    )
    return lutFrom(stops)
}

/** โหมดเขียว (กลางคืน): ความสว่าง → เขียว */
private fun greenLut(): IntArray = IntArray(256) { i ->
    val g = (i * 1.15f).toInt().coerceAtMost(255)
    (0xFF shl 24) or (0 shl 16) or (g shl 8) or (g / 6)
}

private fun lutFrom(stops: Array<IntArray>): IntArray {
    val n = stops.size
    return IntArray(256) { i ->
        val t = i / 255.0 * (n - 1)
        val k = t.toInt().coerceIn(0, n - 2)
        val f = (t - k).toFloat()
        val a = stops[k]; val b = stops[k + 1]
        val r = (a[0] + (b[0] - a[0]) * f).toInt()
        val g = (a[1] + (b[1] - a[1]) * f).toInt()
        val bl = (a[2] + (b[2] - a[2]) * f).toInt()
        (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }
}

/** แปลงความสว่าง (Y) ของเฟรมเป็นภาพตามตารางสี */
private fun yToColor(p: ImageProxy, lut: IntArray): Bitmap? {
    val plane = p.planes.getOrNull(0) ?: return null
    val buf = plane.buffer
    val rs = plane.rowStride
    val ps = plane.pixelStride
    val w = p.width; val h = p.height
    if (w <= 0 || h <= 0) return null
    val data = ByteArray(buf.remaining())
    buf.get(data)
    val px = IntArray(w * h)
    for (r in 0 until h) {
        val rowBase = r * rs
        val outBase = r * w
        for (c in 0 until w) {
            val idx = rowBase + c * ps
            val y = if (idx < data.size) (data[idx].toInt() and 0xFF) else 0
            px[outBase + c] = lut[y]
        }
    }
    var bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    bmp.setPixels(px, 0, w, 0, 0, w, h)
    val rot = p.imageInfo.rotationDegrees
    if (rot != 0) {
        val mtx = Matrix(); mtx.postRotate(rot.toFloat())
        bmp = Bitmap.createBitmap(bmp, 0, 0, w, h, mtx, false)
    }
    return bmp
}

/* ============================================================ V7.8 AR ช่วยเหลือ */

data class WaveMark(val name: String, val az: Float)

/** ทิศของอุปกรณ์ Wi-Fi จากจุดที่เคยพบ (โดยประมาณ) — สำหรับซ้อน AR */
private fun computeWaveMarks(): List<WaveMark> {
    val me = GeoStore.me.value ?: return emptyList()
    val sigs = Hub.signals.value
    val out = ArrayList<Pair<WaveMark, Float>>()
    for (id in GeoStore.sampledIds()) {
        val s = sigs[id] ?: continue
        if (s.band != Band.WIFI24 && s.band != Band.WIFI5 && s.band != Band.WIFI6) continue
        val samp = GeoStore.samplesOf(id).lastOrNull() ?: continue
        if (GeoStore.dist(me.lat, me.lon, samp.lat, samp.lon) < 3.0) continue
        val br = bearingTo(me.lat, me.lon, samp.lat, samp.lon)
        val name = if (s.name.isBlank() || s.name == "(ซ่อนชื่อ)") "Wi-Fi" else s.name.take(12)
        out += WaveMark(name, br) to s.level
    }
    return out.sortedByDescending { it.second }.take(8).map { it.first }
}

private fun bearingTo(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
    val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2); val dl = Math.toRadians(lon2 - lon1)
    val y = kotlin.math.sin(dl) * kotlin.math.cos(p2)
    val x = kotlin.math.cos(p1) * kotlin.math.sin(p2) - kotlin.math.sin(p1) * kotlin.math.cos(p2) * kotlin.math.cos(dl)
    return ((Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0).toFloat()
}

@androidx.compose.runtime.Composable
private fun ArChip(text: String, on: Boolean, color: Color, onClick: () -> Unit) {
    Text(
        text, fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
        color = if (on) Color(0xFF0C0F15) else Color(0xFFCBD2DC),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (on) color else Color(0x660C0F15))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 5.dp),
    )
}
