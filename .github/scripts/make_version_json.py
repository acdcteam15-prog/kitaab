#!/usr/bin/env python3
"""Writes version.json (AIy's format) next to the APK in dist/ and checks the patches against the new APK.

    {versionName, build, apk, sha256, size, minBuild, date, notes,
     patches: [{from, url, sha256, size, baseSha256, baseSize}]}

build = the versionCode of the APK. "[required]" in the release notes sets minBuild to this build, which makes every
phone with an older build update. A patch is only listed when it was made for exactly this APK and its own file matches
its checksum. Without any patch the file simply has no "patches" key (the phone then downloads the whole APK).

Environment: DIST, NAME (apk file name), CODE, VERSION, TAG, GITHUB_REPOSITORY, NOTES_FILE.
"""
import hashlib
import json
import os
import re
import time

dist = os.environ["DIST"]
name = os.environ["NAME"]
code = int(os.environ["CODE"])
version = os.environ["VERSION"]
tag = os.environ["TAG"]
repo = os.environ["GITHUB_REPOSITORY"]
base = "https://github.com/%s/releases/download/%s/" % (repo, tag)

apk = open(os.path.join(dist, name), "rb").read()
digest = hashlib.sha256(apk).hexdigest()

raw_notes = ""
try:
    raw_notes = open(os.environ["NOTES_FILE"], encoding="utf-8").read()
except Exception:
    pass
marker = re.compile(r"(?i)\[required]")
required = bool(marker.search(raw_notes))
notes = marker.sub("", raw_notes).replace("\r\n", "\n").strip()

patches = []
try:
    listed = json.load(open(os.path.join(dist, "patches.json")))["patches"]
except Exception:
    listed = []
for p in listed:
    try:
        data = open(os.path.join(dist, p["file"]), "rb").read()
        if p["toSha256"].lower() != digest or hashlib.sha256(data).hexdigest() != p["sha256"].lower():
            continue
        patches.append({"from": int(p["from"]), "url": base + p["file"], "sha256": p["sha256"].lower(), "size": len(data),
                        "baseSha256": p["baseSha256"].lower(), "baseSize": int(p["baseSize"])})
    except Exception as e:
        print("small update file skipped:", e)

vj = {"versionName": version, "build": code, "apk": base + name, "sha256": digest, "size": len(apk),
      "minBuild": code if required else 0, "date": time.strftime("%Y-%m-%d", time.gmtime()), "notes": notes}
if patches:
    vj["patches"] = patches
json.dump(vj, open(os.path.join(dist, "version.json"), "w"), ensure_ascii=False)
print("version.json written: build %d, %d small update file(s)" % (code, len(patches)))
