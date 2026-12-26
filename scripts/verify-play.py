#!/usr/bin/env python3
"""Check the actual Play bundle. Submission checks require the production values and public site."""
import argparse
from html import unescape
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
from urllib.request import urlopen
from xml.etree import ElementTree
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
APP = "com.alarmoment.myapp"
REQUIRED = {
    "CAMERA", "READ_CALENDAR", "READ_CONTACTS", "READ_SYNC_SETTINGS", "POST_NOTIFICATIONS", "SCHEDULE_EXACT_ALARM",
    "USE_FULL_SCREEN_INTENT", "RECEIVE_BOOT_COMPLETED", "FOREGROUND_SERVICE",
    "FOREGROUND_SERVICE_MEDIA_PLAYBACK", "VIBRATE", "WAKE_LOCK", "INTERNET", "SYSTEM_ALERT_WINDOW",
    "FOREGROUND_SERVICE_SPECIAL_USE", "ACCESS_NETWORK_STATE",
}


def check(condition, message):
    if not condition:
        sys.exit(message)


def check_manifest(xml):
    root = ElementTree.fromstring(xml)
    check(root.get("package") == APP, "Incorrect Play package")
    sdk = root.find("uses-sdk")
    check(sdk.get(ANDROID + "minSdkVersion") == "28", "Review the minimum SDK")
    check(int(sdk.get(ANDROID + "targetSdkVersion")) >= 36, "Review the target SDK")
    permissions = {p.get(ANDROID + "name") for p in root if p.tag.startswith("uses-permission")}
    allowed = {"android.permission." + key for key in REQUIRED}
    allowed.add(APP + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    allowed.add("com.google.android.c2dm.permission.RECEIVE")  # Messages from Firebase Cloud Messaging.
    check(permissions == allowed, f"Review permission changes {sorted(permissions ^ allowed)}")
    features = {entry.get(ANDROID + "name"): entry.get(ANDROID + "required")
                for entry in root.findall("uses-feature")}
    for camera in ("android.hardware.camera", "android.hardware.camera.autofocus"):
        check(features.get(camera) == "false", "Camera challenges must stay optional on Play")
    app = root.find("application")
    for key in ("allowBackup", "usesCleartextTraffic", "fullBackupContent", "debuggable", "testOnly"):
        default = "false" if key in ("debuggable", "testOnly") else None
        check(app.get(ANDROID + key, default) == "false", "Review " + key)
    # The privacy policy promises that nothing contacts Firebase before an adult signs in, and no tracker.
    names = [part.get(ANDROID + "name", "").lower() for part in app]
    check("com.google.firebase.provider.firebaseinitprovider" not in names, "Firebase must not start by itself")
    check(not any(word in name for name in names for word in ("measurement", "analytics", "crashlytics")),
          "Remove the analytics library")
    switches = {m.get(ANDROID + "name"): m.get(ANDROID + "value") for m in app.findall("meta-data")}
    for key in ("firebase_messaging_auto_init_enabled", "delivery_metrics_exported_to_big_query_enabled",
                "firebase_messaging_notification_delegation_enabled"):
        check(switches.get(key) == "false", "Turn off " + key)
    services = {s.get(ANDROID + "name"): s for s in app.findall("service")
                if ANDROID + "foregroundServiceType" in s.attrib}
    expected = {"app.bridgealarm.SoundService": ("mediaPlayback", "0x00000002"),
                "app.bridgealarm.BubbleOverlayService": ("specialUse", "0x40000000")}
    check(set(services) == set(expected) and all(
        services[name].get(ANDROID + "foregroundServiceType") in types
        and services[name].get(ANDROID + "exported") == "false"
        for name, types in expected.items()), "Review foreground services")
    print(APP, "version", root.get(ANDROID + "versionName"), "code", root.get(ANDROID + "versionCode"),
          "target", sdk.get(ANDROID + "targetSdkVersion"), "merged manifest checked")


def check_library(name, data):
    # A ZIP boundary alone cannot prove the ELF program segments are aligned.
    check(data[:4] == b"\x7fELF" and data[4] in (1, 2) and data[5] == 1, name + " is not an Android ELF")
    wide = data[4] == 2
    table = struct.unpack_from("<Q" if wide else "<I", data, 32 if wide else 28)[0]
    size, count = struct.unpack_from("<HH", data, 54 if wide else 42)
    loaded = 0
    for i in range(count):
        row = struct.unpack_from("<IIQQQQQQ" if wide else "<IIIIIIII", data, table + size * i)
        if row[0] != 1:
            continue
        offset, address = row[2:4] if wide else row[1:3]
        check(row[-1] >= 16384 and (address - offset) % 16384 == 0, name + " needs 16 KB alignment")
        loaded += 1
    check(loaded, name + " has no load segment")


def public_text(url):
    with urlopen(url, timeout=15) as response:
        check(response.geturl().rstrip("/") == url and response.status == 200, "Review public URL " + url)
        return response.read(512 * 1024).decode("utf-8")


def check_submission(bundle, archive):
    origin = os.getenv("ALARMOMENT_ORIGIN", "").rstrip("/")
    support = os.getenv("ALARMOMENT_SUPPORT", "").strip()
    check(re.fullmatch(r"https://([a-z0-9-]+\.)+[a-z]{2,63}", origin)
          and not origin.endswith((".local", ".test", ".invalid", ".example", ".localhost")),
          "Set ALARMOMENT_ORIGIN to the approved public HTTPS origin")
    check(re.fullmatch(r"[\w.+-]+@[\w.-]+\.[a-zA-Z]{2,63}", support), "Set the public ALARMOMENT_SUPPORT")
    dex = [archive.read(n) for n in archive.namelist() if n.endswith(".dex")]
    for literal in (origin, support):
        check(any(literal.encode() in file for file in dex), "Rebuild the bundle with the public service and contact")
    fingerprint = os.getenv("ALARMOMENT_UPLOAD_SHA256", "").replace(":", "").upper()
    check(re.fullmatch("[0-9A-F]{64}", fingerprint), "Supply the Play upload certificate SHA-256")
    flags = ["-J-Duser.language=en", "-J-Duser.country=US"]
    verified = subprocess.check_output(["jarsigner", *flags, "-verify", bundle], text=True)
    check("jar verified." in verified and "unsigned entries" not in verified, "Sign all entries with the upload key")
    certs = subprocess.check_output(["keytool", *flags, "-printcert", "-jarfile", bundle], text=True)
    match = re.search(r"SHA256:\s*([A-F0-9:]+)", certs)
    check(match and match[1].replace(":", "") == fingerprint and "Android Debug" not in certs,
          "Check the signing certificate against the Play upload certificate")
    health = json.loads(public_text(origin + "/health"))
    terms_file = ROOT / "app/src/main/java/app/bridgealarm/GroupConnection.kt"
    terms = re.search(r'GROUP_TERMS = "([^"]+)"', terms_file.read_text())[1]
    check(health.get("ok") is True and health.get("protocol") == 1 and health.get("terms") == terms,
          "Check the hosted service and group terms")
    check(health.get("google") is True and health.get("backups") == 1 and health.get("groupMax") == 10,
          "Check Google sign-in, account backups and group capacity on the pinned service")
    for language in ("", "/es"):
        for page in ("/privacy", "/terms", "/delete-account"):
            html = public_text(origin + language + page)
            check("Alarmoment" in html and "mailto:" + support in html, "Check " + language + page)
            if page == "/delete-account":
                check(all(token in html for token in ('id="confirm"', 'id="switch"', "/deletion.js")),
                      "Check the account deletion form for passwords and Google")
            else:
                locale = "es" if language else "en"
                packaged = archive.read(f"base/assets{page}-{locale}.txt").decode("utf-8")
                live = unescape(html)
                check(all(line in live for line in packaged.splitlines() if line.strip()),
                      f"Publish the current {locale} {page} before submission")
    print("Upload signature, pinned service and public help pages checked. Complete the device and Play checks.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle", type=Path, nargs="?", default=ROOT / "app/build/outputs/bundle/release/app-release.aab")
    parser.add_argument("--bundletool", default=os.getenv("BUNDLETOOL_JAR"))
    parser.add_argument("--submission", action="store_true", help="Also verify signing, configuration and public pages")
    args = parser.parse_args()
    check(args.bundletool and Path(args.bundletool).is_file(), "Set BUNDLETOOL_JAR or pass --bundletool PATH")
    check(args.bundle.is_file(), "Missing release bundle")

    def tool(*command):
        return subprocess.check_output(["java", "-jar", args.bundletool, *command, "--bundle=" + str(args.bundle)],
                                       text=True)

    tool("validate")
    check_manifest(tool("dump", "manifest"))
    config = json.loads(tool("dump", "config"))["optimizations"]["uncompressNativeLibraries"]
    check(config.get("alignment") == "PAGE_ALIGNMENT_16K" and config.get("enabled"), "Check bundle alignment")
    with ZipFile(args.bundle) as archive:
        code_size = sum(f.file_size for f in archive.infolist() if re.fullmatch(r"[^/]+/dex/classes\d*\.dex", f.filename))
        check(code_size > 0, "Missing Android code")
        print(f"Uncompressed DEX size {code_size:,} bytes. Confirm final optimization metrics in Play Console.")
        libraries = [n for n in archive.namelist() if n.endswith(".so")]
        for name in libraries:
            check_library(name, archive.read(name))
        for page in ("privacy", "terms"):
            for lang in ("en", "es"):
                filename = f"{page}-{lang}.txt"
                check(archive.read("base/assets/" + filename) == (ROOT / "server/legal" / filename).read_bytes(),
                      "Rebuild to include current " + filename)
        print(f"16 KB layout and {len(libraries)} native libraries checked. English and Spanish legal documents match.")
        if args.submission:
            check_submission(args.bundle, archive)
        else:
            print("Bundle checks only. Signing and public configuration require --submission.")


if __name__ == "__main__":
    main()
