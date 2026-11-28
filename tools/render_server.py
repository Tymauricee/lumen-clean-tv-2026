#!/usr/bin/env python3
"""
Offline renderer back end for render.html.

Serves the lumen folder (so the page can load the shared shaders) and takes
frames over one WebSocket connection: the page converts each frame to YUV 4:2:0
on the GPU, sends it, and waits for an "ok" before rendering the next one, so
nothing piles up in the browser. Frames go straight into ffmpeg (x265, 10 bit),
which writes a 3840x2160, 60 fps HEVC clip for the projector's 4K video plane.

Only the Python standard library is used.

Usage:
    python render_server.py <lumen dir> <ffmpeg.exe> <output dir> [port]
"""
import base64
import hashlib
import http.server
import json
import os
import re
import struct
import subprocess
import sys
import threading
import time
from urllib.parse import parse_qs, urlparse

ROOT, FFMPEG, OUT = sys.argv[1], sys.argv[2], sys.argv[3]
PORT = int(sys.argv[4]) if len(sys.argv) > 4 else 8770
WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
# only the renderer page served from here may connect (a website in the same browser may not)
ORIGINS = {f"http://127.0.0.1:{PORT}", f"http://localhost:{PORT}"}
NAME = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,80}$")


def safe_name(name):
    """A clip or picture name that stays inside the output folder."""
    if not NAME.match(name) or ".." in name:
        raise ValueError(f"unzulässiger Name: {name!r}")
    return name
os.makedirs(OUT, exist_ok=True)
last_frame = [time.time(), False]


def log(msg):
    print(msg, flush=True)


def encoder(name, w, h, fps, fmt):
    out = os.path.join(OUT, name + ".mp4")
    args = [
        FFMPEG, "-hide_banner", "-loglevel", "error", "-y",
        # yuv420p10le from the 10-bit packer (yuv420p from the old one)
        "-f", "rawvideo", "-pix_fmt", fmt, "-s", f"{w}x{h}", "-r", str(fps), "-i", "-",
        "-vf", "format=yuv420p10le",
        "-c:v", "libx265", "-preset", "medium", "-crf", "16", "-profile:v", "main10",
        # HEVC level 5.1 main tier: what the projector's decoder is specified for at 4K60
        # the colour description goes into the HEVC stream itself: without it the projector's
        # decoder assumes BT.2020 for 10-bit video and shows BT.709 colours oversaturated
        "-x265-params", "level-idc=51:vbv-maxrate=40000:vbv-bufsize=60000:keyint=120:min-keyint=60:aq-mode=3:"
                        "colorprim=bt709:transfer=bt709:colormatrix=bt709:range=limited:log-level=error",
        "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv",
        "-tag:v", "hvc1", "-movflags", "+faststart", "-an", out,
    ]
    return subprocess.Popen(args, stdin=subprocess.PIPE), out


def unmask(data, mask):
    n = len(data)
    m = int.from_bytes((mask * (n // 4 + 1))[:n], "little")
    return (int.from_bytes(data, "little") ^ m).to_bytes(n, "little")


def watchdog():
    while True:
        time.sleep(10)
        if last_frame[1] and time.time() - last_frame[0] > 30:
            log("[stall] seit 30 s kein Bild mehr")
            last_frame[0] = time.time()


class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=ROOT, **kwargs)

    def log_message(self, fmt, *args):
        pass

    # ---------------------------------------------------------------- websocket

    def do_GET(self):
        if urlparse(self.path).path != "/ws" or self.headers.get("Upgrade", "").lower() != "websocket":
            return super().do_GET()
        if self.headers.get("Origin") not in ORIGINS:
            self.send_error(403)
            return
        key = self.headers["Sec-WebSocket-Key"]
        accept = base64.b64encode(hashlib.sha1((key + WS_GUID).encode()).digest()).decode()
        self.wfile.write(
            b"HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
            + f"Sec-WebSocket-Accept: {accept}\r\n\r\n".encode()
        )
        self.wfile.flush()
        self.session()
        self.close_connection = True

    def read_exact(self, n):
        buf = self.rfile.read(n)
        if buf is None or len(buf) < n:
            raise ConnectionError("socket closed")
        return buf

    def recv(self):
        """One complete message (continuation frames joined): (opcode, payload)."""
        parts, opcode = [], None
        while True:
            b1, b2 = self.read_exact(2)
            op, ln = b1 & 0x0F, b2 & 0x7F
            if ln == 126:
                ln = struct.unpack(">H", self.read_exact(2))[0]
            elif ln == 127:
                ln = struct.unpack(">Q", self.read_exact(8))[0]
            mask = self.read_exact(4) if b2 & 0x80 else None
            payload = self.read_exact(ln) if ln else b""
            if mask:
                payload = unmask(payload, mask)
            if op == 8:
                return 8, b""
            if op in (9, 10):            # ping / pong
                continue
            if opcode is None:
                opcode = op
            parts.append(payload)
            if b1 & 0x80:
                return opcode, b"".join(parts)

    def send_text(self, text):
        data = text.encode()
        head = bytes([0x81, len(data)]) if len(data) < 126 else bytes([0x81, 126]) + struct.pack(">H", len(data))
        self.wfile.write(head + data)
        self.wfile.flush()

    def session(self):
        proc, out, name, frames, total, started = None, "", "", 0, 0, time.time()
        try:
            while True:
                op, payload = self.recv()
                if op == 8:
                    break
                if op == 1:
                    msg = json.loads(payload.decode())
                    if msg["cmd"] == "start":
                        name, total = safe_name(msg["name"]), msg["frames"]
                        proc, out = encoder(name, msg["w"], msg["h"], msg["fps"], msg.get("fmt", "yuv420p"))
                        frames, started = 0, time.time()
                        last_frame[0], last_frame[1] = time.time(), True
                        log(f"[start] {name} {msg['w']}x{msg['h']} {total} Bilder -> {out}")
                        self.send_text("ok")
                    elif msg["cmd"] == "done":
                        proc.stdin.close()
                        code = proc.wait()
                        size = os.path.getsize(out) if os.path.exists(out) else 0
                        last_frame[1] = False
                        log(f"[done] {name}: exit {code}, {size / 1e6:.0f} MB, {(time.time() - started) / 60:.1f} min")
                        self.send_text(json.dumps({"ok": code == 0, "bytes": size}))
                    elif msg["cmd"] == "log":
                        log(f"[page] {msg['text']}")
                        self.send_text("ok")
                else:
                    proc.stdin.write(payload)
                    frames += 1
                    last_frame[0] = time.time()
                    if frames % 300 == 0:
                        rate = frames / max(.001, time.time() - started)
                        log(f"[{name}] {frames}/{total}  {rate:.1f} Bilder/s  noch {(total - frames) / max(.001, rate) / 60:.1f} min")
                    self.send_text("ok")
        except Exception as e:  # noqa: BLE001 - report every failure
            log(f"[error] {type(e).__name__}: {e}")
            last_frame[1] = False
        finally:
            # a page that went away mid-clip leaves an encoder waiting for frames and
            # an unfinished file: stop the encoder and remove the file, so a retry starts clean
            if proc is not None and proc.poll() is None:
                try:
                    proc.kill()
                    proc.wait(10)
                except Exception:  # noqa: BLE001
                    pass
                try:
                    if out and os.path.exists(out):
                        os.remove(out)
                except OSError:
                    pass
                log(f"[abort] {name}: Encoder gestoppt, unfertige Datei entfernt")

    # ---------------------------------------------------------------- PNG test frames

    def do_POST(self):
        u = urlparse(self.path)
        q = {k: v[0] for k, v in parse_qs(u.query).items()}
        if u.path != "/png":
            self.send_error(404)
            return
        if self.headers.get("Origin") not in ORIGINS:
            self.send_error(403)
            return
        n = int(self.headers.get("Content-Length", 0))
        data = self.rfile.read(n)
        w, h = int(q["w"]), int(q["h"])
        out = os.path.join(OUT, safe_name(q.get("name", "")) + ".png")
        p = subprocess.run(
            [FFMPEG, "-hide_banner", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgba",
             "-s", f"{w}x{h}", "-i", "-", "-vf", "vflip", "-frames:v", "1", out],
            input=data,
        )
        log(f"[png] {out} exit {p.returncode}")
        body = json.dumps({"ok": p.returncode == 0}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    threading.Thread(target=watchdog, daemon=True).start()
    log(f"render server on http://127.0.0.1:{PORT}  (out: {OUT})")
    http.server.ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
