#!/usr/bin/env python3
"""Small update files ("patches") for Booky.

Port of the "Make small update files" step of AIy's build. After the release APK is built, this downloads the last two
PUBLISHED APKs of the releases repository, checks their SHA-256 against what was published (version.json, or the
.sha256 file of releases made before small updates), makes a bsdiff patch from each to the new APK and writes it in
AIy's own file format:

    "AIYD1\\n" | newSize (int64 LE) | zlib stream of records
    record = x, y, z (three int64 LE) | x bytes "diff" | y bytes "extra"

(the phone reads it with app/.../update/Delta.kt). A patch bigger than 80% of the APK is skipped. The workflow step that
runs this uses continue-on-error: it must never fail the build.

Environment: GITHUB_REPOSITORY, GH_TOKEN, NEW_APK, OUT_DIR, NEW_CODE (versionCode), NEW_VERSION.
"""
import hashlib
import json
import os
import re
import struct
import sys
import urllib.request
import zlib

MAGIC = b"AIYD1\n"
KEEP = 2  # how many earlier builds get a patch
MAX_SHARE = 0.8  # skip a patch that is not clearly smaller than the APK

API = os.environ.get("GITHUB_API_URL", "https://api.github.com").rstrip("/")
ALLOW_HTTP = os.environ.get("BOOKY_ALLOW_HTTP") == "1"  # only the local test of this script sets it


def get(url, binary=False):
    headers = {"User-Agent": "booky-build"}
    token = os.environ.get("GH_TOKEN", "")
    if token and url.startswith(API + "/"):
        headers["Authorization"] = "Bearer " + token
    with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=180) as r:
        data = r.read()
    return data if binary else json.loads(data)


def sha(b):
    return hashlib.sha256(b).hexdigest()


def make(old, new):
    """bsdiff the old APK into the new one and write it in the AIYD1 format."""
    import bsdiff4.core as core

    ctrl, diff, extra = core.diff(old, new)
    body = bytearray()
    dp = ep = 0
    for i in range(0, len(ctrl), 24):
        x, y, z = (core.decode_int64(ctrl[i + k * 8:i + k * 8 + 8]) for k in range(3))
        body += struct.pack("<qqq", x, y, z)
        body += diff[dp:dp + x]
        dp += x
        body += extra[ep:ep + y]
        ep += y
    return MAGIC + struct.pack("<q", len(new)) + zlib.compress(bytes(body), 9)


def base_info(rel, assets):
    """(build, apk url, sha256) of a published release, from version.json or (older releases) the .apk and .sha256 files."""
    if "version.json" in assets:
        info = get(assets["version.json"]["browser_download_url"])
        return int(info.get("build", 0)), str(info.get("apk", "")), str(info.get("sha256", "")).lower()
    for name, a in assets.items():
        m = re.search(r"-build(\d+)\.apk$", name)
        if m and (name + ".sha256") in assets:
            text = get(assets[name + ".sha256"]["browser_download_url"], True).decode("utf-8", "replace")
            h = re.search(r"(?i)(?<![0-9a-f])[0-9a-f]{64}(?![0-9a-f])", text)
            return int(m.group(1)), a["browser_download_url"], (h.group(0).lower() if h else "")
    return 0, "", ""


def main():
    repo = os.environ["GITHUB_REPOSITORY"]
    new_path = os.environ["NEW_APK"]
    out = os.environ["OUT_DIR"]
    mine = int(os.environ["NEW_CODE"])
    ver = os.environ.get("NEW_VERSION", "0").replace(".", "_")
    os.makedirs(out, exist_ok=True)

    new = open(new_path, "rb").read()
    new_sha = sha(new)
    lines, entries, done = [], [], set()
    for rel in get("%s/repos/%s/releases?per_page=8" % (API, repo)):
        if len(entries) >= KEEP:
            break
        if rel.get("draft") or rel.get("prerelease"):
            continue
        assets = {a["name"]: a for a in rel.get("assets", [])}
        try:
            b, url, want = base_info(rel, assets)
            ok_url = url.startswith("https://") or (ALLOW_HTTP and url.startswith("http://"))
            if b <= 0 or b >= mine or b in done or not ok_url:
                continue
            old = get(url, True)
            if not want or sha(old) != want or sha(old) == new_sha:
                lines.append("- from build %d: skipped (not the published file)" % b)
                continue
            p = make(old, new)
            if len(p) > len(new) * MAX_SHARE:
                lines.append("- from build %d: skipped (patch %.1f MB is not much smaller than the %.1f MB app)"
                             % (b, len(p) / 1048576, len(new) / 1048576))
                continue
            name = "Booky-%s-build%d-from%d.aiyd" % (ver, mine, b)
            open(os.path.join(out, name), "wb").write(p)
            entries.append({"from": b, "file": name, "baseSha256": sha(old), "baseSize": len(old),
                            "toSha256": new_sha, "size": len(p), "sha256": sha(p)})
            done.add(b)
            lines.append("- from build %d: patch %.2f MB (the whole app is %.1f MB)" % (b, len(p) / 1048576, len(new) / 1048576))
        except Exception as e:  # one bad release must not stop the others
            lines.append("- from build %s: skipped (%s)" % (rel.get("tag_name"), e))
    if entries:
        json.dump({"patches": entries}, open(os.path.join(out, "patches.json"), "w"))
    text = "Small update files:\n" + ("\n".join(lines) if lines else "- no earlier release to compare with")
    print(text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        open(os.environ["GITHUB_STEP_SUMMARY"], "a").write("\n" + text + "\n")


if __name__ == "__main__":
    try:
        main()
    except Exception as e:  # never fail the build because of the small update files
        print("Small update files skipped: %s" % e)
        sys.exit(0)
