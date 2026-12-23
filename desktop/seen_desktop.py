"""SEEN.JEOC Desktop — ระบบเฝ้าระวังสัญญาณบนคอมพิวเตอร์ Windows (รับสัญญาณอย่างเดียว)

ดับเบิลคลิกแล้วเปิดหน้าต่างโปรแกรมได้ทันที ไม่ต้องต่อมือถือ
- Wi‑Fi: Windows WiFiAdapter (สำรอง: netsh)
- Bluetooth LE: bleak (WinRT) — Remote ID 0xFFFA, AirTag/SmartTag/Tile
- ไมโครโฟน: สเปกตรัมเสียง + คะแนนเสียงใบพัด (เสียงอย่างเดียวไม่ยกเป็น "เตือน")
- ตำแหน่ง: Windows Location (ถ้าเปิดไว้)
หน้าตาเป็นหน้าเว็บในเครื่อง (127.0.0.1) เปิดด้วย Microsoft Edge แบบหน้าต่างแอป
"""
from __future__ import annotations

import asyncio
import csv
import html
import io
import json
import os
import re
import socket
import subprocess
import sys
import threading
import time
import urllib.parse
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import engine as E

PORT = 47380
IS_WIN = sys.platform == "win32"
NO_WINDOW = 0x08000000 if IS_WIN else 0
BASE = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(os.environ.get("LOCALAPPDATA", os.path.expanduser("~")), "SEEN.JEOC Desktop")
os.makedirs(DATA, exist_ok=True)
SETTINGS_FILE = os.path.join(DATA, "settings.json")

store = E.Store()
DEFAULTS = {"mission": "ภารกิจ-01", "place": "", "unit": "สวฝ.ยก.ทหาร", "reporter": "จ.อ.สมศักดิ์ หมีน้ำเงิน",
            "position": "เสมียน สวฝ.ยก.ทหาร", "classification": "", "mode": 1, "target": 15,
            "hide_mac": True, "mic": True,
            "sig_drone_names": "", "sig_drone_ouis": "", "sig_not_drone": ""}   # คลังลายเซ็นสัญญาณ (ผู้ใช้แก้ไขได้)


def load_settings() -> dict:
    try:
        with open(SETTINGS_FILE, encoding="utf-8") as f:
            return {**DEFAULTS, **json.load(f)}
    except Exception:
        return dict(DEFAULTS)


settings = load_settings()


def push_signatures():
    """ส่งคลังลายเซ็นจากการตั้งค่าเข้า engine"""
    E.set_signatures(settings.get("sig_drone_names", ""), settings.get("sig_drone_ouis", ""),
                     settings.get("sig_not_drone", ""))


push_signatures()


def save_settings():
    with open(SETTINGS_FILE, "w", encoding="utf-8") as f:
        json.dump(settings, f, ensure_ascii=False, indent=1)


# ================================================================== ตัวสแกน
async def wifi_winrt_once() -> int:
    from winrt.windows.devices.wifi import WiFiAdapter  # type: ignore
    st = await WiFiAdapter.request_access_async()
    if int(st) != 1:
        raise PermissionError("Windows ไม่อนุญาตให้สแกน Wi‑Fi — เปิด ตั้งค่า › ความเป็นส่วนตัว › ตำแหน่ง › ให้แอปเดสก์ท็อปเข้าถึงตำแหน่ง")
    ads = await WiFiAdapter.find_all_adapters_async()
    if len(ads) == 0:
        raise RuntimeError("ไม่พบการ์ด Wi‑Fi")
    ad = ads[0]
    await ad.scan_async()
    n = 0
    for net in ad.network_report.available_networks:
        mac = str(net.bssid).upper()
        freq = net.channel_center_frequency_in_kilohertz / 1000.0
        store.put("w-" + mac, E.band_of(freq), mac, str(net.ssid or ""), float(net.network_rssi_in_decibel_milliwatts), freq)
        n += 1
    return n


def wifi_netsh_once() -> int:
    """สำรอง: แยกข้อมูลจาก netsh แบบไม่ขึ้นกับภาษา Windows (ใช้รูปแบบ MAC / % / เลขช่อง)"""
    out = subprocess.run(["netsh", "wlan", "show", "networks", "mode=bssid"], capture_output=True,
                         creationflags=NO_WINDOW, timeout=20).stdout
    text = None
    for enc in ("utf-8", "cp874", "mbcs", "latin-1"):
        try:
            text = out.decode(enc)
            break
        except Exception:
            continue
    ssid, n, cur = "", 0, None
    for line in (text or "").splitlines():
        m = re.match(r"^\s*SSID \d+\s*:\s*(.*)$", line)
        if m:
            ssid = m.group(1).strip()
            continue
        m = re.search(r"BSSID \d+\s*:\s*([0-9a-fA-F:]{17})", line)
        if m:
            cur = {"mac": m.group(1).upper(), "pct": None, "ch": None}
            continue
        if cur is None:
            continue
        m = re.search(r":\s*(\d{1,3})%", line)
        if m and cur["pct"] is None:
            cur["pct"] = int(m.group(1))
            continue
        m = re.search(r":\s*(\d{1,3})\s*$", line)
        if m and cur["pct"] is not None and cur["ch"] is None:
            ch = int(m.group(1))
            if 1 <= ch <= 233:
                cur["ch"] = ch
                freq = 2407 + 5 * ch if ch <= 13 else (2484 if ch == 14 else 5000 + 5 * ch)
                store.put("w-" + cur["mac"], E.band_of(freq), cur["mac"], ssid, cur["pct"] / 2 - 100, float(freq))
                n += 1
                cur = None
    return n


async def wifi_loop():
    use_winrt = IS_WIN
    while True:
        if store.running:
            try:
                if use_winrt:
                    n = await wifi_winrt_once()
                else:
                    n = await asyncio.get_running_loop().run_in_executor(None, wifi_netsh_once)
                store.ok["wifi"] = True
                store.status["wifi"] = f"ทำงาน · เห็น {n} จุด"
            except PermissionError as e:
                store.ok["wifi"], store.status["wifi"] = False, str(e)
            except Exception as e:
                if use_winrt:
                    use_winrt = False           # ลองวิธีสำรอง
                    store.status["wifi"] = f"สลับไปใช้ netsh ({type(e).__name__})"
                    continue
                store.ok["wifi"], store.status["wifi"] = False, f"สแกน Wi‑Fi ไม่ได้: {e}"
            await asyncio.sleep(4)
        else:
            await asyncio.sleep(0.5)


async def ble_loop():
    try:
        from bleak import BleakScanner  # type: ignore
    except Exception as e:
        store.status["ble"] = f"ไม่มีโมดูล Bluetooth ({e})"
        return

    def cb(device, adv):
        if not store.running:
            return
        mfg = dict(adv.manufacturer_data or {})
        info = E.classify_ble(adv.local_name or "", mfg, list(adv.service_uuids or []), dict(adv.service_data or {}))
        mac = str(device.address).upper()
        rid = None
        if info.get("rid") is not None:
            old = store.sigs.get("b-" + mac)
            rid = E.parse_remote_id(bytes(info["rid"]), dict(old.rid) if old and old.rid else {})
        store.put("b-" + mac, "ble", mac, adv.local_name or "", float(adv.rssi), 2440.0,
                  cat=info["cat"], vendor=info["vendor"], tracker=info["tracker"], rid=rid)

    while True:
        if not store.running:
            await asyncio.sleep(0.5)
            continue
        try:
            async with BleakScanner(detection_callback=cb, scanning_mode="active"):
                store.ok["ble"], store.status["ble"] = True, "ทำงาน"
                while store.running:
                    await asyncio.sleep(0.5)
        except Exception as e:
            store.ok["ble"], store.status["ble"] = False, f"Bluetooth ใช้ไม่ได้ — เปิด Bluetooth ใน Windows ({type(e).__name__})"
            await asyncio.sleep(5)


async def loc_loop():
    if not IS_WIN:
        store.status["loc"] = "ไม่รองรับ"
        return
    try:
        from winrt.windows.devices.geolocation import Geolocator  # type: ignore
    except Exception as e:
        store.status["loc"] = f"ไม่มีโมดูลตำแหน่ง ({e})"
        return
    while True:
        if store.running:
            try:
                st = await Geolocator.request_access_async()
                if int(st) != 1:
                    raise PermissionError("ปิดอยู่ — เปิด ตั้งค่า › ความเป็นส่วนตัว › ตำแหน่ง")
                pos = await Geolocator().get_geoposition_async()
                c = pos.coordinate
                p = c.point.position
                store.loc = {"lat": p.latitude, "lon": p.longitude, "acc": c.accuracy, "t": time.time()}
                store.ok["loc"], store.status["loc"] = True, f"±{int(c.accuracy)} ม."
            except Exception as e:
                store.ok["loc"], store.status["loc"] = False, f"ยังไม่มีพิกัด ({e})"[:120]
            await asyncio.sleep(30)
        else:
            await asyncio.sleep(1)


class Mic:
    def __init__(self):
        self.stream = None

    def start(self):
        if self.stream or not settings.get("mic", True):
            return
        try:
            import numpy as np  # type: ignore
            import sounddevice as sd  # type: ignore
        except Exception as e:
            store.status["mic"] = f"ไม่มีโมดูลเสียง ({e})"
            return
        sr, nfft = 48000, 8192
        buf = np.zeros(nfft, dtype=np.float32)
        win = np.hanning(nfft).astype(np.float32)
        freqs = np.fft.rfftfreq(nfft, 1 / sr)
        edges = np.geomspace(20, 20000, 97)
        centers = list(np.sqrt(edges[:-1] * edges[1:]))
        state = {"t": 0.0}

        def cb(indata, frames, t, status):
            nonlocal buf
            x = indata[:, 0]
            buf = np.concatenate([buf[len(x):], x])
            now = time.time()
            if now - state["t"] < 0.25:
                return
            state["t"] = now
            spec = np.abs(np.fft.rfft(buf * win)) / nfft
            db = 20 * np.log10(spec + 1e-9)
            bins = []
            for i in range(96):
                m = (freqs >= edges[i]) & (freqs < edges[i + 1])
                bins.append(float(db[m].max()) if m.any() else -120.0)
            store.spectrum, store.spec_freqs = bins, centers
            store.audio_db = float(20 * np.log10(np.sqrt(np.mean(x ** 2)) + 1e-9))
            sc, f0 = E.drone_sound_score(centers, bins)
            snd = store.sound
            if sc >= 45:
                if now - snd["last"] > 3:
                    snd["since"] = now
                snd.update(score=sc, f0=f0, last=now)
            else:
                snd["score"] = sc

        try:
            self.stream = sd.InputStream(samplerate=sr, channels=1, blocksize=2048, callback=cb)
            self.stream.start()
            store.ok["mic"], store.status["mic"] = True, "ทำงาน"
        except Exception as e:
            self.stream = None
            store.ok["mic"], store.status["mic"] = False, f"เปิดไมโครโฟนไม่ได้ ({e})"[:120]

    def stop(self):
        if self.stream:
            try:
                self.stream.stop()
                self.stream.close()
            except Exception:
                pass
        self.stream = None
        store.ok["mic"], store.status["mic"] = False, "หยุด"


mic = Mic()

# ================================================================== RTL-SDR (เสริม) — สเปกตรัมคลื่นวิทยุ
SDR_BANDS = [
    ("433.9 MHz · รีโมต/เซนเซอร์", 433.9e6),
    ("868 MHz · รีโมต (ยุโรป)", 868.0e6),
    ("915 MHz · รีโมต/โทรมาตร", 915.0e6),
    ("978 MHz · UAT อากาศยาน", 978.0e6),
    ("1090 MHz · ADS-B อากาศยาน", 1090.0e6),
    ("1575 MHz · GPS L1 (รบกวน)", 1575.42e6),
    ("100.0 MHz · FM (ทดสอบ)", 100.0e6),
]


class Sdr:
    """อ่านสเปกตรัมจาก RTL-SDR ถ้ามีการต่อ dongle (ไม่บังคับ) — รับอย่างเดียว"""
    def __init__(self):
        self.thread = None

    def ensure(self):
        if self.thread and self.thread.is_alive():
            return
        self.thread = threading.Thread(target=self._loop, daemon=True)
        self.thread.start()

    def _loop(self):
        import numpy as np  # type: ignore
        rf = store.rf
        while True:
            if not rf["on"]:
                time.sleep(0.3)
                continue
            try:
                from rtlsdr import RtlSdr  # type: ignore
            except Exception as e:
                rf["ok"], rf["on"] = False, False
                rf["status"] = f"ต้องติดตั้ง pyrtlsdr และวาง rtlsdr.dll ({type(e).__name__})"
                time.sleep(1)
                continue
            dev = None
            try:
                dev = RtlSdr()
                dev.sample_rate = rf["span"]
                dev.center_freq = rf["center"]
                dev.gain = "auto"
                rf["ok"] = True
                nfft, bins = 2048, 256
                win = np.hanning(nfft)
                while rf["on"]:
                    if abs(dev.center_freq - rf["center"]) > 1:
                        dev.center_freq = rf["center"]
                    x = dev.read_samples(256 * 1024)
                    segs = len(x) // nfft
                    acc = np.zeros(nfft)
                    for i in range(segs):
                        seg = x[i * nfft:(i + 1) * nfft] * win
                        acc += np.abs(np.fft.fftshift(np.fft.fft(seg))) ** 2
                    acc /= max(1, segs)
                    psd = 10 * np.log10(acc / nfft + 1e-12)
                    step = nfft // bins
                    sp = [float(psd[i * step:(i + 1) * step].max()) for i in range(bins)]
                    c = rf["center"] / 1e6
                    sr = rf["span"] / 1e6
                    freqs = list(np.linspace(c - sr / 2, c + sr / 2, bins))
                    pk = int(np.argmax(sp))
                    rf["spectrum"], rf["freqs"] = sp, freqs
                    rf["peak"] = {"mhz": round(freqs[pk], 3), "db": round(sp[pk], 1)}
                    rf["status"] = f"ทำงาน · {c:.3f} MHz · ช่วง {sr:.1f} MHz"
                    rf["last"] = time.time()
                    time.sleep(0.25)
            except Exception as e:
                rf["ok"], rf["on"] = False, False
                rf["status"] = f"เปิด RTL-SDR ไม่ได้ — เสียบ dongle แล้วลองใหม่ ({type(e).__name__})"
            finally:
                if dev is not None:
                    try:
                        dev.close()
                    except Exception:
                        pass
            time.sleep(0.5)


sdr = Sdr()


async def tick_loop():
    while True:
        if store.running:
            store.prune()
        await asyncio.sleep(1)


def run_async():
    loop = asyncio.new_event_loop()
    asyncio.set_event_loop(loop)

    async def main():
        await asyncio.gather(wifi_loop(), ble_loop(), loc_loop(), tick_loop())

    try:
        loop.run_until_complete(main())
    except Exception as e:
        store.event(f"ตัวสแกนหยุดทำงาน: {e}", E.WATCH)


def start_scan():
    with store.lock:
        if store.running:
            return
        store.running = True
        store.start = time.time()
        store.sigs.clear()
        store.ever.clear()
        store.log.clear()
        store.review.clear()
        store.baseline = None
        store.events = []
    store.event(f"เริ่มสแกน · {settings.get('mission')} · {settings.get('place') or 'ไม่ระบุจุด'}")
    mic.start()


def stop_scan():
    store.running = False
    mic.stop()
    for k in ("wifi", "ble", "loc"):
        store.ok[k] = False
        store.status[k] = "หยุด"
    store.event("หยุดสแกน")


# ================================================================== สถานะสำหรับหน้าจอ
def sig_row(v: dict, hide: bool) -> dict:
    s = v["sig"]
    target = v["level"] > E.INFO or v["group"] == "DRONE"
    personal = v["group"] == "BLE" or "ฮอตสปอต" in v["kind"]
    return {"id": s.id, "name": (E.mask_name(s.name, personal) if hide and not target else s.name) or "(ซ่อนชื่อ)",
            "mac": E.mask_mac(s.mac) if hide and not target else s.mac, "band": E.BAND_TH.get(s.band, s.band),
            "ch": E.channel_of(s.freq) if s.band != "ble" else None, "rssi": round(s.rssi), "max": round(s.max),
            "group": v["group"], "kind": v["kind"], "level": v["level"], "why": v["why"], "fresh": v["fresh"],
            "age": round(time.time() - s.last), "random": E.is_random_mac(s.mac)}


def state() -> dict:
    fs = store.findings() if store.running else [f for f in store.log.values() if store.review.get(f["id"]) != "no"]
    lv, lvth = store.area(fs if store.running else [])
    hide = settings.get("hide_mac", True)
    vs = store.views()
    loc = store.loc
    sensors = sum(1 for k in ("wifi", "ble", "mic", "loc") if store.ok[k])
    return {
        "version": E.VERSION, "running": store.running, "start": store.start, "now": time.time(),
        "area": {"level": lv, "th": lvth}, "sensors": sensors, "status": store.status, "ok": store.ok,
        "findings": fs, "groups": store.groups(),
        "signals": sorted([sig_row(v, hide) for v in vs], key=lambda r: (-r["level"], -r["rssi"]))[:600],
        "total": len(vs), "ever": len(store.ever),
        "spectrum": store.spectrum, "spec_freqs": store.spec_freqs, "audio_db": store.audio_db, "sound": store.sound,
        "rf": store.rf, "sdr_bands": [[n, f] for n, f in SDR_BANDS],
        "loc": loc, "mgrs": E.mgrs(loc["lat"], loc["lon"]) if loc else None,
        "events": store.events[:60], "settings": settings, "review": store.review, "baseline": store.baseline is not None,
    }


# ================================================================== รายงาน
def esc(x) -> str:
    return html.escape(str(x if x is not None else ""))


def infographic_svg(groups, area_lvl) -> str:
    """อินโฟกราฟิกภาพรวมสนามคลื่น (ฝังในรายงานแนวนอน)"""
    col = {0: "#4AA8FF", 1: "#8790a0", 2: "#E07A50", 3: "#C8102E"}
    gmap = {g["key"]: g for g in groups}
    threat = ["DRONE", "JAM", "TRACKER", "CAMERA"]
    envk = ["PHONE", "WIFI", "BLE"]
    W, H = 1040, 250
    out = [f'<svg viewBox="0 0 {W} {H}" width="100%" xmlns="http://www.w3.org/2000/svg" font-family="Segoe UI,Leelawadee UI,sans-serif">']
    out.append(f'<rect x="0" y="0" width="{W}" height="{H}" rx="10" fill="#0E1118"/>')
    # ป้ายระดับพื้นที่
    out.append(f'<rect x="16" y="16" width="190" height="218" rx="10" fill="{col[area_lvl]}22" stroke="{col[area_lvl]}"/>')
    out.append(f'<text x="111" y="70" fill="#9AA3B2" font-size="13" text-anchor="middle">สถานะพื้นที่</text>')
    out.append(f'<text x="111" y="130" fill="{col[area_lvl]}" font-size="40" font-weight="700" text-anchor="middle">{["ปกติ","ต้องสงสัย","เฝ้าระวัง","เตือน"][area_lvl]}</text>')
    tot = sum(g["count"] for g in groups if not g["na"])
    out.append(f'<text x="111" y="185" fill="#F5F7FA" font-size="30" font-weight="700" text-anchor="middle">{tot}</text>')
    out.append(f'<text x="111" y="208" fill="#9AA3B2" font-size="12" text-anchor="middle">สัญญาณที่พบ</text>')
    # แท่งภัยที่ต้องดู
    x0, bw = 240, 560
    out.append(f'<text x="{x0}" y="36" fill="#C8102E" font-size="13" font-weight="700">ภัยที่ต้องดู</text>')
    y = 50
    for k in threat:
        g = gmap.get(k, {"short": k, "count": 0, "level": 0})
        frac = min(1.0, g["count"] / 6.0) if g["count"] else 0.02
        out.append(f'<text x="{x0}" y="{y+14}" fill="#C9D3E0" font-size="13">{g["short"]}</text>')
        out.append(f'<rect x="{x0+90}" y="{y+2}" width="{bw-90}" height="14" rx="7" fill="#1d222c"/>')
        out.append(f'<rect x="{x0+90}" y="{y+2}" width="{int((bw-90)*frac)}" height="14" rx="7" fill="{col[g["level"]]}"/>')
        out.append(f'<text x="{x0+bw+8}" y="{y+14}" fill="#F5F7FA" font-size="13" font-weight="700">{g["count"]}</text>')
        y += 30
    # สภาพแวดล้อม
    out.append(f'<text x="{x0}" y="{y+22}" fill="#4AA8FF" font-size="13" font-weight="700">สภาพแวดล้อมคลื่น</text>')
    y += 34
    envmax = max([gmap.get(k, {"count": 0})["count"] for k in envk] + [1])
    for k in envk:
        g = gmap.get(k, {"short": k, "count": 0, "level": 0})
        frac = max(0.02, g["count"] / envmax)
        out.append(f'<text x="{x0}" y="{y+13}" fill="#C9D3E0" font-size="12">{g["short"]}</text>')
        out.append(f'<rect x="{x0+90}" y="{y+2}" width="{bw-90}" height="11" rx="5" fill="#1d222c"/>')
        out.append(f'<rect x="{x0+90}" y="{y+2}" width="{int((bw-90)*frac)}" height="11" rx="5" fill="#4AA8FF"/>')
        out.append(f'<text x="{x0+bw+8}" y="{y+12}" fill="#9AA3B2" font-size="12">{g["count"]}</text>')
        y += 24
    # วงกลมเรดาร์ย่อ
    cx, cy, R = 930, 125, 95
    out.append(f'<circle cx="{cx}" cy="{cy}" r="{R}" fill="#0B0D12" stroke="#223049"/>')
    for rr in (0.4, 0.7, 1.0):
        out.append(f'<circle cx="{cx}" cy="{cy}" r="{int(R*rr)}" fill="none" stroke="#1b2740"/>')
    out.append(f'<line x1="{cx-R}" y1="{cy}" x2="{cx+R}" y2="{cy}" stroke="#1b2740"/><line x1="{cx}" y1="{cy-R}" x2="{cx}" y2="{cy+R}" stroke="#1b2740"/>')
    import math as _m
    pts = [g for g in groups if g["count"] and not g["na"]]
    for i, g in enumerate(pts[:12]):
        ang = i / max(1, len(pts)) * 2 * _m.pi
        rad = R * (0.35 + 0.6 * (1 - min(1, g["level"] / 3)))
        px, py = cx + rad * _m.cos(ang), cy + rad * _m.sin(ang)
        out.append(f'<circle cx="{px:.0f}" cy="{py:.0f}" r="5" fill="{col[g["level"]]}"/>')
    out.append(f'<text x="{cx}" y="{cy+R+22}" fill="#9AA3B2" font-size="11" text-anchor="middle">สนามคลื่นรอบจุด</text>')
    out.append('</svg>')
    return "".join(out)


def report_html(land: bool = False) -> str:
    now = time.time()
    s = settings
    loc = store.loc
    mg = E.mgrs(loc["lat"], loc["lon"]) if loc else None
    groups = store.groups(session=True)
    fs = [f for f in store.log.values() if f["level"] > E.INFO]
    dur = int(((now if store.running else (max([f["last"] for f in store.log.values()] + [store.start]))) - store.start) // 60) if store.start else 0
    mode = ["พื้นที่ชุมชน", "ที่ตั้งหน่วย", "แนวชายแดน"][int(s.get("mode", 1))]
    lvl_css = {3: "l3", 2: "l2", 1: "l1", 0: "l0"}
    hide = s.get("hide_mac", True)

    def grow(g):
        badge = f'<span class="lv {lvl_css[g["level"]]}">{esc(g["level_th"])}</span>' if g["count"] and g["level"] > 0 else \
            ('<span class="mut">ไม่พบ</span>' if not g["count"] else '<span class="mut">ปกติ</span>')
        return f'<tr><td>{"<b>" if g["threat"] and g["count"] else ""}{esc(g["th"])}</td><td>{g["count"] if not g["na"] else "—"}</td><td>{badge}</td><td>{esc(g["note"])}</td></tr>'

    rows_t = "".join(grow(g) for g in groups if g["threat"])
    rows_e = "".join(grow(g) for g in groups if not g["threat"])
    def frow(f):
        st = {"ok": "ยืนยันแล้ว (เจ้าหน้าที่)", "no": "ตรวจแล้วไม่ใช่"}.get(store.review.get(f["id"]), "รอตรวจ")
        macs = "<br>".join(esc(m) for m in f["macs"][:3])
        rid = f.get("rid") or {}
        pos = ""
        if rid.get("lat"):
            pos = f'{rid["lat"]:.5f}, {rid["lon"]:.5f}<br>MGRS {esc(E.mgrs(rid["lat"], rid["lon"]))}<br>(Remote ID พิกัดจริง)'
        conf = f.get("conf")
        conf_s = f'<br><span class="mut">ความเชื่อมั่น {conf}%</span>' if conf is not None else ""
        return (f'<tr><td>{time.strftime("%H:%M", time.localtime(f["first"]))}</td><td><b>{esc(f["title"])}</b><br><span class="mut">{esc(GROUP_SHORT.get(f["group"], ""))}</span></td>'
                f'<td><span class="lv {lvl_css[f["level"]]}">{esc(f["level_th"])}</span>{conf_s}</td><td>{esc(f["why"])}<br><span class="mut">หลักฐาน: {esc(" + ".join(f["evidence"]))}</span></td>'
                f'<td class="mono">{"<br>".join(x for x in (pos, macs) if x) or "—"}</td><td>{esc(st)}</td></tr>')

    # จัดกลุ่มสิ่งที่พบตามประเภท (อากาศยาน/โดรน → รบกวน → ติดตาม → กล้อง → ฯลฯ) แล้วเรียงตามความรุนแรง/เวลา
    frows = ""
    for bkey, bth, members in E.EVENT_BUCKETS:
        grp = sorted([f for f in fs if f["group"] in members], key=lambda f: (-f["level"], f["first"]))
        if not grp:
            continue
        frows += f'<tr class="sec"><td colspan="6">{esc(bth)}</td></tr>'
        frows += "".join(frow(f) for f in grp)
    if not frows:
        frows = '<tr><td colspan="6" class="mut">ไม่พบสิ่งที่ต้องดูระหว่างการสแกน</td></tr>'
    env = ""
    for key in ("WIFI", "BLE"):
        vs = sorted([v for v in store.views(True) if v["group"] == key], key=lambda v: -v["sig"].max)[:5]
        if not vs:
            continue
        env += f'<h3>{esc(E.GROUP_TH[key])} · 5 อันดับแรก (แรงสุด)</h3><table><tr><th>ชื่อ</th><th>MAC</th><th>ย่าน</th><th>dBm</th><th>ประเภท</th></tr>'
        for v in vs:
            r = sig_row(v, hide)
            env += f'<tr><td>{esc(r["name"])}</td><td class="mono">{esc(r["mac"])}</td><td>{esc(r["band"])}</td><td>{r["max"]}</td><td>{esc(r["kind"])}</td></tr>'
        env += "</table>"
    short = '<div class="warn">หมายเหตุ: ระยะเวลาสแกนสั้น (ไม่ถึง 5 นาที) — ผลอาจยังไม่ครบ</div>' if dur < 5 else ""
    bluf = "".join(f"<li>{esc(b)}</li>" for b in store.bluf())
    cls = esc(s.get("classification") or "")
    area_lvl, _ = store.area([f for f in store.log.values() if f["level"] > E.INFO])
    info = f'<h2>ภาพรวมสนามคลื่น (อินโฟกราฟิก)</h2><div class="info">{infographic_svg(groups, area_lvl)}</div>' if land else ""
    page_size = "A4 landscape" if land else "A4"
    return f"""<!doctype html><html lang="th"><head><meta charset="utf-8"><title>รายงาน SEEN.JEOC Desktop</title>
<style>
@page{{size:{page_size};margin:12mm}}body{{font-family:"Leelawadee UI","Segoe UI",Tahoma,sans-serif;color:#1b1f27;font-size:11pt;margin:0;padding:18px;background:#fff}}
.info{{margin:8px 0;border:1px solid #d7dde8;border-radius:10px;overflow:hidden}}
.flag{{display:flex;height:5px;margin-bottom:10px}}.flag i{{flex:1}}.flag i:nth-child(1){{background:#E5141E}}.flag i:nth-child(2){{background:#14213D}}.flag i:nth-child(3){{background:#4AA8FF}}
.hd{{display:flex;align-items:center;gap:12px;font-size:9.5pt;color:#5b6372}}.hd img{{height:52px}}.hd .r{{margin-left:auto;text-align:right}}
h1{{font-size:17pt;color:#14213D;border-bottom:2px solid #14213D;padding-bottom:4px;margin:10px 0 6px}}h2{{font-size:12.5pt;color:#14213D;margin:14px 0 6px}}h3{{font-size:10.5pt;color:#14213D;margin:10px 0 4px}}
.meta{{font-size:9.5pt;color:#5b6372}}.bluf{{background:#14213D;color:#fff;border-radius:8px;padding:8px 14px;margin:8px 0}}.bluf b{{color:#F1D38F}}.bluf ul{{margin:4px 0;padding-left:18px}}
table{{width:100%;border-collapse:collapse;font-size:9.5pt;margin:4px 0}}th{{background:#14213D;color:#fff;text-align:left;padding:5px 6px;font-weight:600}}td{{border-bottom:1px solid #dde2ea;padding:4px 6px;vertical-align:top}}
tr.sec td{{background:#eef2f9;color:#14213D;font-weight:700}}tr.sec.t td{{background:#fdecee;color:#C8102E}}
.lv{{font-size:8.5pt;font-weight:700;padding:1px 6px;border-radius:4px;white-space:nowrap}}.l3{{background:#C8102E;color:#fff}}.l2{{border:1.5px solid #C8102E;color:#C8102E}}.l1{{border:1.5px solid #14213D;color:#14213D}}
.mut{{color:#8790a0;font-size:9pt}}.mono{{font-family:Consolas,monospace;font-size:8.5pt}}.warn{{color:#C8102E;font-weight:700;font-size:9.5pt;margin:4px 0}}
.sum{{border:2px solid #14213D;border-radius:8px;padding:8px 12px;margin-top:12px}}.sign{{margin-top:28px;text-align:right;line-height:1.9}}
.bar{{position:sticky;top:0;background:#14213D;padding:8px;text-align:right;margin:-18px -18px 12px}}.bar button{{font:inherit;background:#4AA8FF;border:0;border-radius:8px;padding:7px 16px;font-weight:700;cursor:pointer}}
@media print{{.bar{{display:none}}body{{padding:0}}}}
</style></head><body>
<div class="bar"><a href="/report{'' if land else '?o=land'}" style="color:#A9D3FF;margin-right:14px;font-size:9.5pt">{'↕ สลับเป็นแนวตั้ง' if land else '↔ สลับเป็นแนวนอน + อินโฟกราฟิก'}</a><button onclick="window.print()">พิมพ์ / บันทึกเป็น PDF</button></div>
<div class="flag"><i></i><i></i><i></i></div>
<div class="hd"><img src="/logo.png" alt=""><div><b style="color:#1b1f27;font-size:11pt">{esc(s.get("unit"))}</b><br>{cls or "ใช้ภายในหน่วย"}</div>
<div class="r">SEEN.JEOC Desktop V{E.VERSION}<br>{time.strftime("%d/%m/%Y %H:%M", time.localtime(now))}</div></div>
<h1>สรุปภารกิจตรวจคลื่น · {esc(s.get("mission"))}</h1>
<div class="meta">จุด: <b>{esc(s.get("place") or "ไม่ระบุ")}</b> · เริ่ม {time.strftime("%H:%M", time.localtime(store.start)) if store.start else "—"} · นาน {dur} นาที · ผู้รายงาน {esc(s.get("reporter"))}</div>
<div class="meta">บริบท: {mode} · พบสัญญาณ {len(store.ever)} รายการ{(" · พิกัด " + f"{loc['lat']:.5f}, {loc['lon']:.5f}" + (" · MGRS " + mg if mg else "")) if loc else " · ไม่มีพิกัด"} · เครื่องรับ: คอมพิวเตอร์ (Wi‑Fi/Bluetooth/ไมค์)</div>
{short}
<div class="bluf"><b>สรุปสั้น</b><ul>{bluf}</ul></div>
{info}
<h2>1. สรุปตามกลุ่มคลื่น</h2>
<table><tr><th style="width:26%">กลุ่มคลื่น</th><th style="width:8%">จำนวน</th><th style="width:14%">ระดับสูงสุด</th><th>หมายเหตุ</th></tr>
<tr class="sec t"><td colspan="4">ภัยที่ต้องดู</td></tr>{rows_t}<tr class="sec"><td colspan="4">สภาพแวดล้อมคลื่น (ข้อมูลประกอบ)</td></tr>{rows_e}</table>
<h2>2. สิ่งที่ตรวจพบ</h2>
<table><tr><th>เวลา</th><th>ชื่อ / กลุ่ม</th><th>ระดับ</th><th>รายละเอียด</th><th>พิกัด / MAC</th><th>สถานะ</th></tr>{frows}</table>
{env}
<div class="sum"><b style="color:#14213D">3. สรุป</b><br>{esc(store.bluf()[0])} · เฝ้าระวังต่อเนื่อง</div>
<p class="mut">คัดกรองจากสัญญาณที่คอมพิวเตอร์รับได้ ไม่รวมเสาโทรศัพท์และอากาศยาน · ก่อนเผยแพร่นอกหน่วยให้ปิดพิกัด ชื่อ Wi‑Fi และ MAC</p>
<div class="sign">....................................<br>ผู้รายงาน : {esc(s.get("reporter"))}<br>ตำแหน่ง : {esc(s.get("position"))}</div>
</body></html>"""


GROUP_SHORT = {g[0]: g[2] for g in E.GROUPS}


def csv_text() -> str:
    buf = io.StringIO()
    w = csv.writer(buf)
    w.writerow(["type", "group", "time", "level", "kind", "name", "band", "channel", "rssi_dbm", "max_dbm", "mac", "first_seen", "last_seen", "detail"])
    for f in store.log.values():
        w.writerow(["finding", E.GROUP_TH.get(f["group"], f["group"]), time.strftime("%H:%M:%S", time.localtime(f["first"])), f["level_th"], f["kind"],
                    f["title"], f["band"], "", f["rssi"], f["max"], " ".join(f["macs"]),
                    time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(f["first"])), time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(f["last"])), f["why"]])
    hide = settings.get("hide_mac", True)
    for v in store.views(True):
        r = sig_row(v, hide)
        s = v["sig"]
        w.writerow(["device", E.GROUP_TH.get(v["group"], v["group"]), time.strftime("%H:%M:%S", time.localtime(s.last)), E.LEVEL_TH[v["level"]], v["kind"],
                    r["name"], r["band"], r["ch"] or "", r["rssi"], r["max"], r["mac"],
                    time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(s.first)), time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(s.last)), v["why"]])
    return "\ufeff" + buf.getvalue()


# ================================================================== เว็บเซิร์ฟเวอร์ในเครื่อง
LAST_SEEN = {"t": 0.0}


class H(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def send(self, body, ctype="application/json; charset=utf-8", code=200, extra=None):
        data = body if isinstance(body, bytes) else body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Cache-Control", "no-store")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(data)

    def file(self, name, ctype):
        try:
            with open(os.path.join(BASE, name), "rb") as f:
                self.send(f.read(), ctype)
        except FileNotFoundError:
            self.send("not found", "text/plain", 404)

    def do_GET(self):
        p = urllib.parse.urlparse(self.path).path
        if p in ("/", "/index.html"):
            self.file("ui.html", "text/html; charset=utf-8")
        elif p == "/logo.png":
            self.file("logo_small.png", "image/png")
        elif p == "/api/state":
            LAST_SEEN["t"] = time.time()
            self.send(json.dumps(state(), ensure_ascii=False, default=str))
        elif p == "/report":
            qs = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
            self.send(report_html(land=(qs.get("o", [""])[0] == "land")), "text/html; charset=utf-8")
        elif p == "/api/csv":
            name = f"SEEN_JEOC_Desktop_{time.strftime('%Y%m%d_%H%M')}.csv"
            self.send(csv_text(), "text/csv; charset=utf-8", extra={"Content-Disposition": f'attachment; filename="{name}"'})
        else:
            self.send("not found", "text/plain", 404)

    def do_POST(self):
        # กันเว็บอื่นยิงคำสั่งเข้ามา: รับเฉพาะคำขอจากหน้าโปรแกรมเอง
        if self.headers.get("X-Seen") != "1":
            self.send('{"error":"forbidden"}', code=403)
            return
        p = urllib.parse.urlparse(self.path).path
        n = int(self.headers.get("Content-Length") or 0)
        body = json.loads(self.rfile.read(n) or b"{}") if n else {}
        if p == "/api/start":
            for k in ("mission", "place", "mode", "target"):
                if k in body:
                    settings[k] = body[k]
            save_settings()
            start_scan()
        elif p == "/api/stop":
            stop_scan()
        elif p == "/api/settings":
            settings.update({k: v for k, v in body.items() if k in DEFAULTS})
            save_settings()
            push_signatures()
            if settings.get("mic") and store.running:
                mic.start()
            elif not settings.get("mic"):
                mic.stop()
        elif p == "/api/review":
            fid, v = body.get("id"), body.get("v")
            if v in ("ok", "no"):
                store.review[fid] = v
            else:
                store.review.pop(fid, None)
        elif p == "/api/sdr":
            if "center" in body:
                c = float(body["center"])
                store.rf["center"] = c * 1e6 if c < 1e6 else c
            if "span" in body:
                store.rf["span"] = max(0.25e6, float(body["span"]))
            if "on" in body:
                store.rf["on"] = bool(body["on"])
                if not store.rf["on"]:
                    store.rf["status"], store.rf["ok"] = "ปิด", False
                else:
                    sdr.ensure()
        elif p == "/api/baseline":
            with store.lock:
                store.baseline = None if store.baseline is not None else set(store.sigs.keys())
        elif p == "/api/quit":
            self.send('{"ok":true}')
            threading.Thread(target=lambda: (time.sleep(0.3), os._exit(0)), daemon=True).start()
            return
        self.send('{"ok":true}')


def port_in_use(port: int) -> bool:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.settimeout(0.3)
        return s.connect_ex(("127.0.0.1", port)) == 0


def edge_path() -> str | None:
    for base in (os.environ.get("ProgramFiles(x86)"), os.environ.get("ProgramFiles"), os.environ.get("LOCALAPPDATA")):
        if base:
            p = os.path.join(base, "Microsoft", "Edge", "Application", "msedge.exe")
            if os.path.exists(p):
                return p
    return None


def open_window(url: str):
    """เปิดเป็นหน้าต่างแอป (ไม่มีแถบที่อยู่) · ปิดหน้าต่าง = ปิดโปรแกรม"""
    edge = edge_path() if IS_WIN else None
    if edge:
        prof = os.path.join(DATA, "window")
        subprocess.Popen([edge, f"--app={url}", f"--user-data-dir={prof}", "--window-size=1440,920",
                          "--no-first-run", "--disable-features=Translate"], creationflags=NO_WINDOW)
        return True
    webbrowser.open(url)
    return False


def selftest():
    """ตรวจตัวโปรแกรมที่สร้างแล้ว (ใช้ใน CI) — เขียนผลลงไฟล์ เพราะโปรแกรมแบบหน้าต่างไม่มีคอนโซล"""
    out = os.path.join(DATA, "selftest.txt")
    lines = []
    real_print = print

    def log(*a):
        lines.append(" ".join(str(x) for x in a))
        try:
            real_print(*a)
        except Exception:
            pass
    globals()["print"] = log
    code = 0
    try:
        _selftest()
    except BaseException as e:      # noqa: BLE001
        log("SELFTEST FAIL:", repr(e))
        code = 1
    with open(out, "w", encoding="utf-8") as f:
        f.write("\n".join(lines))
    os._exit(code)


def _selftest():
    srv = ThreadingHTTPServer(("127.0.0.1", 0), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    threading.Thread(target=run_async, daemon=True).start()
    import urllib.request
    port = srv.server_address[1]
    req = urllib.request.Request(f"http://127.0.0.1:{port}/api/start", data=b"{}", headers={"X-Seen": "1", "Content-Type": "application/json"})
    urllib.request.urlopen(req).read()
    time.sleep(8)
    st = json.loads(urllib.request.urlopen(f"http://127.0.0.1:{port}/api/state").read())
    rep = urllib.request.urlopen(f"http://127.0.0.1:{port}/report").read()
    rep_l = urllib.request.urlopen(f"http://127.0.0.1:{port}/report?o=land").read()
    ui = urllib.request.urlopen(f"http://127.0.0.1:{port}/").read()
    print("SELFTEST landscape report bytes:", len(rep_l), "has svg:", b"<svg" in rep_l)
    print("SELFTEST status:", json.dumps(st["status"], ensure_ascii=False))
    print("SELFTEST groups:", len(st["groups"]), "report bytes:", len(rep), "ui bytes:", len(ui))
    import engine  # noqa
    try:
        import bleak, numpy, sounddevice  # noqa: F401
        print("SELFTEST modules: bleak/numpy/sounddevice OK")
    except Exception as e:
        raise RuntimeError(f"modules: {e}")
    if IS_WIN:
        try:
            from winrt.windows.devices.wifi import WiFiAdapter  # noqa: F401
            from winrt.windows.devices.geolocation import Geolocator  # noqa: F401
            print("SELFTEST winrt OK")
        except Exception as e:
            raise RuntimeError(f"winrt: {e}")
    assert len(st["groups"]) == 10 and len(ui) > 5000 and len(rep) > 2000
    assert b"<svg" in rep_l and len(rep_l) > len(rep) - 500
    assert "rf" in st and "sdr_bands" in st
    print("SELFTEST PASS")


def main():
    if "--selftest" in sys.argv:
        selftest()
        return
    url = f"http://127.0.0.1:{PORT}/"
    if port_in_use(PORT):                 # เปิดอยู่แล้ว → เปิดหน้าต่างเพิ่มอย่างเดียว
        open_window(url)
        return
    srv = ThreadingHTTPServer(("127.0.0.1", PORT), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    threading.Thread(target=run_async, daemon=True).start()
    sdr.ensure()
    if "--demo" in sys.argv:
        import demo
        demo.run(store)
    open_window(url)
    # ปิดหน้าต่างโปรแกรม (ไม่มีหน้าจอเรียกข้อมูลเกิน 20 วินาที) = ปิดโปรแกรมและหยุดสแกน
    t0 = time.time()
    while True:
        time.sleep(2)
        last = LAST_SEEN["t"]
        if (last and time.time() - last > 20) or (not last and time.time() - t0 > 180):
            mic.stop()
            os._exit(0)


if __name__ == "__main__":
    main()
