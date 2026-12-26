"""Offline portal contract tests. No credentials, uploads or network calls."""
import os
import unittest
from unittest.mock import patch

import central


DEPLOYMENT = "00000000-0000-0000-0000-000000000001"
GUIDE = (200, b'<h2 id="edifact-compare-java">Demo</h2>')


def status(state):
    return ('{"deploymentId":"' + DEPLOYMENT + '","deploymentState":"' + state + '"}').encode()


class CentralTest(unittest.TestCase):
    def setUp(self):
        def start(mock):
            self.addCleanup(mock.stop)
            return mock.start()
        self.http = start(patch.object(central, "request"))
        self.bundle = start(patch.object(central, "bundle"))
        start(patch.object(central.time, "sleep"))
        start(patch.object(central, "ARCHIVE")).read_bytes.return_value = b"demo"
        start(patch.dict(os.environ, {"CENTRAL_USERNAME": "demo", "CENTRAL_PASSWORD": "fake"}))

    def run_portal(self, *answers):
        self.http.side_effect = [GUIDE, GUIDE] + [(404, b"")] * 4 + list(answers)
        central.publish()

    def uploads(self):
        return [args for args, _ in self.http.call_args_list if "/upload?" in args[1]]

    def test_published(self):
        self.run_portal((201, DEPLOYMENT.encode()), (200, status("VALIDATING")),
                        (200, status("PUBLISHING")), (200, status("PUBLISHED")))
        self.assertEqual(len(self.uploads()), 1)
        host, path, body, headers = self.uploads()[0]
        self.assertEqual(host, "central.sonatype.com")
        self.assertTrue(path.startswith("/api/v1/publisher/upload?publishingType=AUTOMATIC"))
        self.assertIn(b'name="bundle"; filename="central-bundle.zip"', body)
        self.assertIn(b"\r\n\r\ndemo\r\n", body)
        self.assertEqual(headers["Authorization"], "Bearer ZGVtbzpmYWtl")
        self.assertTrue(self.http.call_args.args[1].endswith("status?id=" + DEPLOYMENT))

    def test_stop_before_upload(self):
        for answers in ([(200, b"old page")], [GUIDE, GUIDE, (200, b"exists")],
                        [GUIDE, GUIDE, (429, b"")], [(302, b"")]):
            self.http.side_effect = answers
            with self.assertRaises(RuntimeError):
                central.publish()
        self.bundle.assert_not_called()
        self.assertFalse(self.uploads())

    def test_no_retry_after_unknown_outcome(self):
        for answer in ((403, b""), (201, b"invalid"), (307, b""), TimeoutError()):
            self.http.reset_mock()
            with self.assertRaises((RuntimeError, TimeoutError)):
                self.run_portal(answer)
            self.assertEqual(len(self.uploads()), 1)

    def test_stop_after_failed_status(self):
        for answer in ((200, status("FAILED")), (200, status("UNKNOWN")), (500, b""),
                       (200, status("PUBLISHED").replace(b"0001", b"0002"))):
            self.http.reset_mock()
            with self.assertRaises(RuntimeError):
                self.run_portal((201, DEPLOYMENT.encode()), answer)
            self.assertEqual(len(self.uploads()), 1)

    def test_missing_token(self):
        del os.environ["CENTRAL_PASSWORD"]
        with self.assertRaises(RuntimeError):
            central.publish()
        self.http.assert_not_called()
