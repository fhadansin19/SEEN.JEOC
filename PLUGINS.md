# ระบบปลั๊กอิน SEEN.JEOC (Grid Hub)

โค้ดอยู่ที่ `app/src/main/java/com/seen/jeoc/plugin/` · หน้าจออยู่ที่ `ui/PluginScreens.kt` · เมนู: เพิ่มเติม → ปลั๊กอิน (Grid Hub)

## กฎ
- ปลั๊กอินทุกตัวต้องประกาศ `rxOnly = true` — `PluginRegistry.register()` ปฏิเสธตัวที่ไม่ประกาศ
- ปลั๊กอินชนิดเซนเซอร์ (`runsWithScan = true`) เริ่มและหยุดพร้อม `Controller.start/stop`
- ปลั๊กอินที่ติด `experimental = true` จะปิดไว้เป็นค่าเริ่มต้น ผู้ใช้ต้องเปิดเองในหน้าปลั๊กอิน

## ปลั๊กอินที่ติดตั้งแล้ว (v0.1)
| id | ชื่อ | ชนิด | ทำอะไร |
|---|---|---|---|
| `gnss-raw` | GNSS ค่าดิบ | เซนเซอร์ | เก็บฐาน AGC + C/N0 ช่วง 30 วินาทีแรก แล้วเตือนเมื่อ AGC ลด ≥4 dB พร้อม C/N0 ตก ≥6 dB (ลักษณะ jamming) หรือเมื่อ C/N0 สูงและเท่ากันผิดปกติ (ลักษณะ spoofing ที่ยังไม่ยืนยัน) |
| `sky-3d` | ท้องฟ้า 3 มิติ | มุมมอง | วาดฉาก 3 มิติด้วย Compose Canvas แสดงโดรน (Remote ID), ผู้ควบคุม, อากาศยาน ADS‑B และเป้าที่มีพิกัด หมุนได้ เลือกรัศมี 1/5/20/80 กม. |
| `cot-export` | ส่งออก CoT → ATAK | ส่งออก | สร้างแพ็กข้อมูล TAK (.zip ที่มี MANIFEST + .cot) นำเข้าได้ใน ATAK / WinTAK / iTAK |

## เพิ่มปลั๊กอินใหม่
1. สร้าง `object MyPlugin : SeenPlugin` พร้อม `manifest` และ `status`
2. เพิ่ม `register(MyPlugin)` ใน `PluginRegistry.init`
3. (ถ้ามีหน้าจอ) เพิ่มกรณีใน `PluginsScreen`

## CI
- push ขึ้นสาขา `plugins/**` = สร้าง APK เป็น artifact ของ Actions อย่างเดียว ไม่ทับ release `latest`
- push ขึ้น `main` = สร้างและเผยแพร่ `latest` เหมือนเดิม

## แผนต่อไป
- ADS‑B 1090 ถอดในเครื่องจาก RTL‑SDR
- ตัวรับ OpenDroneID (BLE Long Range / Wi‑Fi NAN)
- โมเดลเสียง LiteRT
- SceneView (Filament) สำหรับ AR ล่าหา (ต้องขยับ compileSdk/AGP ก่อน)
- ย้าย `Findings`/`MGRS`/รายงาน ไป Kotlin Multiplatform เพื่อทำศูนย์วิเคราะห์ Windows/Linux + CesiumJS
