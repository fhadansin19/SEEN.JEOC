"""ข้อมูลจำลองสำหรับทดสอบหน้าจอ (python seen_desktop.py --demo) — ไม่ใช่สัญญาณจริง"""
import random
import threading
import time

import engine as E


def run(store):
    def loop():
        rnd = random.Random(7)
        aps = [("TrueGigatex_2.4G", "A4:2B:B0:11:22:%02X", 2437), ("AIS_Fibre_5G", "64:6E:97:33:44:%02X", 5180),
               ("Office-WiFi", "C8:3A:35:10:20:%02X", 2412), ("", "D2:11:22:33:44:%02X", 5745),
               ("IPC-HD-3F2A", "3C:84:6A:5E:11:%02X", 2462), ("TELLO-E4BC70", "60:A4:B7:E4:BC:%02X", 2437),
               ("iPhone ของสมชาย", "7A:11:22:33:44:%02X", 2437), ("scout food camp bkc", "84:3C:99:E0:8F:%02X", 2412)]
        while True:
            if store.running:
                for i, (n, m, f) in enumerate(aps):
                    for k in range(2 if i in (1, 5) else 1):
                        mac = m % (0x70 + k)
                        store.put("w-" + mac, E.band_of(f + (k * 2800 if i == 1 and k else 0)), mac, n,
                                  rnd.uniform(-80, -50) if i != 5 else rnd.uniform(-58, -52), f)
                for j in range(25):
                    mac = "D%X:%02X:%02X:%02X:%02X:%02X" % (j % 16, j, 2, 3, 4, 5)
                    store.put("b-" + mac, "ble", mac, "", rnd.uniform(-95, -60), 2440.0,
                              cat="เครือข่าย Find My (อุปกรณ์ Apple ทั่วไป)" if j % 3 else "อุปกรณ์ Samsung",
                              vendor="Apple", tracker=False)
                store.put("b-F1:AA:BB:CC:DD:EE", "ble", "F1:AA:BB:CC:DD:EE", "", -68.0, 2440.0,
                          cat="AirTag (แท็กติดตาม)", vendor="Apple", tracker=True)
                rid = {"uas_id": "1581F5FJD239C00X0000", "lat": 13.8790, "lon": 100.5980, "height": 85, "op_lat": 13.8771, "op_lon": 100.5955}
                store.put("b-E8:11:22:33:44:55", "ble", "E8:11:22:33:44:55", "", -71.0, 2440.0,
                          cat="Remote ID โดรน", vendor="", tracker=False, rid=rid)
                store.loc = {"lat": 13.87787, "lon": 100.59659, "acc": 20, "t": time.time()}
                for k in store.ok:
                    store.ok[k] = True
                store.status.update(wifi="ทำงาน (จำลอง)", ble="ทำงาน (จำลอง)", mic="ทำงาน (จำลอง)", loc="±20 ม. (จำลอง)")
                freqs = [20 * (1000 ** (i / 95)) for i in range(96)]
                spec = [-95 + rnd.uniform(0, 6) for _ in freqs]
                for h in range(1, 6):
                    idx = min(range(96), key=lambda x: abs(freqs[x] - 160 * h))
                    spec[idx] = -48 - h * 3
                store.spectrum, store.spec_freqs, store.audio_db = spec, freqs, -42.0
                sc, f0 = E.drone_sound_score(freqs, spec)
                store.sound.update(score=sc, f0=f0, last=time.time(), since=store.sound["since"] or time.time())
            time.sleep(1)

    threading.Thread(target=loop, daemon=True).start()
