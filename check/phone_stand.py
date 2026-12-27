"""The phone's half of LinkMeter, played on the computer next to the simulated tablet (which reaches it as 10.0.2.2:8765). Its hotspot comes up some seconds after it was asked."""
import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

STATUS = {"bat": 80, "chg": False, "tmp": 25.0, "holds": [], "vc": 1, "vn": "stand-in", "priv": 2000, "eco": False, "ecoAuto": True, "psm": False, "ecoSys": False, "esys": False, "psmHs": "",
          "wifi": False, "air": False, "airlm": False, "loc": False, "deep": 1, "bt": "off", "lvl": 3, "net": "LTE", "dbm": -95, "warp": {"st": "off"}}


class Phone:
    def __init__(self, starts=6.0, answers=0.3, on_up=None):
        self.hotspot = False
        self.warp = "off"
        self.starts, self.answers, self.on_up = starts, answers, on_up
        self.asked = []  # (time, method, target)
        self.up_at = 0
        phone = self

        class H(BaseHTTPRequestHandler):
            def log_message(self, *a):
                pass

            def say(self, code, o):
                b = json.dumps(o).encode()
                self.send_response(code)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(b)))
                self.end_headers()
                self.wfile.write(b)

            def do_GET(self):
                phone.asked.append((time.time(), "GET", self.path))
                if self.path.split("?")[0] == "/s":
                    self.say(200, dict(STATUS, hs=phone.hotspot, scr=False, warp={"st": phone.warp, "said": ""}))
                else:
                    self.say(404, {"err": "not here"})

            def do_POST(self):
                phone.asked.append((time.time(), "POST", self.path))
                time.sleep(phone.answers)
                if "hotspot_on" in self.path:
                    self.say(200, {"ok": True, "later": True, "out": "Sent. The phone will do it in a moment."})
                    threading.Timer(phone.starts, phone.up).start()
                elif "warp_" in self.path:
                    self.say(200, {"ok": True, "later": True, "out": "Sent. The phone will do it in a moment."})
                    threading.Timer(2.0, lambda: setattr(phone, "warp", "on" if "warp_on" in self.path else "off")).start()
                else:
                    self.say(200, {"ok": True, "out": "OK"})
        self.server = ThreadingHTTPServer(("0.0.0.0", 8765), H)
        self.server.daemon_threads = True
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def up(self):
        if self.on_up:
            self.on_up()
        self.hotspot = True
        self.up_at = time.time()

    def reset(self, starts=None):
        self.hotspot = False
        self.warp = "off"
        self.asked = []
        self.up_at = 0
        if starts is not None:
            self.starts = starts
