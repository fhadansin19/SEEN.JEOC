"""SEEN.JEOC Desktop — ตัวจัดประเภทและสรุปผล (ไม่ขึ้นกับ Windows ทดสอบบนเครื่องใดก็ได้)

กติกาเดียวกับแอป Android V7.9:
- รับสัญญาณอย่างเดียว
- "เตือน" ต้องมีหลักฐาน: Remote ID หรือ วิทยุ + เสียงตรงกัน
- เสียงอย่างเดียว / Wi-Fi อย่างเดียว = "เฝ้าระวัง · ยังไม่ยืนยัน"
- แยก 10 กลุ่มคลื่น (เพิ่มหมวดโทรศัพท์มือถือเหมือนมือถือ)
- คลังลายเซ็นสัญญาณแก้ไขได้ · ปุ่มยืนยันโดรน + ค่าความเชื่อมั่น % · เสียงกรองเข้มขึ้น
"""
from __future__ import annotations

import math
import re
import threading
import time
from dataclasses import dataclass, field

VERSION = "7.9.1"

# ---------------------------------------------------------------- ระดับ
INFO, SUSPECT, WATCH, ALERT = 0, 1, 2, 3
LEVEL_TH = {INFO: "ปกติ", SUSPECT: "ต้องสงสัย", WATCH: "เฝ้าระวัง", ALERT: "เตือน"}

GROUPS = [  # key, ชื่อ, สั้น, เป็นกลุ่มภัย
    ("DRONE", "โดรน / รีโมต", "โดรน", True),
    ("JAM", "การรบกวน / GNSS", "รบกวน", True),
    ("TRACKER", "อุปกรณ์ติดตาม", "ติดตาม", True),
    ("CAMERA", "กล้อง / ดักฟัง", "กล้อง", True),
    ("PHONE", "โทรศัพท์มือถือ", "มือถือ", False),
    ("WIFI", "Wi‑Fi จุดกระจาย", "Wi‑Fi", False),
    ("BLE", "Bluetooth อุปกรณ์ส่วนตัว", "Bluetooth", False),
    ("CELL", "เสาโทรศัพท์มือถือ", "เสา", False),
    ("AIR", "อากาศยาน (ADS‑B)", "อากาศยาน", False),
    ("UNKNOWN", "ไม่ทราบประเภท", "ไม่ทราบ", False),
]
GROUP_TH = {g[0]: g[1] for g in GROUPS}

# ---------------------------------------------------------------- ฐานข้อมูล (ตรงกับ DroneDb.kt / Sweep.kt)
DRONE_PATTERNS = [
    "TELLO", "RMTT", "DJI", "MAVIC", "SPARK", "PHANTOM", "INSPIRE", "AVATA",
    "PARROT", "BEBOP", "ANAFI", "DISCO", "SKYCONTROLLER", "SKYDIO", "AUTEL", "EVO_",
    "YUNEEC", "TYPHOON", "HUBSAN", "SYMA", "EACHINE", "SJRC", "POTENSIC", "SNAPTAIN",
    "HOLY STONE", "HOLYSTONE", "JJRC", "MJX", "WIFI_UAV", "WIFI-UAV", "WIFIUAV", "UAV",
    "DRONE", "FPV", "E58", "E88", "4DRC", "RUKO", "FIMI", "XIAOMI_FIMI", "ZINO", "HOVERAIR",
]
ACCESSORY = [
    ("DJI RS", "กิมบอล DJI RS"), ("DJI-RS", "กิมบอล DJI RS"), ("RONIN", "กิมบอล DJI Ronin"),
    ("OSMO", "กล้อง/กิมบอล DJI Osmo"), ("POCKET", "กล้อง DJI Pocket"), ("DJI ACTION", "กล้อง DJI Action"),
    ("DJI MIC", "ไมค์ DJI Mic"), ("DJI-MIC", "ไมค์ DJI Mic"), ("DJI SDR", "ระบบส่งภาพ DJI SDR"),
]
SUSPECT_PATTERNS = ["RC_", "RC-", "GIMBAL", "CAMERA-", "GOPRO", "HDZERO", "WALKSNAIL"]
DRONE_OUI = {
    "60:60:1F": "DJI", "34:D2:62": "DJI", "48:1C:B9": "DJI", "E4:7A:2C": "DJI",
    "58:B8:58": "DJI", "04:A8:5A": "DJI", "9C:5A:8A": "DJI",
    "90:03:B7": "Parrot", "A0:14:3D": "Parrot", "00:12:1C": "Parrot",
    "00:26:7E": "Parrot", "90:3A:E6": "Parrot", "38:1D:14": "Skydio", "EC:5B:CD": "Autel",
}
CAM_NAME = re.compile(
    "HIK|DAHUA|IPC|CAM(?!P|BOD|EL|RY|ILLE|BRIDGE|ARO)|EZVIZ|IMOU|V380|TAPO|YI_|DVR|NVR|WYZE|YOOSEE|ICSEE|CAMHI|LOOKCAM|"
    "HDWIFI|HD-WIFI|HD_WIFI|MINIDV|SPY|P2P|JX-|BK72|ESP[-_]|UNIVIEW|UNV[-_]|TIANDY|XMEYE|HIVIEW|JOOAN|EYE4|REOLINK|"
    "IMILAB|MIJIA|ANNKE|HISEEU|VICOHOME|AOSU|EUFY|CLOUDEDGE|LITOKAM|HIKVISION|WATASHI|PSI[-_]|INFOSAT|TUYA[-_]?CAM|SMARTLIFE[-_]?CAM"
)
PERSONAL_NAME = re.compile(r"ของ|IPHONE|GALAXY|OPPO|VIVO|REDMI|XIAOMI|POCO|REALME|HUAWEI|PIXEL|INFINIX|'S |’S |ANDROIDAP|HOTSPOT", re.I)
COMPANY = {0x004C: "Apple", 0x0006: "Microsoft", 0x0075: "Samsung", 0x00E0: "Google", 0x0087: "Garmin",
           0x0157: "Huami", 0x038F: "Xiaomi", 0x027D: "Huawei", 0x0171: "Amazon", 0x02E5: "Espressif"}

# หมวดโทรศัพท์มือถือ (เหมือน SigCat.PHONE ในแอป) — จับจากชื่อยี่ห้อ/รุ่น
PHONE_NAME = re.compile(
    r"IPHONE|GALAXY\s?[ASZMFJ]\d|GALAXY\s?NOTE|GALAXY\s?FOLD|GALAXY\s?FLIP|PIXEL\s?\d|"
    r"REDMI|POCO\b|REALME|\bOPPO|\bVIVO|INFINIX|TECNO|\bMI\s?\d|XIAOMI\s?\d|"
    r"HONOR\b|HUAWEI\s?(P\d|MATE|NOVA)|NOTHING\s?PHONE|ONEPLUS|ROG\s?PHONE", re.I)

# ---------------------------------------------------------------- คลังลายเซ็นสัญญาณ (ผู้ใช้แก้ไขได้ · เหมือน Prefs ในแอป)
USER_DRONE_NAMES: list[str] = []   # ชื่อ/คำที่ให้ถือว่าเป็นโดรน
USER_DRONE_OUIS: list[str] = []    # OUI (3 ไบต์แรก เช่น 60:60:1F) ที่ให้ถือว่าเป็นโดรน
USER_NOT_DRONE: list[str] = []     # ชื่อ/คำ/MAC ที่ให้ยกเว้น (ไม่ใช่โดรน)


def set_signatures(names, ouis, not_drone):
    """รับ 3 ลิสต์ (หรือข้อความหลายบรรทัด) แล้วเก็บแบบตัวพิมพ์ใหญ่"""
    def norm(v):
        if isinstance(v, str):
            v = v.replace(",", "\n").splitlines()
        return [x.strip().upper() for x in (v or []) if x and x.strip()]

    def norm_oui(v):
        out = []
        for x in norm(v):
            hexd = re.sub(r"[^0-9A-F]", "", x)        # ยอมรับทั้งมี/ไม่มี ':'
            if len(hexd) >= 6:
                out.append(f"{hexd[0:2]}:{hexd[2:4]}:{hexd[4:6]}")
            else:
                out.append(x)
        return out
    global USER_DRONE_NAMES, USER_DRONE_OUIS, USER_NOT_DRONE
    USER_DRONE_NAMES, USER_DRONE_OUIS, USER_NOT_DRONE = norm(names), norm_oui(ouis), norm(not_drone)


def band_of(freq_mhz: float | None, ble: bool = False) -> str:
    if ble:
        return "ble"
    if not freq_mhz:
        return "wifi24"
    if freq_mhz < 3000:
        return "wifi24"
    if freq_mhz < 5925:
        return "wifi5"
    return "wifi6"


BAND_TH = {"wifi24": "2.4 GHz", "wifi5": "5 GHz", "wifi6": "6 GHz", "ble": "BLE"}


def channel_of(freq_mhz: float | None) -> int | None:
    if not freq_mhz:
        return None
    f = int(round(freq_mhz))
    if 2412 <= f <= 2472:
        return (f - 2407) // 5
    if f == 2484:
        return 14
    if 5150 <= f <= 5900:
        return (f - 5000) // 5
    if 5925 <= f <= 7125:
        return (f - 5950) // 5
    return None


def is_random_mac(mac: str) -> bool:
    try:
        return bool(int(mac[0:2], 16) & 0x02)
    except ValueError:
        return False


def mask_mac(mac: str) -> str:
    return "xx:xx:xx:xx:" + mac[-5:] if len(mac) >= 5 else mac


def mask_name(n: str, personal: bool = False) -> str:
    if not n or n.startswith("("):
        return n
    if personal or PERSONAL_NAME.search(n):
        return n[:3].rstrip() + "…"
    return n


def dist_word(dbm: float) -> str:
    if dbm >= -55:
        return "ใกล้มาก"
    if dbm >= -67:
        return "ใกล้"
    if dbm >= -78:
        return "กลาง"
    return "ไกล"


# ค่าความเชื่อมั่น % (เหมือนมิเตอร์ confPct ในแอป) — ประเมินจากหลักฐาน ไม่ใช่ความน่าจะเป็นจริง
def conf_pct(f: dict, confirmed: bool = False, cleared: bool = False) -> int:
    if cleared:
        return 5
    if confirmed:
        return 95
    ev = f.get("evidence") or []
    if (f.get("rid") is not None) or ("Remote ID" in ev):
        return 92
    base = {ALERT: 85, WATCH: 55, SUSPECT: 35, INFO: 12}.get(f.get("level", 0), 12)
    if "เสียง" in ev and len(ev) > 1:   # วิทยุ + เสียงตรงกัน
        base += 6
    if f.get("max") is not None and f["max"] > -60:   # สัญญาณแรง/ใกล้
        base += 3
    return max(5, min(95, base))


# จัดกลุ่มเหตุการณ์/สิ่งที่พบตามประเภท (เหมือนรายงานมือถือ V7.9)
EVENT_BUCKETS = [
    ("DRONE", "อากาศยาน / โดรน", ("DRONE", "AIR")),
    ("JAM", "คลื่นรบกวน / GNSS", ("JAM",)),
    ("TRACKER", "อุปกรณ์ติดตาม", ("TRACKER",)),
    ("CAMERA", "กล้อง / ดักฟัง", ("CAMERA",)),
    ("PHONE", "โทรศัพท์ / Wi‑Fi / Bluetooth", ("PHONE", "WIFI", "BLE", "CELL")),
    ("OTHER", "อื่นๆ", ("UNKNOWN",)),
]


def bucket_of(group: str) -> str:
    for key, _th, members in EVENT_BUCKETS:
        if group in members:
            return key
    return "OTHER"


def bucket_order(group: str) -> int:
    for i, (_k, _th, members) in enumerate(EVENT_BUCKETS):
        if group in members:
            return i
    return len(EVENT_BUCKETS)


# ---------------------------------------------------------------- Remote ID (ASTM F3411) — ตรงกับ RemoteId.kt
def _u16(b, i):
    return b[i] | (b[i + 1] << 8)


def _i32(b, i):
    v = b[i] | (b[i + 1] << 8) | (b[i + 2] << 16) | (b[i + 3] << 24)
    return v - (1 << 32) if v & 0x80000000 else v


def _ascii(b, off, n):
    out = []
    for c in b[off:off + n]:
        if c == 0:
            break
        if 32 <= c <= 126:
            out.append(chr(c))
    return "".join(out).strip()


def parse_remote_id(data: bytes, d: dict, off: int = 2, depth: int = 0) -> dict:
    """data = service data ของ UUID 0xFFFA (ไบต์แรก 0x0D, ไบต์สองตัวนับ)"""
    if depth == 0 and (len(data) < 3 or data[0] != 0x0D):
        return d
    if off >= len(data):
        return d
    t = (data[off] & 0xF0) >> 4
    if t == 0xF:
        if depth > 0 or off + 3 > len(data):
            return d
        size = data[off + 1] or 25
        for i in range(data[off + 2]):
            o = off + 3 + i * size
            if o + size <= len(data):
                parse_remote_id(data, d, o, depth + 1)
        return d
    if off + 25 > len(data):
        return d
    if t == 0:
        s = _ascii(data, off + 2, 20)
        if s:
            d["uas_id"] = s
    elif t == 1:
        flags = data[off + 1]
        ew, mult = (flags >> 1) & 1, flags & 1
        dr = data[off + 2]
        if dr <= 179:
            d["heading"] = dr + (180 if ew else 0)
        sp = data[off + 3]
        if sp != 255:
            d["speed"] = sp * 0.25 if mult == 0 else sp * 0.75 + 63.75
        lat, lon = _i32(data, off + 5) * 1e-7, _i32(data, off + 9) * 1e-7
        if lat or lon:
            d["lat"], d["lon"] = lat, lon
        h = _u16(data, off + 17)
        if h:
            d["height"] = h * 0.5 - 1000
    elif t == 4:
        lat, lon = _i32(data, off + 2) * 1e-7, _i32(data, off + 6) * 1e-7
        if lat or lon:
            d["op_lat"], d["op_lon"] = lat, lon
    elif t == 5:
        s = _ascii(data, off + 2, 20)
        if s:
            d["operator"] = s
    return d


# ---------------------------------------------------------------- MGRS (ตรวจเทียบไลบรารี mgrs แล้ว)
def mgrs(lat: float, lon: float, digits: int = 4) -> str | None:
    if lat is None or lon is None or not (-80 <= lat <= 84):
        return None
    A, F, K0 = 6378137.0, 1 / 298.257223563, 0.9996
    bands, cols, rows = "CDEFGHJKLMNPQRSTUVWX", "ABCDEFGHJKLMNPQRSTUVWXYZ", "ABCDEFGHJKLMNPQRSTUV"
    zone = int(math.floor((lon + 180) / 6)) + 1
    band = bands[min(int((lat + 80) / 8), len(bands) - 1)]
    e2 = F * (2 - F)
    ep2 = e2 / (1 - e2)
    phi, lam = math.radians(lat), math.radians(lon)
    lam0 = math.radians((zone - 1) * 6 - 180 + 3)
    n = A / math.sqrt(1 - e2 * math.sin(phi) ** 2)
    t = math.tan(phi) ** 2
    c = ep2 * math.cos(phi) ** 2
    a = math.cos(phi) * (lam - lam0)
    m = A * ((1 - e2 / 4 - 3 * e2 ** 2 / 64 - 5 * e2 ** 3 / 256) * phi
             - (3 * e2 / 8 + 3 * e2 ** 2 / 32 + 45 * e2 ** 3 / 1024) * math.sin(2 * phi)
             + (15 * e2 ** 2 / 256 + 45 * e2 ** 3 / 1024) * math.sin(4 * phi)
             - (35 * e2 ** 3 / 3072) * math.sin(6 * phi))
    E = K0 * n * (a + (1 - t + c) * a ** 3 / 6 + (5 - 18 * t + t * t + 72 * c - 58 * ep2) * a ** 5 / 120) + 500000
    N = K0 * (m + n * math.tan(phi) * (a * a / 2 + (5 - t + 9 * c + 4 * c * c) * a ** 4 / 24
                                       + (61 - 58 * t + t * t + 600 * c - 330 * ep2) * a ** 6 / 720))
    if lat < 0:
        N += 1e7
    s = (zone - 1) % 6
    ci = (int(E // 1e5) - 1 + (s % 3) * 8) % 24
    ri = (int(N // 1e5) + (0 if s % 2 == 0 else 5)) % 20
    div = 10 ** (5 - digits)
    return f"{zone}{band} {cols[ci]}{rows[ri]} {int((E % 1e5) // div):0{digits}d} {int((N % 1e5) // div):0{digits}d}"


# ---------------------------------------------------------------- สัญญาณ
@dataclass
class Sig:
    id: str
    band: str
    mac: str
    name: str = ""
    rssi: float = -100.0
    max: float = -100.0
    freq: float | None = None
    first: float = field(default_factory=time.time)
    last: float = field(default_factory=time.time)
    hits: int = 0
    cat: str = ""               # ประเภทย่อยจากข้อมูลโฆษณา BLE เช่น "AirTag (แท็กติดตาม)"
    vendor: str = ""
    tracker: bool = False
    rid: dict | None = None     # ข้อมูล Remote ID ที่ถอดได้
    hist: list = field(default_factory=list)


def classify_ble(name: str, mfg: dict, uuids: list, service_data: dict) -> dict:
    """คืน dict(cat, vendor, tracker, rid_bytes)"""
    up = [u.upper() for u in uuids]
    short = [u[4:8] if len(u) >= 8 else u for u in up]
    sd = {k.upper()[4:8] if len(k) >= 8 else k.upper(): v for k, v in (service_data or {}).items()}
    if "FFFA" in sd or "FFFA" in short:
        return {"cat": "Remote ID โดรน", "vendor": "", "tracker": False, "rid": sd.get("FFFA")}
    if "FEED" in short or "FEEC" in short:
        return {"cat": "อุปกรณ์ติดตาม (Tile)", "vendor": "Tile", "tracker": True}
    if "FD5A" in short:
        return {"cat": "อุปกรณ์ติดตาม (SmartTag)", "vendor": "Samsung", "tracker": True}
    for cid, data in (mfg or {}).items():
        vendor = COMPANY.get(cid, f"0x{cid:04X}")
        if cid == 0x004C and data:
            typ = data[0]
            if typ == 0x12:
                st = (data[2] & 0x30) if len(data) > 2 else -1
                if st == 0x10:
                    return {"cat": "AirTag (แท็กติดตาม)", "vendor": "Apple", "tracker": True}
                if st == 0x30:
                    return {"cat": "แท็กติดตาม Find My (อุปกรณ์เสริม)", "vendor": "Apple", "tracker": True}
                return {"cat": "เครือข่าย Find My (อุปกรณ์ Apple ทั่วไป)", "vendor": "Apple", "tracker": False}
            return {"cat": {0x07: "หูฟัง Apple", 0x10: "อุปกรณ์ Apple (iPhone/iPad/Mac)", 0x02: "iBeacon",
                            0x09: "Apple AirPlay"}.get(typ, "อุปกรณ์ Apple"), "vendor": "Apple", "tracker": False}
        return {"cat": f"อุปกรณ์ {vendor}", "vendor": vendor, "tracker": False}
    if "FE2C" in short:
        return {"cat": "อุปกรณ์ Google Fast Pair", "vendor": "Google", "tracker": False}
    if "180D" in short:
        return {"cat": "อุปกรณ์สุขภาพ (ชีพจร)", "vendor": "", "tracker": False}
    return {"cat": "BLE" if not name else "อุปกรณ์ BLE", "vendor": "", "tracker": False}


def classify_sig(s: Sig, now: float) -> dict:
    """จัดประเภท + ระดับ + เหตุผล ของสัญญาณหนึ่งตัว"""
    up = (s.name or "").upper()
    mac3 = s.mac.upper()[:8]
    macU = s.mac.upper()
    not_drone = any(n and (n in up or n == mac3 or n == macU) for n in USER_NOT_DRONE)
    user_drone = (not not_drone) and (mac3 in USER_DRONE_OUIS or any(n and n in up for n in USER_DRONE_NAMES))
    g, lvl, why, kind = "UNKNOWN", INFO, "", "ทั่วไป"
    if s.band == "ble":
        if s.rid is not None:
            g, kind = "DRONE", "Remote ID"
            lvl, why = ALERT, "มี Remote ID ยืนยันว่าเป็นโดรน"
        elif s.tracker:
            g, kind = "TRACKER", s.cat
            near_for = now - s.first
            if near_for >= 600 and s.max > -75:
                lvl, why = SUSPECT, f"แท็กติดตามอยู่ใกล้เครื่องนี้ต่อเนื่อง {int(near_for // 60)} นาที — ตรวจว่าเป็นของใคร"
            else:
                why = "แท็กติดตามในพื้นที่ (ยังไม่อยู่ใกล้นาน)"
        elif (any(p in up for p in DRONE_PATTERNS) or user_drone) and not not_drone and not any(a[0] in up for a in ACCESSORY):
            g, kind, lvl, why = "DRONE", "ชื่อ BLE เข้าข่ายโดรน/รีโมต", WATCH, \
                ("ตรงคลังลายเซ็นของหน่วย — ยังไม่ยืนยัน" if user_drone else "หลักฐานแหล่งเดียว (ชื่อ BLE) — ยังไม่ยืนยัน")
        elif PHONE_NAME.search(up) or s.cat == "อุปกรณ์ Apple (iPhone/iPad/Mac)":
            g, kind, why = "PHONE", "โทรศัพท์มือถือ", "อุปกรณ์ส่วนตัว (โทรศัพท์)"
        elif s.cat.startswith("อุปกรณ์") or s.cat in ("หูฟัง Apple", "iBeacon", "Apple AirPlay") or "Find My" in s.cat:
            g, kind = "BLE", s.cat
        else:
            g, kind = ("BLE" if s.name else "UNKNOWN"), (s.cat or "BLE")
        return {"group": g, "level": lvl, "why": why, "kind": kind}

    # Wi-Fi
    for p, label in ACCESSORY:
        if p in up:
            return {"group": "WIFI", "level": INFO, "why": f"อุปกรณ์เสริม: {label} (ไม่ใช่โดรน)", "kind": label}
    if up.startswith("RID-") or up.startswith("RID_"):
        return {"group": "DRONE", "level": ALERT, "why": "Remote ID (Wi‑Fi) ชื่อเครือข่าย RID-…", "kind": "Remote ID (Wi‑Fi)"}
    vend = DRONE_OUI.get(mac3)
    hit = next((p for p in DRONE_PATTERNS if p in up), None)
    if (vend or hit or user_drone) and not not_drone:
        src = ("ผู้ผลิต " + vend if vend else ("ชื่อ " + hit if hit else "คลังลายเซ็นของหน่วย"))
        return {"group": "DRONE", "level": WATCH,
                "why": f"หลักฐานแหล่งเดียว ({src}) — ยังไม่ยืนยัน",
                "kind": f"Wi‑Fi โดรน/รีโมต{' (' + vend + ')' if vend else ''}"}
    hidden = not s.name
    if not hidden and CAM_NAME.search(up):
        if s.max < -78:
            return {"group": "CAMERA", "level": INFO, "kind": "ชื่อเข้าข่ายกล้อง IP/IoT",
                    "why": f"สัญญาณอ่อน ({int(s.max)} dBm) อยู่ไกล — น่าจะเป็นกล้องบ้าน/ร้านใกล้เคียง"}
        return {"group": "CAMERA", "level": SUSPECT, "kind": "ชื่อเข้าข่ายกล้อง IP/IoT",
                "why": "คัดกรองจากชื่อ — ยังไม่ยืนยัน ต้องตรวจด้วยสายตา/เครื่องตรวจเฉพาะ"}
    if hidden and s.max > -60 and now - s.first >= 300:
        return {"group": "CAMERA", "level": SUSPECT, "kind": "Wi‑Fi ซ่อนชื่อ แรงผิดปกติ",
                "why": "ซ่อนชื่อ สัญญาณแรงและอยู่ต่อเนื่อง ≥5 นาที — อาจเป็นอุปกรณ์ซ่อน (ยังไม่ยืนยัน)"}
    if any(p in up for p in SUSPECT_PATTERNS):
        return {"group": "UNKNOWN", "level": INFO, "kind": "ชื่อคล้ายอุปกรณ์ถ่ายภาพ/รีโมต", "why": "ชื่อคล้ายอุปกรณ์เสริม — ข้อมูลประกอบ"}
    if not hidden and PHONE_NAME.search(up):
        return {"group": "PHONE", "level": INFO, "why": "อุปกรณ์ส่วนตัว (โทรศัพท์)", "kind": "โทรศัพท์มือถือ (Wi‑Fi)"}
    personal = bool(PERSONAL_NAME.search(s.name or ""))
    if personal:
        return {"group": "PHONE", "level": INFO, "why": "", "kind": "ฮอตสปอตมือถือ (Wi‑Fi)"}
    return {"group": "WIFI", "level": INFO, "why": "", "kind": "Wi‑Fi ซ่อนชื่อ" if hidden else "จุดกระจาย Wi‑Fi"}


# ---------------------------------------------------------------- เสียง
def drone_sound_score(freqs, mags_db) -> tuple[float, float]:
    """คะแนนเสียงคล้ายใบพัด (0–100) จากฮาร์มอนิกเรียงชุด f0 80–400 Hz · คืน (score, f0)
    V7.9: กรองเข้มขึ้น — ต้องเห็นฮาร์มอนิกชัด ≥4 ชุดจึงให้คะแนนสูง ลดเตือนลวงจากพัดลม/แอร์"""
    if not freqs:
        return 0.0, 0.0
    noise = sorted(mags_db)[len(mags_db) // 2]
    best, best_f = 0.0, 0.0
    for i, f in enumerate(freqs):
        if not 80 <= f <= 400:
            continue
        if mags_db[i] < noise + 14:          # เดิม +12 — ยอดต้องเด่นกว่าพื้นมากขึ้น
            continue
        hits = 0
        for k in range(2, 8):                # ตรวจฮาร์มอนิกมากขึ้น (2–7 เท่า)
            target = f * k
            j = min(range(len(freqs)), key=lambda x: abs(freqs[x] - target))
            if abs(freqs[j] - target) / target < 0.05 and mags_db[j] > noise + 10:
                hits += 1
        if hits < 2:                         # ฮาร์มอนิกน้อยกว่า 2 ชุด = ไม่ใช่ลักษณะใบพัด
            continue
        sc = hits * 13.0 + min(14.0, mags_db[i] - noise - 14)
        if hits < 4:                         # ยังไม่เข้าเกณฑ์เสียงใบพัดชัด — กดคะแนนไม่ให้ถึงเกณฑ์เตือน
            sc = min(sc, 42.0)
        sc = min(75.0, sc)
        if sc > best:
            best, best_f = sc, f
    return best, best_f


# ---------------------------------------------------------------- สถานะกลาง
class Store:
    def __init__(self):
        self.lock = threading.RLock()
        self.sigs: dict[str, Sig] = {}
        self.ever: dict[str, Sig] = {}
        self.running = False
        self.start = 0.0
        self.baseline: set[str] | None = None
        self.status = {"wifi": "ยังไม่เริ่ม", "ble": "ยังไม่เริ่ม", "mic": "ยังไม่เริ่ม", "loc": "ยังไม่เริ่ม"}
        self.ok = {"wifi": False, "ble": False, "mic": False, "loc": False}
        self.loc: dict | None = None
        self.spectrum: list = []
        self.spec_freqs: list = []
        self.audio_db = -100.0
        self.sound = {"score": 0.0, "f0": 0.0, "since": 0.0, "last": 0.0}
        # RTL-SDR (เสริม) — สเปกตรัมคลื่นวิทยุเมื่อต่อ dongle
        self.rf = {"on": False, "center": 433.9e6, "span": 2.4e6, "spectrum": [], "freqs": [],
                   "status": "ปิด", "ok": False, "peak": None, "last": 0.0}
        self.review: dict[str, str] = {}
        self.log: dict[str, dict] = {}       # findings ทั้งรอบภารกิจ
        self.events: list = []
        self.counts_hist: list = []          # (t, wifi_n, ble_n) ใช้ตรวจรบกวน
        self.jam_since = 0.0

    # ------------------------------------------------------------ รับข้อมูล
    def put(self, sid: str, band: str, mac: str, name: str, rssi: float, freq=None, **extra):
        now = time.time()
        with self.lock:
            s = self.sigs.get(sid) or self.ever.get(sid)
            if s is None:
                s = Sig(sid, band, mac.upper(), name or "", rssi, rssi, freq, now, now)
            s.name = name or s.name
            s.rssi, s.max, s.freq, s.last = rssi, max(s.max, rssi), freq or s.freq, now
            s.hits += 1
            s.hist = (s.hist + [rssi])[-120:]
            for k, v in extra.items():
                setattr(s, k, v)
            self.sigs[sid] = s
            self.ever[sid] = s

    def prune(self):
        now = time.time()
        with self.lock:
            for k in [k for k, s in self.sigs.items() if now - s.last > (40 if s.band == "ble" else 75)]:
                del self.sigs[k]
            w = sum(1 for s in self.sigs.values() if s.band != "ble")
            b = sum(1 for s in self.sigs.values() if s.band == "ble")
            self.counts_hist = (self.counts_hist + [(now, w, b)])[-120:]

    def event(self, text: str, level: int = INFO, group: str = "OTHER"):
        with self.lock:
            self.events = ([{"t": time.time(), "text": text, "level": level,
                             "group": group, "bucket": bucket_of(group)}] + self.events)[:200]

    # ------------------------------------------------------------ สรุป
    def views(self, session=False):
        now = time.time()
        with self.lock:
            src = list((self.ever if session else self.sigs).values())
            fresh = set() if self.baseline is None else {s.id for s in src if s.id not in self.baseline}
        out = []
        for s in src:
            c = classify_sig(s, now)
            out.append({"sig": s, **c, "fresh": s.id in fresh})
        return out

    def findings(self) -> list[dict]:
        """สิ่งที่ตรวจพบตอนนี้ (รวม MAC ของเครื่องเดียวกัน) + บันทึกลงรอบภารกิจ"""
        now = time.time()
        vs = [v for v in self.views() if v["level"] > INFO or v["group"] == "DRONE"]
        groups: dict[str, list] = {}
        for v in vs:
            s = v["sig"]
            base = re.sub(r"[ _-]?(2\.?4\s?G(HZ)?|5\s?G(HZ)?|6\s?G(HZ)?|EXT)$", "", s.name.upper()).strip()
            key = v["group"] + ":" + (base if base else s.mac[3:14])
            groups.setdefault(key, []).append(v)
        out = []
        snd = self.sound
        sound_on = now - snd["last"] < 8 and snd["score"] >= 45
        for key, lst in groups.items():
            best = max(lst, key=lambda v: (v["level"], v["sig"].max))
            s = best["sig"]
            lvl, why = best["level"], best["why"]
            evidence = sorted({"Remote ID" if v["sig"].rid is not None or v["kind"].startswith("Remote ID") else
                               ("Bluetooth" if v["sig"].band == "ble" else "Wi‑Fi") for v in lst})
            if best["group"] == "DRONE" and lvl == WATCH and sound_on:
                lvl, why = ALERT, "ยืนยัน 2 ชนิดเซนเซอร์: วิทยุ + เสียงใบพัดตรงกัน"
                evidence.append("เสียง")
            fid = "f-" + key
            rid = next((v["sig"].rid for v in lst if v["sig"].rid), None)
            f = {
                "id": fid, "group": best["group"], "level": lvl, "level_th": LEVEL_TH[lvl],
                "title": (f"โดรน {rid.get('uas_id', '')}".strip() if rid else (s.name or best["kind"])),
                "kind": best["kind"], "why": why, "evidence": evidence,
                "rssi": round(s.rssi), "max": round(s.max), "dist": dist_word(s.rssi),
                "macs": sorted({v["sig"].mac for v in lst}), "n": len(lst),
                "band": BAND_TH.get(s.band, s.band), "first": min(v["sig"].first for v in lst), "last": max(v["sig"].last for v in lst),
                "rid": rid,
            }
            rv = self.review.get(fid)
            if rv == "no":
                continue
            f["conf"] = conf_pct(f, confirmed=(rv == "ok"))
            out.append(f)
        # เสียงอย่างเดียว
        if sound_on and not any(f["group"] == "DRONE" for f in out):
            out.append({"id": "f-sound", "group": "DRONE", "level": WATCH, "level_th": LEVEL_TH[WATCH],
                        "title": "เสียงคล้ายใบพัด", "kind": "เสียงจากไมโครโฟน",
                        "why": f"เสียงอย่างเดียว (f0 ≈ {int(snd['f0'])} Hz) — ยังไม่ยืนยัน อาจเป็นพัดลม/เครื่องยนต์",
                        "evidence": ["เสียง"], "rssi": None, "max": None, "dist": "—", "macs": [], "n": 1,
                        "band": "เสียง", "first": snd["since"], "last": snd["last"], "rid": None, "conf": 45})
        # รบกวน: Wi-Fi และ BLE หายพร้อมกันต่อเนื่อง ≥20 วิ
        hist = self.counts_hist
        if len(hist) > 10:
            prev = [h for h in hist if now - h[0] > 30]
            if prev and max(h[1] for h in prev) >= 5 and max(h[2] for h in prev) >= 5 and hist[-1][1] == 0 and hist[-1][2] == 0:
                self.jam_since = self.jam_since or now
            else:
                self.jam_since = 0.0
            if self.jam_since and now - self.jam_since >= 20:
                out.append({"id": "f-jam", "group": "JAM", "level": ALERT, "level_th": LEVEL_TH[ALERT],
                            "title": "Wi‑Fi และ Bluetooth หายพร้อมกัน", "kind": "อาจถูกรบกวนสัญญาณ",
                            "why": f"สัญญาณทุกย่านหายพร้อมกัน {int(now - self.jam_since)} วินาที", "evidence": ["Wi‑Fi", "Bluetooth"],
                            "rssi": None, "max": None, "dist": "—", "macs": [], "n": 1, "band": "หลายย่าน",
                            "first": self.jam_since, "last": now, "rid": None, "conf": 85})
        out.sort(key=lambda f: (-f["level"], f["first"]))
        with self.lock:
            for f in out:
                old = self.log.get(f["id"])
                if old is None:
                    if f["level"] >= SUSPECT:
                        self.event(f"{LEVEL_TH[f['level']]}: {f['title']} — {f['why']}", f["level"], f["group"])
                    self.log[f["id"]] = dict(f)
                else:
                    keep_first = old["first"]
                    old.update(f)
                    old["first"] = keep_first
                    old["level"] = max(old.get("level_max", old["level"]), f["level"])
                    old["level_max"] = old["level"]
                    old["level_th"] = LEVEL_TH[old["level"]]
        return out

    def groups(self, session=False) -> list[dict]:
        vs = self.views(session)
        fs = [f for f in (self.log.values() if session else self.findings()) if self.review.get(f["id"]) != "no"]
        out = []
        for key, th, short, threat in GROUPS:
            gv = [v for v in vs if v["group"] == key]
            gf = [f for f in fs if f["group"] == key]
            lvl = max([v["level"] for v in gv] + [f["level"] for f in gf] + [INFO])
            n = len(gf) if (threat and gf) else len(gv)
            if key in ("CELL", "AIR"):
                note = "ต้องใช้มือถือ / RTL‑SDR (คอมพิวเตอร์รับไม่ได้)"
            elif n == 0:
                note = "ไม่พบ"
            elif key == "WIFI":
                b = {}
                for v in gv:
                    b[v["sig"].band] = b.get(v["sig"].band, 0) + 1
                hid = sum(1 for v in gv if not v["sig"].name)
                top = max((v["sig"].max for v in gv), default=-100)
                note = " · ".join(f"{BAND_TH[k]} {b[k]}" for k in ("wifi24", "wifi5", "wifi6") if k in b) + \
                    (f" · ซ่อนชื่อ {hid}" if hid else "") + f" · แรงสุด {int(top)} dBm"
            elif key == "BLE":
                c = {}
                for v in gv:
                    c[v["kind"]] = c.get(v["kind"], 0) + 1
                note = " · ".join(f"{k} {n2}" for k, n2 in sorted(c.items(), key=lambda x: -x[1])[:3])
            elif gf:
                f0 = max(gf, key=lambda f: f["level"])
                note = f"{f0['title']}: {f0['why']}"
            else:
                note = f"เห็น {len(gv)} อุปกรณ์ · ไม่เข้าเกณฑ์เฝ้าระวัง"
            out.append({"key": key, "th": th, "short": short, "threat": threat, "count": n, "level": lvl,
                        "level_th": LEVEL_TH[lvl], "note": note, "fresh": sum(1 for v in gv if v["fresh"]),
                        "na": key in ("CELL", "AIR")})
        return out

    def area(self, fs: list[dict]) -> tuple[int, str]:
        lv = max([f["level"] for f in fs] + [INFO])
        return lv, {ALERT: "เตือน", WATCH: "เฝ้าระวัง", SUSPECT: "ต้องสงสัย", INFO: "ปกติ"}[lv]

    def bluf(self) -> list[str]:
        fs = [f for f in self.log.values() if f["level"] > INFO and self.review.get(f["id"]) != "no"]
        out = []
        for g in ("DRONE", "JAM", "TRACKER", "CAMERA"):
            lst = [f for f in fs if f["group"] == g]
            if not lst:
                continue
            if g == "DRONE":
                # เขียนตามหลักฐานของแต่ละรายการ ไม่รวมเป็นก้อนเดียว
                rid = [f for f in lst if f["rid"]]
                staff = [f for f in lst if not f["rid"] and self.review.get(f["id"]) == "ok"]
                rest = [f for f in lst if f not in rid and f not in staff]
                multi = [f for f in rest if f["level"] == ALERT]
                sound = [f for f in rest if f["level"] < ALERT and f["evidence"] == ["เสียง"]]
                radio = [f for f in rest if f["level"] < ALERT and f["evidence"] != ["เสียง"]]
                if rid:
                    out.append(f"พบโดรน {len(rid)} ลำ (Remote ID ยืนยัน)")
                if staff:
                    out.append(f"พบโดรน {len(staff)} รายการ (เจ้าหน้าที่ยืนยันแล้ว)")
                if multi:
                    out.append(f"พบโดรน {len(multi)} รายการ (วิทยุ + เสียงใบพัดตรงกัน)")
                if radio:
                    out.append(f"พบสัญญาณลักษณะโดรน {len(radio)} รายการ (ยังไม่ยืนยัน)")
                if sound:
                    out.append("ได้ยินเสียงคล้ายใบพัด (ยังไม่ยืนยัน) — อาจเป็นเสียงพัดลม/เครื่องยนต์ในพื้นที่")
            elif g == "JAM":
                out.append("Wi‑Fi และ Bluetooth หายพร้อมกัน — อาจถูกรบกวนสัญญาณ")
            elif g == "TRACKER":
                out.append(f"แท็กติดตามอยู่ใกล้นาน {len(lst)} รายการ — ตรวจว่าเป็นของใคร")
            else:
                out.append(f"อุปกรณ์เข้าข่ายกล้อง/ดักฟัง {len(lst)} รายการ (คัดกรอง ยังไม่ยืนยัน)")
        if not out:
            out.append("ไม่พบสิ่งผิดปกติระหว่างการสแกน · พื้นที่ปกติ")
        out.append("รับสัญญาณอย่างเดียว · ตรวจด้วย Wi‑Fi/Bluetooth/ไมโครโฟนของคอมพิวเตอร์")
        return out
