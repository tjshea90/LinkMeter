"""A tablet played on the computer: it speaks LinkMeter's own requests to the simulated phone (through adb forward), so what the phone answers and when can be read exactly."""
import json
import re
import socket
import struct
import threading
import time
import urllib.parse

TOKEN = "00112233445566778899aabbccddeeff"


class Refused(Exception):
    pass


class Conn:
    def __init__(self, port, method, target, timeout=30, body=b""):
        self.s = socket.create_connection(("127.0.0.1", port), 5)
        self.s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        self.s.settimeout(timeout)
        self.s.sendall(("%s %s HTTP/1.0\r\nX-Token: %s\r\nContent-Length: %d\r\n\r\n" % (method, target, TOKEN, len(body))).encode() + body)
        self.f = self.s.makefile("rb")
        first = self.f.readline().decode("latin1")
        if not first:
            raise Refused("closed without an answer")
        self.code = int(first.split()[1])
        self.head = {}
        while True:
            l = self.f.readline().decode("latin1").strip()
            if not l:
                break
            k, _, v = l.partition(":")
            self.head[k.strip().lower()] = v.strip()

    def rest(self):
        n = self.head.get("content-length")
        return (self.f.read(int(n)) if n else self.f.read()).decode("utf-8", "replace")

    def close(self):
        try:
            self.s.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        self.s.close()


class Tablet:
    def __init__(self, port=18765, log=print):
        self.port, self.log = port, log
        self.t0 = time.time()

    def ask(self, method, target, timeout=60, body=b""):
        """(code, json or text, seconds)"""
        a = time.time()
        try:
            c = Conn(self.port, method, target, timeout, body)
            t = c.rest()
            c.close()
        except (OSError, Refused) as e:
            return 0, "NO ANSWER: %r" % e, time.time() - a
        try:
            return c.code, json.loads(t), time.time() - a
        except ValueError:
            return c.code, t, time.time() - a

    def switch(self, pkg):
        return self.ask("POST", "/screen/launch?app=%s&rw=novig" % pkg, 40)

    def state(self):
        return self.ask("GET", "/screen/state")


class Video(threading.Thread):
    """One /screen/video request: counts pictures and bytes until it ends."""

    def __init__(self, tab, app, extra="&w=592&h=1024&dpi=170&br=3000000&fps=60&smart=1&fs=100&panel=1&mo=2&kb=1", kind="app"):
        super().__init__(daemon=True)
        self.tab, self.app = tab, app
        self.target = "/screen/video?%s=%s%s" % (kind, app, extra)
        self.code, self.err, self.first, self.pics, self.bytes, self.beats, self.head, self.ended = None, "", None, 0, 0, 0, {}, None
        self.a = time.time()
        self.c = None
        self.stopping = False
        self.last = 0
        self.start()

    def run(self):
        try:
            self.c = Conn(self.tab.port, "GET", self.target, 60)
            self.code, self.head = self.c.code, self.c.head
            self.headed = time.time() - self.a
            if self.code != 200 or "x-video" not in self.head:
                self.err = self.c.rest()[:600]
            else:
                while True:
                    b = self.c.f.read(4)
                    if len(b) < 4:
                        break
                    n = struct.unpack(">i", b)[0]
                    if n == 0:
                        self.beats += 1
                        continue
                    if n < 0:
                        self.err = self.c.f.read(-n).decode("utf-8", "replace")
                        continue
                    d = self.c.f.read(n)
                    if len(d) < n:
                        break
                    if self.first is None:
                        self.first = time.time() - self.a
                    self.pics += 1
                    self.bytes += n
                    self.last = time.time()
        except (OSError, Refused, ValueError) as e:
            if not self.stopping:
                self.err = self.err or repr(e)
        self.ended = time.time() - self.a

    def wait(self, secs=45):
        """Waits for the first picture or the end. True: it shows."""
        end = time.time() + secs
        while time.time() < end and self.first is None and self.ended is None:
            time.sleep(0.02)
        return self.first is not None

    def stop(self):
        self.stopping = True
        if self.c:
            self.c.close()
        self.join(5)

    def said(self):
        return "code %s, first picture %s, %d pictures, %d KB, %d signs of life, ended %s, err %s, %s" % (
            self.code, "%.2f s" % self.first if self.first else None, self.pics, self.bytes // 1024, self.beats, "%.1f s" % self.ended if self.ended else None, self.err[:300],
            {k: v for k, v in self.head.items() if k.startswith("x-")})


class Ctl(threading.Thread):
    """One touch line."""

    def __init__(self, tab, app=True, timeout=30):
        super().__init__(daemon=True)
        self.a = time.time()
        self.lines = []
        self.err = ""
        self.over = None
        self.took = None
        self.c = None
        self.tab, self.app, self.t = tab, app, timeout
        self.start()

    def run(self):
        try:
            self.c = Conn(self.tab.port, "GET", "/screen/ctl" + ("?app=1" if self.app else ""), self.t)
            self.took = time.time() - self.a
            if self.c.code != 200:
                self.err = "%d %s" % (self.c.code, self.c.rest())
            else:
                self.c.s.settimeout(None)
                for l in self.c.f:
                    self.lines.append((time.time() - self.a, l.decode().strip()))
        except (OSError, Refused, ValueError) as e:
            self.err = self.err or repr(e)
            if self.took is None:
                self.took = time.time() - self.a
        self.over = time.time() - self.a

    def up(self, secs=30):
        end = time.time() + secs
        while time.time() < end and self.took is None and self.over is None:
            time.sleep(0.02)
        return self.took is not None and not self.err

    def send(self, l):
        self.c.s.sendall((l + "\n").encode())

    def stop(self):
        if self.c:
            self.c.close()
        self.join(5)
