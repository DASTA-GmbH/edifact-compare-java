"""Build the signed Central archive, submit once or verify the public release."""
import base64
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import secrets
import sys
import time
import zipfile

BASE = "de/dasta-gmbh/edifact-compare/0.1.0/"
STEM = "edifact-compare-0.1.0"
FILES = tuple(STEM + suffix for suffix in (".jar", ".pom", "-sources.jar", "-javadoc.jar"))
DOWNLOAD = "repo.maven.apache.org"
PORTAL = "central.sonatype.com"
USER_AGENT = "DASTA-EDIFACT-Compare/0.1.0 (+https://github.com/DASTA-GmbH/edifact-compare-java)"
API = "/api/v1/publisher/"
ARCHIVE = Path("central-bundle.zip")


def request(host, path, body=None, headers=None):
    headers = dict(headers or {})
    if any(key.lower() == "authorization" for key in headers) and host != PORTAL:
        raise ValueError("Unexpected authorization destination")
    headers["User-Agent"] = USER_AGENT
    connection = http.client.HTTPSConnection(host, timeout=60)
    try:
        # Never follow redirects, retry an upload or echo authenticated response bodies.
        connection.request("GET" if body is None else "POST", path, body, headers)
        response = connection.getresponse()
        return response.status, response.read(8 * 1024 * 1024)
    finally:
        connection.close()


def verify_files(root):
    expected = {name: digest for digest, name in
                (line.split() for line in Path("scripts/SHA256SUMS").read_text().splitlines())}
    for name in FILES:
        if hashlib.sha256((root / name).read_bytes()).hexdigest() != expected[name]:
            raise ValueError(f"Unexpected bytes in {name}")


def bundle():
    root = Path("verified")
    verify_files(root)
    with zipfile.ZipFile(ARCHIVE, "x", zipfile.ZIP_DEFLATED) as out:
        for name in FILES:
            data = (root / name).read_bytes()
            signature = (root / (name + ".asc")).read_bytes()
            if not signature.startswith(b"-----BEGIN PGP SIGNATURE-----"):
                raise ValueError("Missing detached signature")
            out.writestr(BASE + name, data)
            out.writestr(BASE + name + ".asc", signature)
            for algorithm in ("md5", "sha1", "sha256", "sha512"):
                digest = hashlib.new(algorithm, data, usedforsecurity=False).hexdigest()
                out.writestr(BASE + name + "." + algorithm, digest)
    print("Signed bundle SHA-256", hashlib.sha256(ARCHIVE.read_bytes()).hexdigest())


def preflight():
    code, _ = request(PORTAL, "/")
    if code != 200:
        raise RuntimeError(f"Public Portal page HTTP {code}. No upload attempted.")
    for path in ("/wissen/edifact-compare/", "/en/insights/edifact-compare/"):
        code, html = request("www.dasta-gmbh.de", path)
        if code != 200 or b'id="edifact-compare-java"' not in html:
            raise RuntimeError(f"Missing Java guide on {path}")
    for name in FILES:
        code, _ = request(DOWNLOAD, "/maven2/" + BASE + name)
        if code != 404:
            raise RuntimeError(f"Cannot confirm unused coordinate ({code})")


def post(path, body, content_type):
    pair = os.environ["CENTRAL_USERNAME"] + ":" + os.environ["CENTRAL_PASSWORD"]
    headers = {"Authorization": "Bearer " + base64.b64encode(pair.encode()).decode(),
               "Content-Type": content_type}
    code, data = request(PORTAL, API + path, body, headers)
    if code not in (200, 201, 202):
        operation = path.partition("?")[0]
        raise RuntimeError(f"Portal {operation} HTTP {code}. Inspect deployments before any further action.")
    return data


def publish():
    for name in ("CENTRAL_USERNAME", "CENTRAL_PASSWORD"):
        if not os.environ.get(name):
            raise RuntimeError(f"Missing {name}")
    preflight()
    bundle()
    boundary = secrets.token_hex(24)
    payload = (f'--{boundary}\r\nContent-Disposition: form-data; name="bundle"; '
               'filename="central-bundle.zip"\r\nContent-Type: application/octet-stream\r\n\r\n'
               ).encode() + ARCHIVE.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
    deployment = post("upload?publishingType=AUTOMATIC&name=" + STEM, payload,
                      "multipart/form-data; boundary=" + boundary).decode().strip()
    if not re.fullmatch(r"[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}", deployment):
        raise RuntimeError("Unknown upload result. Inspect the portal. Do not retry.")
    print("Central deployment ID", deployment, flush=True)
    for _ in range(120):
        time.sleep(15)
        result = json.loads(post("status?id=" + deployment, b"", "application/json"))
        state = result["deploymentState"]
        if result.get("deploymentId") != deployment:
            raise RuntimeError("Unexpected deployment ID")
        if state == "PUBLISHED":
            print("PUBLISHED")
            return
        if state not in {"PENDING", "VALIDATING", "VALIDATED", "PUBLISHING"}:
            raise RuntimeError("Deployment failed or unexpected status. Inspect the portal.")
        print(state, flush=True)
    raise RuntimeError("Awaiting publication. Follow this deployment only. Do not re-upload.")


def verify():
    dest = Path("download")
    dest.mkdir()
    for name in FILES:
        code, data = request(DOWNLOAD, "/maven2/" + BASE + name)
        if code != 200:
            raise RuntimeError(f"Public file {name} not available ({code}). Use verify later.")
        (dest / name).write_bytes(data)
    verify_files(dest)
    print("All four public files match the release.")


if __name__ == "__main__":
    {"bundle": bundle, "publish": publish, "verify": verify}[sys.argv[1]]()
