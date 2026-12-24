package com.seen.jeoc.ui

// สร้างอัตโนมัติจากไอคอนในแบบ V6 (genico.py) — เส้นหนา 2 บนกริด 24
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object Ico {
    private fun v(name: String, vararg paths: String): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (p in paths) {
            if (p.startsWith("F:")) b.addPath(addPathNodes(p.substring(2)), fill = SolidColor(Color.Black))
            else b.addPath(addPathNodes(p), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
        return b.build()
    }
    val home: ImageVector by lazy { v("home", "M3 11l9-7 9 7", "M5 10v9h14v-9") }
    val map: ImageVector by lazy { v("map", "M12 21s7-6.5 7-12a7 7 0 1 0-14 0c0 5.5 7 12 7 12z", "M9.6,9a2.4,2.4 0 1,0 4.8,0a2.4,2.4 0 1,0 -4.8,0") }
    val detect: ImageVector by lazy { v("detect", "M4,11a7,7 0 1,0 14,0a7,7 0 1,0 -14,0", "M21 21L16.5 16.5") }
    val translate: ImageVector by lazy { v("translate", "M3 4h10v7H8l-3 2.5V11H3z", "M13 8h8v7h-2v2.5L16 15h-5v-3", "M6 7.5h4", "M15 11.5h3") }
    val more: ImageVector by lazy { v("more", "F:M3.4,12a1.6,1.6 0 1,0 3.2,0a1.6,1.6 0 1,0 -3.2,0", "F:M10.4,12a1.6,1.6 0 1,0 3.2,0a1.6,1.6 0 1,0 -3.2,0", "F:M17.4,12a1.6,1.6 0 1,0 3.2,0a1.6,1.6 0 1,0 -3.2,0") }
    val back: ImageVector by lazy { v("back", "M15 5l-7 7 7 7") }
    val drone: ImageVector by lazy { v("drone", "M3.6,6a2.4,2.4 0 1,0 4.8,0a2.4,2.4 0 1,0 -4.8,0", "M15.6,6a2.4,2.4 0 1,0 4.8,0a2.4,2.4 0 1,0 -4.8,0", "M3.6,18a2.4,2.4 0 1,0 4.8,0a2.4,2.4 0 1,0 -4.8,0", "M15.6,18a2.4,2.4 0 1,0 4.8,0a2.4,2.4 0 1,0 -4.8,0", "M10.4,9h3.2a1.4,1.4 0 0 1 1.4,1.4v3.2a1.4,1.4 0 0 1 -1.4,1.4h-3.2a1.4,1.4 0 0 1 -1.4,-1.4v-3.2a1.4,1.4 0 0 1 1.4,-1.4z", "M7.8 7.8L10 10", "M16.2 7.8L14 10", "M7.8 16.2L10 14", "M16.2 16.2L14 14") }
    val waves: ImageVector by lazy { v("waves", "M3 12a9 9 0 0 1 18 0", "M6.5 12a5.5 5.5 0 0 1 11 0", "F:M10.6,12a1.4,1.4 0 1,0 2.8,0a1.4,1.4 0 1,0 -2.8,0", "M4 20L20 4") }
    val gnss: ImageVector by lazy { v("gnss", "M13 4l7 7-3 3-7-7z", "M3 21a7 7 0 0 1 7-7", "F:M2.8,20a1.2,1.2 0 1,0 2.4,0a1.2,1.2 0 1,0 -2.4,0", "M12 9L15 12") }
    val mic: ImageVector by lazy { v("mic", "M12.0,3h0.0a2.8,2.8 0 0 1 2.8,2.8v4.9a2.8,2.8 0 0 1 -2.8,2.8h-0.0a2.8,2.8 0 0 1 -2.8,-2.8v-4.9a2.8,2.8 0 0 1 2.8,-2.8z", "M5.5 11a6.5 6.5 0 0 0 13 0", "M12 17.5L12 21", "M9 21L15 21") }
    val cam: ImageVector by lazy { v("cam", "M5,7h9a2,2 0 0 1 2,2v6a2,2 0 0 1 -2,2h-9a2,2 0 0 1 -2,-2v-6a2,2 0 0 1 2,-2z", "M16 11l5-3v8l-5-3", "M7.3,12a2.2,2.2 0 1,0 4.4,0a2.2,2.2 0 1,0 -4.4,0") }
    val pin: ImageVector by lazy { v("pin", "M12 21s7-6.5 7-12a7 7 0 1 0-14 0c0 5.5 7 12 7 12z", "M9.6,9a2.4,2.4 0 1,0 4.8,0a2.4,2.4 0 1,0 -4.8,0") }
    val plane: ImageVector by lazy { v("plane", "M21 15l-8-4V5a1 1 0 0 0-2 0v6l-8 4v1.5l8-2.2V18l-2 1.4v1.3l3-.8 3 .8v-1.3L13 18v-3.7l8 2.2z") }
    val wifi: ImageVector by lazy { v("wifi", "M5 12.5a10 10 0 0 1 14 0", "M8 15.5a6 6 0 0 1 8 0", "F:M10.7,19a1.3,1.3 0 1,0 2.6,0a1.3,1.3 0 1,0 -2.6,0") }
    val bt: ImageVector by lazy { v("bt", "M7 7l10 10-5 5V2l5 5L7 17") }
    val sdr: ImageVector by lazy { v("sdr", "M12 10L12 21", "M8 6.5a5.5 5.5 0 0 1 8 0", "M5.5 4a9 9 0 0 1 13 0", "F:M10.7,9.5a1.3,1.3 0 1,0 2.6,0a1.3,1.3 0 1,0 -2.6,0") }
    val speaker: ImageVector by lazy { v("speaker", "M4 9v6h4l5 4V5L8 9z", "M16 9a4 4 0 0 1 0 6", "M18.5 6.5a7.5 7.5 0 0 1 0 11") }
    val shield: ImageVector by lazy { v("shield", "M12 2l7 3v6c0 4.5-3 7.5-7 9-4-1.5-7-4.5-7-9V5z", "M9 12l2 2 4-4") }
    val target: ImageVector by lazy { v("target", "M4,12a8,8 0 1,0 16,0a8,8 0 1,0 -16,0", "M9,12a3,3 0 1,0 6,0a3,3 0 1,0 -6,0", "M12 1.5L12 5", "M12 19L12 22.5", "M1.5 12L5 12", "M19 12L22.5 12") }
    val flag: ImageVector by lazy { v("flag", "M5 21V4", "M5 4h11l-2 4 2 4H5") }
    val doc: ImageVector by lazy { v("doc", "M6 3h9l4 4v14H6z", "M9 12L16 12", "M9 16L16 16") }
    val trash: ImageVector by lazy { v("trash", "M4 7h16", "M9 7V4h6v3", "M6 7l1 13h10l1-13") }
    val export: ImageVector by lazy { v("export", "M12 3v12", "M7 8l5-5 5 5", "M5 15v5h14v-5") }
    val copy: ImageVector by lazy { v("copy", "M10,8h8a2,2 0 0 1 2,2v8a2,2 0 0 1 -2,2h-8a2,2 0 0 1 -2,-2v-8a2,2 0 0 1 2,-2z", "M16 8V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3") }
    val send: ImageVector by lazy { v("send", "M21 3L10 14", "M21 3l-7 18-4-7-7-4z") }
    val warn: ImageVector by lazy { v("warn", "M12 3l9 16H3z", "M12 10L12 14", "F:M11.1,16.6a0.9,0.9 0 1,0 1.8,0a0.9,0.9 0 1,0 -1.8,0") }
    val check: ImageVector by lazy { v("check", "M3,12a9,9 0 1,0 18,0a9,9 0 1,0 -18,0", "M8 12.5l2.5 2.5L16 9.5") }
    val swap: ImageVector by lazy { v("swap", "M4 8h14l-3-3", "M20 16H6l3 3") }
    val overlay: ImageVector by lazy { v("overlay", "M6,3h12a3,3 0 0 1 3,3v12a3,3 0 0 1 -3,3h-12a3,3 0 0 1 -3,-3v-12a3,3 0 0 1 3,-3z", "M13.5,12h4.0a1.5,1.5 0 0 1 1.5,1.5v4.0a1.5,1.5 0 0 1 -1.5,1.5h-4.0a1.5,1.5 0 0 1 -1.5,-1.5v-4.0a1.5,1.5 0 0 1 1.5,-1.5z") }
    val radar: ImageVector by lazy { v("radar", "F:M9.6,12a2.4,2.4 0 1,0 4.8,0a2.4,2.4 0 1,0 -4.8,0", "M5 12a7 7 0 0 1 7-7", "M12 19a7 7 0 0 0 7-7") }
    val stop: ImageVector by lazy { v("stop", "F:M8,6h8a2,2 0 0 1 2,2v8a2,2 0 0 1 -2,2h-8a2,2 0 0 1 -2,-2v-8a2,2 0 0 1 2,-2z") }
    val edit: ImageVector by lazy { v("edit", "M4 20h4L19 9l-4-4L4 16z") }
    val chevron: ImageVector by lazy { v("chevron", "M9 5l7 7-7 7") }
    val lock: ImageVector by lazy { v("lock", "M7,11h10a2,2 0 0 1 2,2v6a2,2 0 0 1 -2,2h-10a2,2 0 0 1 -2,-2v-6a2,2 0 0 1 2,-2z", "M8 11V7a4 4 0 0 1 8 0v4") }
    val list: ImageVector by lazy { v("list", "M8 6L20 6", "M8 12L20 12", "M8 18L20 18", "F:M2.8,6a1.2,1.2 0 1,0 2.4,0a1.2,1.2 0 1,0 -2.4,0", "F:M2.8,12a1.2,1.2 0 1,0 2.4,0a1.2,1.2 0 1,0 -2.4,0", "F:M2.8,18a1.2,1.2 0 1,0 2.4,0a1.2,1.2 0 1,0 -2.4,0") }
    val watch: ImageVector by lazy { v("watch", "M7.5,7.5h9a3,3 0 0 1 3,3v3a3,3 0 0 1 -3,3h-9a3,3 0 0 1 -3,-3v-3a3,3 0 0 1 3,-3z", "M9 7.5l.7-3.5h4.6l.7 3.5", "M9 16.5l.7 3.5h4.6l.7-3.5", "M12 10v2.2l1.5 1") }
    val phone: ImageVector by lazy { v("phone", "M7,2.5h10a1.5,1.5 0 0 1 1.5,1.5v16a1.5,1.5 0 0 1 -1.5,1.5h-10a1.5,1.5 0 0 1 -1.5,-1.5v-16a1.5,1.5 0 0 1 1.5,-1.5z", "M10 5.2h4", "F:M10.8,18.5a1.2,1.2 0 1,0 2.4,0a1.2,1.2 0 1,0 -2.4,0") }
    val satellite: ImageVector by lazy { v("satellite", "M9.5,9.5h5v5h-5z", "M9.5 10.5L5.5 6.5", "M14.5 10.5L18.5 6.5", "M6,4h3v3z", "M18,4h-3v3z", "M13.5 14q4 1 4 5") }
    val save: ImageVector by lazy { v("save", "M12 3L12 15", "M7 11L12 16L17 11", "M5 20L19 20") }
    val plus: ImageVector by lazy { v("plus", "M12 5L12 19", "M5 12L19 12") }
    val minus: ImageVector by lazy { v("minus", "M5 12L19 12") }
}

/** ไอคอนเส้นของแอป — สีตาม tint */
@Composable
fun Ic(icon: ImageVector, tint: Color, size: Dp = 24.dp, label: String? = null) =
    Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(size))
