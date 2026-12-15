package com.seen.jeoc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seen.jeoc.Conv
import com.seen.jeoc.LANGS
import com.seen.jeoc.Phrases
import com.seen.jeoc.Prefs
import com.seen.jeoc.Speech
import com.seen.jeoc.Tts
import com.seen.jeoc.langName

/* ---------------------------------------------------------- แปลภาษาแบบคุยต่อหน้า */

@Composable
fun ConversationScreen(onPhrases: () -> Unit) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val lines by Conv.lines.collectAsState()
    val listening by Conv.listening.collectAsState()
    val partial by Conv.partial.collectAsState()
    val err by Conv.error.collectAsState()
    val topLang by Conv.topLang.collectAsState()
    val botLang by Conv.bottomLang.collectAsState()
    var pick by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { Tts.init(ctx) }

    Column(Modifier.fillMaxSize()) {
        // ฝั่งบน: กลับหัวให้คู่สนทนาที่ยืนตรงข้ามอ่าน
        Box(Modifier.weight(1f).fillMaxWidth().rotate(180f).background(pal.panel)) {
            ConvSide(lines, top = true, lang = topLang, listening = listening == true, partial = if (listening == true) partial else "") {
                Conv.listen(ctx, true)
            }
        }
        Column(Modifier.fillMaxWidth().background(pal.bg).padding(vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text(langName(botLang), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.text)
                Text(
                    "  ⇄  ", fontSize = 16.sp, color = pal.text,
                    modifier = Modifier.clip(CircleShape).background(pal.track).clickable { Conv.swap() }.padding(horizontal = 8.dp, vertical = 6.dp),
                )
                Text(
                    langName(topLang) + " ▾", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.accent,
                    modifier = Modifier.clickable { pick = !pick }.padding(6.dp),
                )
            }
            if (pick) Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LANGS.filter { it.first != botLang }.forEach { (tag, name) -> Chip(name, topLang == tag) { Conv.topLang.value = tag; pick = false } }
            }
            (err ?: note)?.let { Text(it, fontSize = 11.sp, color = pal.warn, modifier = Modifier.padding(horizontal = 14.dp)) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            ConvSide(lines, top = false, lang = botLang, listening = listening == false, partial = if (listening == false) partial else "") {
                Conv.listen(ctx, false)
            }
        }
        val overlayOn by com.seen.jeoc.OverlayTx.running.collectAsState()
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("วลีสำเร็จรูป", false) { onPhrases() }
            Chip(if (overlayOn) "ปิดกล่องลอย" else "กล่องลอย", overlayOn) {
                com.seen.jeoc.OverlayTx.toggle(ctx)
                if (!com.seen.jeoc.OverlayTx.canDraw(ctx)) note = "อนุญาต \"แสดงทับแอปอื่น\" ในหน้าที่เด้งขึ้น แล้วกดอีกครั้ง"
            }
            Chip("ใส่ในรายงาน", false) { val n = Conv.logToEvents(); note = if (n > 0) "บันทึก $n ข้อความลงบันทึกเหตุการณ์แล้ว" else "ไม่มีข้อความใหม่" }
            Chip("ล้าง", false) { Conv.clear(); note = null }
        }
    }
}

@Composable
private fun ConvSide(all: List<Conv.Line>, top: Boolean, lang: String, listening: Boolean, partial: String, onMic: () -> Unit) {
    val pal = LocalPal.current
    val st = rememberLazyListState()
    LaunchedEffect(all.size) { if (all.isNotEmpty()) st.animateScrollToItem(all.size - 1) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text(
            langName(lang) + if (top) "  •  pihak lawan / other side" else "  •  เจ้าหน้าที่",
            fontSize = 11.sp, color = pal.dim,
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = st) {
            items(all, key = { it.t }) { l ->
                val mine = l.top == top
                val text = if (mine) l.text else (l.translated ?: "…")
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    Column(
                        Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (mine) pal.accent.copy(alpha = 0.18f) else pal.track).padding(10.dp),
                    ) {
                        Text(text, fontSize = 17.sp, color = pal.text)
                        if (!mine) Text(l.text, fontSize = 11.sp, color = pal.dim)
                    }
                }
            }
            if (partial.isNotBlank()) item { Text("… $partial", fontSize = 14.sp, color = pal.dim) }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(if (listening) pal.danger else if (top) Color(0xFF3B82F6) else pal.accent)
                    .clickable(onClick = onMic),
                contentAlignment = Alignment.Center,
            ) { Text(if (listening) "■" else "🎤", fontSize = 24.sp, color = Color.White) }
        }
    }
}

/* ---------------------------------------------------------- วลีสำเร็จรูป */

@Composable
fun PhrasesScreen() {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    var lang by rememberSaveable { mutableStateOf(Prefs.phraseLang) }
    var cat by rememberSaveable { mutableStateOf(Phrases.cats.first()) }
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { Tts.init(ctx) }
    Column(Modifier.fillMaxSize()) {
        Text("แตะเพื่อให้เครื่องพูดเป็นภาษาปลายทาง หรือหันจอให้คู่สนทนาอ่าน", fontSize = 11.sp, color = pal.dim, modifier = Modifier.padding(horizontal = 14.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Phrases.langs.forEach { (k, n) -> Chip(n, lang == k) { lang = k; Prefs.phraseLang = k } }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Phrases.cats.forEach { c -> Chip(c, cat == c) { cat = c } }
        }
        msg?.let { Text(it, fontSize = 12.sp, color = pal.warn, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
            items(Phrases.all.filter { it.cat == cat }, key = { it.th }) { p ->
                val tr = p.tr[lang].orEmpty()
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(pal.panel)
                        .clickable {
                            msg = Tts.speak(tr, Phrases.ttsTag[lang] ?: lang)
                            Conv.add(top = false, text = p.th, ready = tr)
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.th, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.text)
                        Text(tr, fontSize = 16.sp, color = pal.band(com.seen.jeoc.Band.BLE))
                    }
                    Text("🔊", fontSize = 20.sp, modifier = Modifier.padding(start = 8.dp))
                }
            }
            item {
                Text(
                    "วลีเขียนไว้ล่วงหน้าเพื่อให้ข้อความถูกต้องแน่นอน ควรให้ผู้รู้ภาษาตรวจทานก่อนใช้งานจริง • " +
                        "เสียงพูดใช้ระบบอ่านออกเสียงของเครื่อง (ติดตั้งภาษาเพิ่มได้ใน ตั้งค่า › ข้อความเป็นเสียง)",
                    fontSize = 11.sp, color = pal.dim, modifier = Modifier.padding(vertical = 10.dp),
                )
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
