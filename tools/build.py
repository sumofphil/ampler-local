#!/usr/bin/env python3
"""Build a signed APK on Linux using pinned official SDK tools and ECJ; no Gradle required."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path(os.environ.get("AMPLER_TOOLCHAIN_ROOT", ROOT / ".toolchain"))
ZXING = CACHE / "zxing-core-3.5.3.jar"
ARTIFACTS = [
    (ZXING.name, "https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar",
     "8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82", None),
    ("platform.zip", "https://dl.google.com/android/repository/platform-35_r02.zip",
     "0988cacad01b38a18a47bac14a0695f246bc76c1b06c0eeb8eb0dc825ab0c8e0", "platform"),
    ("build-tools.zip", "https://dl.google.com/android/repository/build-tools_r35_linux.zip",
     "bd3a4966912eb8b30ed0d00b0cda6b6543b949d5ffe00bea54c04c81e1561d88", "build-tools"),
    ("ecj.jar", "https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.40.0/ecj-3.40.0.jar",
     "05cc22a24e7982970f63a405fc6c820bc80b806f27f3c5a6236fc475f8f7152b", None),
]

def run(*args):
    subprocess.run([str(a) for a in args], cwd=ROOT, check=True)

def toolchain(offline):
    CACHE.mkdir(parents=True, exist_ok=True)
    for name, url, digest, destination in ARTIFACTS:
        archive = CACHE / name
        if not archive.exists():
            if offline:
                raise SystemExit("Missing cached build dependency: " + name)
            print("Downloading build dependency: " + name, flush=True)
            temporary = CACHE / (name + ".partial")
            urllib.request.urlretrieve(url, temporary)
            if hashlib.sha256(temporary.read_bytes()).hexdigest() != digest:
                temporary.unlink()
                raise SystemExit("Checksum mismatch: " + name)
            temporary.rename(archive)
        if hashlib.sha256(archive.read_bytes()).hexdigest() != digest:
            raise SystemExit("Checksum mismatch: " + name)
        if destination:
            target = CACHE / destination
            if not target.exists():
                with zipfile.ZipFile(archive) as z:
                    z.extractall(target)
    tools = CACHE / "build-tools/android-15"
    for name in ["aapt2", "aapt", "zipalign", "apksigner", "d8"]:
        (tools / name).chmod(0o755)
    return tools, CACHE / "platform/android-35/android.jar"

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--offline", action="store_true", help="Never download build dependencies")
    args = parser.parse_args()
    tools, android = toolchain(args.offline)
    if not shutil.which("java") or not shutil.which("keytool"):
        raise SystemExit("Install Java 17 or newer including keytool.")
    build = ROOT / "build"
    if build.exists():
        shutil.rmtree(build)
    for name in ["classes", "test-classes", "dex"]:
        (build / name).mkdir(parents=True)
    source = ROOT / "app/src/main/java/de/philipp/amplerlocal"
    # Independent JVM checks before producing an APK.
    run("java", "-jar", CACHE / "ecj.jar", "-1.8", "-proc:none", "-warn:none",
        "-d", build / "test-classes", source / "Protocol.java", source / "G1Reading.java", source / "SerialQueue.java", source / "ReadRetry.java", source / "MaintenanceSession.java",
        source / "BikeTransactions.java", source / "BikeSettings.java", source / "RideMath.java", source / "RideCoverage.java", source / "ConnectionStatus.java", source / "GpxWriter.java", source / "LoadDrop.java", ROOT / "tests/FieldTest.java",
        ROOT / "tests/ProtocolTest.java")
    run("java", "-cp", build / "test-classes", "de.philipp.amplerlocal.ProtocolTest")
    run("java", "-cp", build / "test-classes", "de.philipp.amplerlocal.FieldTest")
    run("java", "-jar", CACHE / "ecj.jar", "-1.8", "-proc:none", "-warn:none",
        "-bootclasspath", str(android) + os.pathsep + str(tools / "core-lambda-stubs.jar"),
        "-classpath", ZXING, "-d", build / "classes", *sorted(source.glob("*.java")))
    run(tools / "aapt2", "compile", "--dir", ROOT / "app/src/main/res", "-o", build / "resources.zip")
    run(tools / "aapt2", "link", "-o", build / "resources.apk", "-I", android,
        "--manifest", ROOT / "app/src/main/AndroidManifest.xml", "--min-sdk-version", "26",
        "--target-sdk-version", "35", "-A", ROOT / "app/src/main/assets", build / "resources.zip")
    run("java", "-cp", tools / "lib/d8.jar", "com.android.tools.r8.D8", "--release", "--min-api", "26",
        "--lib", android, "--output", build / "dex", ZXING, *sorted((build / "classes").rglob("*.class")))
    with zipfile.ZipFile(build / "resources.apk") as old, zipfile.ZipFile(build / "unsigned.apk", "w") as new:
        for info in old.infolist():
            new.writestr(info, old.read(info.filename))
        for dex in sorted((build / "dex").glob("*.dex")):
            new.write(dex, dex.name, compress_type=zipfile.ZIP_DEFLATED)
    run(tools / "zipalign", "-f", "4", build / "unsigned.apk", build / "aligned.apk")
    key = ROOT / "signing/local-development.p12"
    key.parent.mkdir(exist_ok=True)
    if not key.exists():
        run("keytool", "-genkeypair", "-noprompt", "-storetype", "PKCS12", "-keyalg", "RSA", "-keysize", "3072",
            "-validity", "10000", "-alias", "ampler-local", "-keystore", key,
            "-dname", "CN=Ampler Local Development", "-storepass", "ampler-local-development", "-keypass", "ampler-local-development")
    apk = build / "Ampler_Local_0.2.6.apk"
    run(tools / "apksigner", "sign", "--ks", key, "--ks-key-alias", "ampler-local",
        "--ks-pass", "pass:ampler-local-development", "--v4-signing-enabled", "false", "--out", apk, build / "aligned.apk")
    run(tools / "apksigner", "verify", "--verbose", "--print-certs", apk)
    run(tools / "zipalign", "-c", "4", apk)
    run(tools / "aapt", "dump", "badging", apk)
    (build / "SHA256SUMS.txt").write_text(hashlib.sha256(apk.read_bytes()).hexdigest() + "  " + apk.name + "\n")
    print("\nSigned APK: " + str(apk))

if __name__ == "__main__":
    main()
