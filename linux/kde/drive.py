"""Small, streaming Drive client for the installed Miralier daemon's account."""
import datetime
import hashlib
import http.client
import json
import mimetypes
import os
from pathlib import Path
import re
import socket
import time
import threading
from urllib.parse import urlencode, urlsplit, urljoin

CONFIG = Path(os.getenv("XDG_CONFIG_HOME") or Path.home()/".config")/"2sync"
API = "https://www.googleapis.com/drive/v3/files"
UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
FIELDS = "id,name,mimeType,size,md5Checksum,trashed"
FOLDER = "application/vnd.google-apps.folder"
CHUNK = 8 * 1024**2


def check_id(value):
    if not isinstance(value, str) or not re.fullmatch(r"[a-zA-Z0-9_-]{1,200}", value):
        raise ValueError("Invalid Google Drive file ID.")
    return value


def connect_configured(address, timeout, source_address=None):
    # Ask for address families configured on this machine. Some resolvers
    # return only AAAA when a simultaneous A query times out on IPv4 hosts.
    host, port = address
    answers = socket.getaddrinfo(host, port, type=socket.SOCK_STREAM, flags=socket.AI_ADDRCONFIG)
    last_error = OSError("No reachable address for this server.")
    for family, kind, proto, _, endpoint in answers:
        sock = socket.socket(family, kind, proto)
        try:
            sock.settimeout(timeout)
            if source_address:
                sock.bind(source_address)
            sock.connect(endpoint)
            return sock
        except OSError as exc:
            sock.close()
            last_error = exc
    raise last_error


class Response:
    """Keep the connection alive until the final byte has been consumed."""
    def __init__(self, conn, keep):
        self.keep = keep
        self.conn = conn
        self.raw = conn.getresponse()

    def __getattr__(self, attr):
        return getattr(self.raw, attr)

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        self.close()

    def close(self):
        if self.keep and self.raw.isclosed():
            return
        self.raw.close()
        self.conn.close()


def request(url, method="GET", body=None, headers=None, pool=None):
    target = urlsplit(url)
    if target.scheme != "https" or not target.hostname or target.username is not None:
        raise ValueError("Use a direct HTTPS file link without embedded credentials.")
    key = target.netloc
    conn = pool.get(key) if pool is not None else None
    if conn is None:
        conn = http.client.HTTPSConnection(target.hostname, target.port, timeout=30)
        conn._create_connection = connect_configured
        if pool is not None:
            pool[key] = conn
    try:
        conn.request(method, (target.path or "/") + ("?" + target.query if target.query else ""),
                     body=body, headers={"User-Agent": "2sync-KDE/1", **(headers or {})})
        if conn.sock:
            conn.sock.settimeout(90)
        return Response(conn, pool is not None)
    except BaseException:
        conn.close()
        raise


def source(url):
    for _ in range(8):
        response = request(url)
        if response.status in (301, 302, 303, 307, 308) and response.getheader("Location"):
            url = urljoin(url, response.getheader("Location"))
            response.close()
            continue
        mime = response.headers.get_content_type()
        if response.status != 200 or mime in ("text/html", "application/xhtml+xml"):
            response.close()
            raise ValueError(f"Expected a direct file link. Received {response.status} ({mime}).")
        return response
    raise ValueError("Too many redirects.")


def trusted(url):
    p = urlsplit(url)
    if p.scheme != "https" or p.netloc not in ("www.googleapis.com", "upload.googleapis.com",
                                               "content.googleapis.com"):
        raise ValueError("Unexpected Drive server.")


def result(response):
    with response:
        if response.status not in (200, 201):
            raise ValueError(f"Google returned HTTP {response.status}. Check sign-in, permissions and Drive space.")
        return json.load(response)


class Drive:
    def __init__(self):
        self.connections = threading.local()
        self.token = json.loads((CONFIG/"token.json").read_text())
        expiry = self.token.get("expiry", "1970-01-01T00:00:00Z")
        self.until = datetime.datetime.fromisoformat(expiry).timestamp()

    def access(self):
        if time.time() + 90 >= self.until:
            creds = json.loads((CONFIG/"credentials.json").read_text())["installed"]
            data = urlencode(dict(client_id=creds["client_id"], client_secret=creds.get("client_secret",""),
                                  grant_type="refresh_token", refresh_token=self.token["refresh_token"]))
            tok = result(request("https://oauth2.googleapis.com/token", "POST", data,
                                 {"Content-Type": "application/x-www-form-urlencoded"}))
            self.token["access_token"] = tok["access_token"]
            self.until = time.time() + tok["expires_in"]
        return self.token["access_token"]

    def call(self, url, method="GET", body=None, headers=None):
        trusted(url)
        pool = self.connections.__dict__
        for retry in range(3):
            try:
                response = request(url, method, body,
                                   {"Authorization": "Bearer " + self.access(), **(headers or {})}, pool)
            except (OSError, http.client.HTTPException):
                if method != "GET" or retry == 2:
                    raise
                time.sleep(1)
                continue
            if response.status != 401 or retry == 2:
                return response
            response.close()
            self.until = 0

    def get(self, fid):
        meta = result(self.call(API + "/" + check_id(fid) + "?" + urlencode({"fields": FIELDS})))
        if meta.get("trashed"):
            raise ValueError("The Drive file is in Trash.")
        return meta

    def media(self, fid, byte_range=None):
        return self.call(API + "/" + check_id(fid) + "?alt=media",
                         headers={"Range": byte_range} if byte_range else {})

    def items(self, parent, extra=""):
        params = dict(q=f"'{check_id(parent)}' in parents and trashed = false" + extra,
                      fields=f"nextPageToken,files({FIELDS})", pageSize=1000, spaces="drive")
        while True:
            page = result(self.call(API + "?" + urlencode(params)))
            for item in page.get("files", []):
                kind = item.get("mimeType", "")
                if kind == FOLDER or not kind.startswith("application/vnd.google-apps."):
                    yield item
            if not page.get("nextPageToken"):
                break
            params["pageToken"] = page["nextPageToken"]

    def inbox(self):
        name = "2sync Downloads"
        matches = list(self.items("root", f" and name = '{name}' and mimeType = '{FOLDER}'"))
        if len(matches) > 1:
            raise ValueError("More than one 2sync Downloads folder exists in My Drive.")
        if matches:
            return matches[0]["id"]
        return self.create(name, "root")["id"]

    def create(self, name, parent, mime=FOLDER):
        metadata = dict(name=name, parents=[check_id(parent)], mimeType=mime)
        return result(self.call(API + "?" + urlencode({"fields": FIELDS}), "POST",
                                json.dumps(metadata).encode(), {"Content-Type": "application/json"}))

    def upload(self, stream, name, total, mime, progress, parent=None):
        if not name or "/" in name or name in (".", ".."):
            raise ValueError("Choose a valid file name.")
        mime = mimetypes.guess_type(name)[0] or mime or "application/octet-stream"
        parent = self.inbox() if parent is None else check_id(parent)
        if total == 0:
            if stream.read(1):
                raise ValueError("Source changed size during upload.")
            meta = self.create(name, parent, mime)
            if int(meta.get("size", -1)) != 0:
                raise ValueError("Could not verify the empty file.")
            return meta
        headers = {"Content-Type": "application/json", "X-Upload-Content-Type": mime}
        if total is not None:
            headers["X-Upload-Content-Length"] = str(total)
        url = UPLOAD + "?" + urlencode(dict(uploadType="resumable", fields=FIELDS))
        body = json.dumps(dict(name=name, parents=[parent])).encode()
        with self.call(url, "POST", body, headers) as reply:
            if reply.status not in (200, 201):
                raise ValueError(f"Drive declined the upload (HTTP {reply.status}).")
            session = reply.getheader("Location")
            if not session:
                raise ValueError("Drive did not start an upload session.")
            trusted(session)
            reply.read()
        return self.send(session, stream, mime, total, progress)

    def send(self, session, stream, mime, total, progress):
        # One byte of lookahead also supports chunked sources without a known length.
        offset, carry = 0, b""
        digest = hashlib.md5()
        while True:
            block = carry + stream.read(CHUNK + 1 - len(carry))
            data, carry = block[:CHUNK], block[CHUNK:]
            end = offset + len(data)
            if not data or (total is not None and (end > total or (not carry and end != total))):
                raise ValueError("Source ended early or changed size. Retry with a fresh link.")
            if not carry:
                total = end
            digest.update(data)
            size = str(total) if total is not None else "*"
            start = offset
            probe = False
            for attempt in range(6):
                if attempt:
                    time.sleep(min(2**(attempt-1), 8))
                payload = b"" if probe else data[start-offset:]
                span = "*" if probe else f"{start}-{end-1}"
                try:
                    with self.call(session, "PUT", payload,
                                   {"Content-Range": f"bytes {span}/{size}", "Content-Type": mime}) as r:
                        if r.status in (200, 201):
                            meta = result(r)
                            if carry or int(meta["size"]) != end or meta.get("md5Checksum") != digest.hexdigest():
                                raise ValueError("Drive finished the upload but verification failed. Check the file on Drive.")
                            progress(end, total)
                            return meta
                        if r.status >= 500 or r.status == 429:
                            probe = True
                            continue
                        if r.status != 308:
                            raise ValueError(f"Drive upload failed (HTTP {r.status}).")
                        r.read()
                        match = re.fullmatch(r"bytes=0-(\d+)", r.getheader("Range", ""))
                        start = int(match[1])+1 if match else 0
                        if not offset <= start <= end:
                            raise ValueError("Drive reported an inconsistent upload offset.")
                        if start == end and carry:
                            break
                        probe = start == end
                except (OSError, http.client.HTTPException):
                    probe = True
            else:
                raise ValueError("Transfer interrupted. Check Drive before retrying.")
            offset = end
            progress(offset, total)
