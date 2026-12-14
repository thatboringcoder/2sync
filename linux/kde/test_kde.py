import hashlib
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch, Mock

import drive
import library
import worker


def metadata(data):
    return dict(id="drive123", name="../../Film 🎬.mp4", size=str(len(data)),
                md5Checksum=hashlib.md5(data).hexdigest(), mimeType="video/mp4")


class Reply(io.BytesIO):
    def __init__(self, status, data=b"", **headers):
        super().__init__(data)
        self.status = status
        self.getheader = headers.get


class Transfers(unittest.TestCase):
    url = "https://www.googleapis.com/upload/drive/v3/files?upload_id=test"

    def setUp(self):
        self.client = object.__new__(drive.Drive)
        self.client.call = Mock()

    @patch.object(drive, "CHUNK", 4)
    def test_unknown_length_lookahead(self):
        for data in (b"123",b"1234",b"12345",b"12345678",b"123456789"):
            final = Reply(200,json.dumps(metadata(data)).encode())
            self.client.call.reset_mock()
            self.client.call.side_effect = [
                Reply(308,Range=f"bytes=0-{n-1}") for n in range(4,len(data),4)] + [final]
            self.client.send(self.url,io.BytesIO(data),"video/mp4",None,Mock())
            parts = self.client.call.call_args_list
            self.assertEqual(b"".join(p.args[2] for p in parts),data)
            self.assertTrue(parts[-1].args[3]["Content-Range"].endswith("/"+str(len(data))))

    @patch.object(drive.time,"sleep")
    def test_resume_after_timeout(self,_):
        data = b"abcdefgh"
        self.client.call.side_effect = [TimeoutError(),Reply(308,Range="bytes=0-2"),
                                        Reply(201,json.dumps(metadata(data)).encode())]
        self.client.send(self.url,io.BytesIO(data),"video/mp4",len(data),Mock())
        self.assertEqual(self.client.call.call_args_list[1].args[3]["Content-Range"],"bytes */8")
        self.assertEqual(self.client.call.call_args.args[2],b"defgh")

    def test_reject_truncated_source(self):
        with self.assertRaises(ValueError):
            self.client.send(self.url,io.BytesIO(b"123"),"video/mp4",4,Mock())
        self.client.call.assert_not_called()

    def test_wrong_upload_hash(self):
        self.client.call.return_value = Reply(200,json.dumps(metadata(b"no")).encode())
        with self.assertRaises(ValueError):
            self.client.send(self.url,io.BytesIO(b"ok"),"video/mp4",2,Mock())

    def test_huge_synthetic_stream(self):
        amount = 1024**3 + 123
        class Generated:
            remaining = amount
            def read(self,n):
                if not 0 < n <= drive.CHUNK+1:
                    raise AssertionError("unbounded read")
                n = min(n,self.remaining)
                self.remaining -= n
                return b'x'*n
        received = 0
        digest = hashlib.md5()
        def sink(url,method,data,headers):
            nonlocal received
            self.assertEqual(method,"PUT")
            self.assertLessEqual(len(data),drive.CHUNK)
            digest.update(data)
            received += len(data)
            if received == amount:
                return Reply(200,json.dumps(dict(size=str(amount),md5Checksum=digest.hexdigest())).encode())
            return Reply(308,Range=f"bytes=0-{received-1}")
        self.client.call.side_effect = None
        self.client.call = sink
        self.client.send(self.url,Generated(),"video/mp4",amount,Mock())
        self.assertEqual(received,amount)

    def test_untrusted_sessions(self):
        for bad in ("http://www.googleapis.com","https://www.googleapis.com.example.org",
                    "https://www.googleapis.com@evil.example"):
            with self.assertRaises(ValueError):
                drive.trusted(bad)

    def test_bad_url(self):
        for bad in ("file:///home/test", "http://test", "https://user:pw@host/"):
            with self.assertRaises(ValueError):
                drive.source(bad)


class Offline(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        self.cfg = root/"config.json"
        self.cfg.write_text('{"folders":[]}')
        p = patch.multiple(library,ROOT=root/"Drive",OFFLINE=root/"Drive"/"Offline",
                           STATE=root/"state",CONFIG=root)
        p.start()
        self.addCleanup(p.stop)
        self.data = b"offline movie"
        self.meta = metadata(self.data)
        self.fid = self.meta["id"]
        self.client = Mock()
        self.client.get.return_value = self.meta
        self.client.media.return_value = Reply(200,self.data)

    def pin(self):
        return Path(library.pin(self.client,self.fid,Mock()))

    def test_lifecycle(self):
        p = self.pin()
        self.assertEqual(p.parent,library.OFFLINE)
        self.assertEqual(p.read_bytes(), self.data)
        self.assertEqual(library.from_path(p),self.fid)
        shortcut = library.paths(self.meta)[0]
        self.assertEqual(library.from_path(shortcut),self.fid)
        library.free(self.client,self.fid,Mock())
        self.assertFalse(p.exists())
        self.assertTrue(shortcut.is_file())
        self.assertEqual(next(library.library())["local"],"")
        self.assertEqual([c[0] for c in self.client.method_calls],["get","media","get"])

    def test_collision(self):
        p = self.pin()
        with self.assertRaises(ValueError):
            self.pin()
        self.assertEqual(p.read_bytes(),self.data)

    def test_changed_local(self):
        path = self.pin()
        path.chmod(0o600)
        path.write_bytes(b"local edits")
        with self.assertRaises(ValueError):
            library.free(self.client,self.fid,Mock())
        self.assertTrue(path.exists())

    def test_changed_remote(self):
        path = self.pin()
        self.client.get.return_value = metadata(b"new")
        with self.assertRaises(ValueError):
            library.free(self.client,self.fid,Mock())
        self.assertTrue(path.exists())

    def test_short_download(self):
        self.client.media.return_value = Reply(200,b"bad")
        with self.assertRaises(ValueError):
            self.pin()
        self.assertEqual(list(library.OFFLINE.iterdir()),[])

    def test_overlap(self):
        self.cfg.write_text(json.dumps(dict(folders=[dict(local_path=str(library.ROOT))])))
        with self.assertRaises(ValueError):
            self.pin()
        with self.assertRaises(ValueError):
            worker.dispatch(dict(op="link",arg=str(library.OFFLINE)))

    def test_symlink(self):
        path = self.pin()
        other = path.with_name("keep-me")
        path.rename(other)
        path.symlink_to(other)
        with self.assertRaises(ValueError):
            library.free(self.client,self.fid,Mock())
        self.assertTrue(other.exists())

    def test_reject_non_desktop(self):
        path = library.CONFIG/"oauth.json"
        path.write_text('{"installed":{"client_id":"test.apps.googleusercontent.com"}}')
        with self.assertRaises(ValueError):
            worker.credentials(path)

    def test_id_validation(self):
        for fid in ("..", "x/y", "a?b", "a#b","/tmp/x",""):
            with self.assertRaises(ValueError):
                library.load(fid)


class Transport(unittest.TestCase):
    @patch.object(drive.http.client, "HTTPSConnection")
    def test_response_remains_open(self, make):
        conn = make.return_value
        reply = Reply(200,b'{"ok":true}')
        conn.getresponse.return_value = reply
        conn.close.side_effect = reply.close
        r = drive.request("https://example.org/file")
        conn.close.assert_not_called()
        self.assertEqual(drive.result(r),{"ok":True})
        conn.close.assert_called_once()

    @patch.object(drive.http.client,"HTTPSConnection")
    def test_html_redirect_is_rejected(self,make):
        from email.message import Message
        page=Reply(200,b"<html>")
        page.headers=Message()
        page.headers["Content-Type"]="text/html"
        make.return_value.getresponse.side_effect=[Reply(302,Location="/login"),page]
        with self.assertRaisesRegex(ValueError,"direct file link"):
            drive.source("https://example.org/video.mp4")

    @patch.object(drive.http.client,"HTTPSConnection")
    def test_connections_reused_per_host(self,make):
        raw=Mock(status=200)
        raw.isclosed.return_value=True
        raw.read.return_value=b'{}'
        make.return_value.getresponse.return_value=raw
        pool={}
        for host in ("a","a","b"):
            drive.result(drive.request("https://"+host+".example.org/",pool=pool))
        self.assertEqual(make.call_count,2)
