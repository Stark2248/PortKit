"""Check release archive layout, executable bits, JRE architecture and JAR integrity."""
from pathlib import Path
from io import BytesIO
import tarfile, zipfile, os, plistlib

os.chdir(Path(__file__).resolve().parent)
for name in ("mac-aarch64","mac-x64","linux-aarch64","linux-x64"):
    mac = name.startswith("mac")
    arm = name.endswith("aarch64")
    if mac:
        with zipfile.ZipFile(f"dist/PortKit-1.2.2-{name}.zip") as z:
            setup = z.getinfo("PortKit/Install PortKit.command")
            assert setup.external_attr >> 16 & 0o111
            assert name.encode() in z.read(setup)
            payload = z.read("PortKit/payload.tar.gz")
    else:
        with tarfile.open(f"dist/PortKit-1.2.2-{name}.tar.gz") as t:
            assert name.encode() in t.extractfile("PortKit/install.sh").read()
            payload = t.extractfile("PortKit/payload.tar.gz").read()
    with tarfile.open(fileobj=BytesIO(payload),mode="r:gz") as t:
        java = "App/runtime/" + ("Contents/Home/" if mac else "") + "bin/java"
        for p in [java, "App/bin/portkit", "App/bin/portkit-monitor", "App/bin/portkit-uninstall", "App/monitor.sh"]:
            assert t.getmember(p).mode & 0o111
        exe = t.extractfile(java).read()
        if mac:
            plist = plistlib.loads(t.extractfile("PortKit Monitor.app/Contents/Info.plist").read())
            assert t.getmember("PortKit Monitor.app/Contents/MacOS/" + plist["CFBundleExecutable"]).mode & 0o111
            assert int.from_bytes(exe[4:8],"little") == (0x100000c if arm else 0x1000007)
        else:
            assert int.from_bytes(exe[18:20],"little") == (183 if arm else 62)
        assert t.extractfile("App/target/monitor-1.0.jar").read() == Path("cache/base-1.2.2.jar").read_bytes()
        assert t.extractfile("App/portkit.jar").read() == Path("cache/base-cli.jar").read_bytes()
    print(name,"verified")
