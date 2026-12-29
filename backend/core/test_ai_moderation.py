"""Local safe synthetic tests: no customer data and no API calls."""
import io
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch, MagicMock

from PIL import Image
from . import ai_moderation as m


class ModerationTransportTests(unittest.TestCase):
    def test_flagged_category_and_fixed_transport(self):
        categories={k:k=="sexual" for k in m.BLOCK_CATEGORIES}
        response=MagicMock()
        response.__enter__.return_value.read.return_value=json.dumps(
            {"results":[{"flagged":True,"categories":categories}]}).encode()
        opener=MagicMock();opener.open.return_value=response
        with patch.dict(os.environ,{"OPENAI_API_KEY":"test-only"}),patch.object(m,"build_opener",return_value=opener):
            self.assertEqual(m.classify([{"type":"text","text":"safe synthetic fixture"}]),["sexual"])
            request=opener.open.call_args.args[0]
            self.assertEqual(request.full_url,m.URL)
            self.assertEqual(json.loads(request.data)["model"],m.MODEL)
    def test_missing_key_and_malformed_response(self):
        with patch.dict(os.environ,{"OPENAI_API_KEY":""}):
            with self.assertRaises(m.ModerationUnavailable):m.classify([])
        response=MagicMock();response.__enter__.return_value.read.return_value=b'{"results":[]}'
        opener=MagicMock();opener.open.return_value=response
        with patch.dict(os.environ,{"OPENAI_API_KEY":"test-only"}),patch.object(m,"build_opener",return_value=opener):
            with self.assertRaises(m.ModerationUnavailable):m.classify([])
    def test_image_and_synthetic_video_frames(self):
        buffer=io.BytesIO()
        Image.new("RGB",(1200,800),"blue").save(buffer,"JPEG")
        result=m.image_part(buffer.getvalue())
        self.assertTrue(result["image_url"]["url"].startswith("data:image/jpeg;base64,"))
        with tempfile.TemporaryDirectory() as d:
            path=Path(d)/"safe.mp4"
            subprocess.run(["ffmpeg","-nostdin","-v","error","-f","lavfi","-i","color=c=blue:s=160x120:d=4",
                            "-c:v","libx264","-pix_fmt","yuv420p","-threads","1",str(path)],check=True)
            self.assertEqual(len(list(m.frames(path.read_bytes()))),2)
    def test_disabled_no_external_work(self):
        with patch.dict(os.environ,{"RELAXIA_AI_MODERATION_ENABLED":"0"}),patch.object(m,"classify") as classify:
            m.require_allowed(actor=None,surface="test",texts=["test"])
            classify.assert_not_called()
