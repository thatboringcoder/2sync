"""Pass only a short-lived random loopback URL to mpv, never an OAuth token."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import re
import secrets
import shutil
import subprocess
import threading


def play(client, fid):
    info = client.get(fid)
    if not info["mimeType"].startswith(("audio/", "video/")):
        raise ValueError("Streaming is for video and audio. Make other files available offline to open them.")
    path = "/" + secrets.token_urlsafe(32)

    class Stream(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def do_HEAD(self):
            if self.path != path:
                return self.send_error(404)
            self.send_response(200)
            self.send_header("Content-Length", str(int(info["size"])))
            self.send_header("Content-Type", info["mimeType"])
            self.send_header("Accept-Ranges", "bytes")
            self.end_headers()

        def do_GET(self):
            if self.path != path:
                return self.send_error(404)
            span = self.headers.get("Range")
            if span and not re.fullmatch(r"bytes=\d+-\d*", span):
                return self.send_error(416)
            try:
                with client.media(fid, span) as response:
                    if response.status not in (200, 206):
                        return self.send_error(502)
                    self.send_response(response.status)
                    for key in ("Content-Length", "Content-Range", "Content-Type"):
                        if response.getheader(key):
                            self.send_header(key, response.getheader(key))
                    self.send_header("Accept-Ranges", "bytes")
                    self.end_headers()
                    shutil.copyfileobj(response, self.wfile, 128*1024)
            except (ConnectionError, TimeoutError):
                pass

    with ThreadingHTTPServer(("127.0.0.1", 0), Stream) as server:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        try:
            run = subprocess.Popen(["mpv", "--no-config", "--cache-on-disk=no", "--ytdl=no",
                                  "--demuxer-max-bytes=32MiB", "--demuxer-max-back-bytes=8MiB",
                                  "--title="+info["name"], "--", f"http://127.0.0.1:{server.server_port}{path}"],
                                 stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            try:
                run.wait()
            finally:
                if run.poll() is None:
                    run.terminate()
            if run.returncode:
                raise ValueError("mpv could not play this file.")
        finally:
            server.shutdown()
