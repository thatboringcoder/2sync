import hashlib
import io
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, patch
import zipfile

import folders
import update


class CopyFolder(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root=Path(tmp.name)/"Film collection"
        self.root.mkdir()
        self.client=Mock()
        self.client.inbox.return_value="inbox"
        self.client.items.return_value=[]
        self.client.create.side_effect=lambda name,parent: {"id":parent+"/"+name}
        self.sent=[]
        def upload(stream,name,size,mime,progress,parent):
            data=stream.read()
            self.assertEqual(len(data),size)
            self.sent.append((parent,name,data))
            progress(size,size)
        self.client.upload.side_effect=upload

    def test_nested_with_conflict(self):
        (self.root/"a"/"empty").mkdir(parents=True)
        (self.root/"a"/"x").write_bytes(b"123")
        (self.root/"x").touch()
        self.client.items.return_value=[{"name":"Film collection"},{"name":"Film collection (2)"}]
        signal=Mock()
        summary=folders.upload(self.client,self.root,False,signal)
        self.assertEqual(summary["name"],"Film collection (3)")
        self.assertEqual(summary["files"],2)
        self.assertEqual(summary["folders"],2)
        self.assertEqual(self.sent,[("inbox/Film collection (3)","x",b""),
                                   ("inbox/Film collection (3)/a","x",b"123")])
        self.assertEqual(signal.call_args.kwargs["done"],3)
        self.assertEqual(signal.call_args.kwargs["total"],3)

    def test_exclusions(self):
        (self.root/"movie").touch()
        (self.root/"link").symlink_to(self.root/"movie")
        (self.root/"loop").symlink_to(self.root)
        (self.root/"skip.2sync").touch()
        os.mkfifo(self.root/"pipe")
        (self.root/".hidden").mkdir()
        (self.root/".hidden"/"file").touch()
        summary=folders.upload(self.client,self.root,False,Mock())
        self.assertEqual((summary["files"],summary["skipped"]),(1,5))
        self.assertEqual(folders.upload(self.client,self.root,True,Mock())["files"],2)

    def test_preserve_empty_folder(self):
        r=folders.upload(self.client,self.root,False,Mock())
        self.assertEqual(r["files"],0)
        self.client.create.assert_called_once_with(self.root.name,"inbox")

    def test_protect_config(self):
        with patch.object(folders.drive,"CONFIG",self.root/"private"):
            with self.assertRaises(ValueError):
                folders.upload(self.client,self.root,True,Mock())
        self.client.inbox.assert_not_called()

    def test_replaced_directory(self):
        (self.root/"child").mkdir()
        (self.root/"child"/"file").touch()
        def replace():
            (self.root/"child").rename(self.root/"other")
            (self.root/"child").symlink_to(self.root/"other")
            return "inbox"
        self.client.inbox.side_effect=replace
        with self.assertRaisesRegex(ValueError,"0 of 1"):
            folders.upload(self.client,self.root,False,Mock())
        self.client.upload.assert_not_called()


def release(n):
    tag=f"kde-{n}"
    return dict(tag_name=tag,draft=False,assets=[dict(name=update.ASSET,digest="sha256:"+"a"*64,
        browser_download_url=f"https://github.com/{update.REPO}/releases/download/{tag}/{update.ASSET}")])


class Updates(unittest.TestCase):
    @patch.object(update.subprocess, "run")
    @patch.object(update, "fetch")
    def test_rate_limit_fallback(self, fetch, run):
        fetch.side_effect = update.urllib.error.HTTPError(
            update.API, 403, "rate limit", {"X-RateLimit-Remaining":"0"}, None)
        run.return_value.stdout = update.json.dumps([release(3)]).encode()
        self.assertEqual(update.select(update.releases(), 2)[0],3)
        self.assertEqual(run.call_args.args[0][0:4],["/usr/bin/gh","api","--hostname","github.com"])

    @patch.object(update.subprocess, "run")
    @patch.object(update, "fetch")
    def test_other_failures_do_not_use_cli(self, fetch, run):
        fetch.side_effect = update.urllib.error.HTTPError(update.API, 403, "denied", {}, None)
        with self.assertRaises(update.urllib.error.HTTPError):
            update.releases()
        run.assert_not_called()

    def test_latest_numbered(self):
        data=[release(2),dict(release(30),draft=True),release(11),dict(release(9),tag_name="linux-9")]
        self.assertEqual(update.select(data,1)[0],11)
        self.assertIsNone(update.select(data,11))

    def test_wrong_origin_or_digest(self):
        data=release(12)
        data["assets"][0]["digest"]=None
        with self.assertRaises(ValueError):
            update.select([data],1)
        data["assets"][0]["browser_download_url"]="https://example.org/archive"
        self.assertIsNone(update.select([data],1))

    def archive(self,extra=None):
        out=io.BytesIO()
        with zipfile.ZipFile(out,"w") as z:
            for name in update.PACKAGE:
                z.writestr(name,"8\n" if name=="BUILD" else "example")
            if extra:
                z.writestr(extra,"bad")
        data=out.getvalue()
        return data,"sha256:"+hashlib.sha256(data).hexdigest()

    def test_tamper_and_version(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest=Path(tmp)
            data,digest=self.archive()
            with self.assertRaisesRegex(ValueError,"checksum"):
                update.unpack(data+b"x",8,digest,dest)
            with self.assertRaisesRegex(ValueError,"version"):
                update.unpack(data,9,digest,dest)
            self.assertFalse(list(dest.iterdir()))
            update.unpack(data,8,digest,dest)
            self.assertEqual(update.build(dest),8)
            self.assertTrue(os.access(dest/"2sync-kde",os.X_OK))

    def test_extra_entry(self):
        data,digest=self.archive("../unsafe")
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaisesRegex(ValueError,"contents"):
                update.unpack(data,8,digest,Path(tmp))

    def test_failed_install_keeps_active(self):
        data,digest=self.archive()
        entry=release(8)
        entry["assets"][0]["digest"]=digest
        with tempfile.TemporaryDirectory() as tmp, patch.object(update,"BASE",Path(tmp)):
            current=Path(tmp)/"current"
            current.mkdir()
            (current/"BUILD").write_text("7")
            with patch.object(update,"fetch",side_effect=[update.json.dumps([entry]),data]), \
                 patch.object(update.subprocess,"run",side_effect=OSError("no Qt")):
                with self.assertRaises(OSError):
                    update.check()
            self.assertEqual(update.build(current),7)
