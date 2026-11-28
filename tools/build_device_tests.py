#!/usr/bin/env python3
"""Build the separate, same-signed test instrumentation for an empty Android emulator."""
from pathlib import Path
import os
import zipfile
from build import CACHE, ROOT, ZXING, run, toolchain

tools, android = toolchain(True)
out = ROOT / "build/device-tests"
(out / "classes").mkdir(parents=True, exist_ok=True)
(out / "dex").mkdir(exist_ok=True)
manifest = out / "AndroidManifest.xml"
manifest.write_text("""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="de.philipp.amplerlocal.tests">
<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35"/>
<application android:label="Ampler Local – Emulatortest">
<provider android:name="de.philipp.amplerlocal.TestDocument" android:authorities="de.philipp.amplerlocal.tests.document" android:exported="true"/>
</application>
<instrumentation android:name="de.philipp.amplerlocal.DeviceFlows" android:targetPackage="de.philipp.amplerlocal"/>
<instrumentation android:name="de.philipp.amplerlocal.UpgradeChecks" android:targetPackage="de.philipp.amplerlocal"/>
<instrumentation android:name="de.philipp.amplerlocal.ShareChecks" android:targetPackage="de.philipp.amplerlocal"/>
</manifest>""")
run("java", "-jar", CACHE/"ecj.jar","-1.8","-proc:none","-warn:none",
    "-bootclasspath",str(android)+os.pathsep+str(tools/"core-lambda-stubs.jar"),
    "-classpath",str(ROOT/"build/classes")+os.pathsep+str(ZXING),"-d",out/"classes",*sorted((ROOT/"tests/android").glob("*.java")))
run("java","-cp",tools/"lib/d8.jar","com.android.tools.r8.D8","--min-api","26","--lib",android,
    "--classpath",ROOT/"build/classes","--classpath",ZXING,"--output",out/"dex",*sorted((out/"classes").rglob("*.class")))
run(tools/"aapt2","link","-o",out/"raw.apk","-I",android,"--manifest",manifest)
with zipfile.ZipFile(out/"raw.apk","a") as z:
    z.write(out/"dex/classes.dex","classes.dex",compress_type=zipfile.ZIP_DEFLATED)
run(tools/"zipalign","-f","4",out/"raw.apk",out/"aligned.apk")
run(tools/"apksigner","sign","--ks",ROOT/"signing/local-development.p12","--ks-key-alias","ampler-local",
    "--ks-pass","pass:ampler-local-development","--v4-signing-enabled","false","--out",out/"tests.apk",out/"aligned.apk")
