"""Assemble offline installers from the pinned JREs and the two PortKit JARs."""
from pathlib import Path
import hashlib, io, json, os, plistlib, shutil, subprocess, sys, tarfile, uuid, zipfile
import xml.etree.ElementTree as ET

os.chdir(Path(__file__).resolve().parent)
cache, dist = Path("cache"), Path("dist")
dist.mkdir(exist_ok=True)
pins = json.loads(Path("runtimes.json").read_text())
version = "1.2.2"
files = {
    "target/monitor-1.0.jar": cache / "base-1.2.2.jar",
    "portkit.jar": cache / "base-cli.jar",
    "README.txt": Path("USAGE.txt"),
}
for module in ("react", "react-dom", "scheduler"):
    files[f"licenses/{module}.txt"] = Path("../PortKitMonitor/ui/node_modules") / module / "LICENSE"

def verify(path, digest):
    with path.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != digest:
            raise ValueError(f"Bad checksum for {path}")

def script(path):
    return Path(path).read_bytes().replace(b"\r\n", b"\n")

def add(tar, name, data, executable=False):
    entry = tarfile.TarInfo(name)
    entry.mode = 0o755 if executable else 0o644
    entry.size = len(data)
    tar.addfile(entry, io.BytesIO(data))

def unix(target, runtime, output):
    mac = target.startswith("mac-")
    payload = cache / (target + "-payload.tar.gz")
    with tarfile.open(payload, "w:gz", compresslevel=3) as tar:
        for name, path in files.items():
            add(tar, "App/" + name, path.read_bytes())
        add(tar, "App/.portkit-release", version.encode())
        add(tar, "App/monitor.sh", script("monitor.sh"), True)
        for name in ("portkit", "portkit-monitor", "portkit-uninstall"):
            add(tar, "App/bin/" + name, script(name), True)
        if mac:
            contents = "PortKit Monitor.app/Contents/"
            add(tar, contents + "Info.plist", plistlib.dumps(dict(
                CFBundleIdentifier="local.portkit.monitor", CFBundleName="PortKit Monitor",
                CFBundleVersion=version, CFBundlePackageType="APPL", CFBundleExecutable="PortKit")))
            add(tar, contents + "MacOS/PortKit", script("portkit-monitor"), True)
        # Stream the original tree, preserving macOS bundle signatures and Unix links.
        with tarfile.open(runtime, "r:gz") as source:
            for item in source:
                stream = source.extractfile(item) if item.isfile() else None
                item.name = "App/runtime/" + item.name.partition("/")[2]
                if item.islnk():
                    item.linkname = "App/runtime/" + item.linkname.partition("/")[2]
                tar.addfile(item, stream)
    setup = script("install.sh").replace(b"@TARGET@", target.encode())
    if mac:
        with zipfile.ZipFile(output.with_suffix(".zip"), "w") as z:
            entry = zipfile.ZipInfo("PortKit/Install PortKit.command")
            entry.create_system = 3
            entry.external_attr = 0o100755 << 16
            z.writestr(entry, setup)
            z.write(payload, "PortKit/payload.tar.gz")
            z.write("USAGE.txt", "PortKit/README.txt")
    else:
        with tarfile.open(output.with_suffix(".tar.gz"), "w:gz", compresslevel=1) as tar:
            add(tar, "PortKit/install.sh", setup, True)
            add(tar, "PortKit/README.txt", Path("USAGE.txt").read_bytes())
            tar.add(payload, "PortKit/payload.tar.gz")

def guid(name):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, "local.portkit/" + name)).upper()

def windows(target, runtime, output):
    verify(cache / "wix.zip", "15d50463c73dce31fbea5440ac33af47e92d54d4188166d207e9e39577b8fe0f")
    tools = cache / "wix" / "tools"
    with zipfile.ZipFile(cache / "wix.zip") as archive:
        archive.extractall(tools.parent)
    arch = "arm64" if "aarch64" in target else "x64"
    root = ET.Element("Wix", xmlns="http://schemas.microsoft.com/wix/2006/wi")
    sub = ET.SubElement
    product = sub(root, "Product", Id="*", Language="1033", Name="PortKit",
                  Manufacturer="PortKit", Version=version, UpgradeCode=guid("upgrade"))
    sub(product, "Package", InstallerVersion="500", Compressed="yes", InstallScope="perUser")
    sub(product, "MajorUpgrade", DowngradeErrorMessage="A newer PortKit is already installed.")
    sub(product, "MediaTemplate", EmbedCab="yes", CompressionLevel="mszip")
    sub(product, "UIRef", Id="WixUI_InstallDir")
    sub(product, "Property", Id="WIXUI_INSTALLDIR", Value="APP")
    ui = sub(product, "UI")
    for dialog, control, dest in (("WelcomeDlg","Next","InstallDirDlg"),("InstallDirDlg","Back","WelcomeDlg")):
        sub(ui, "Publish", Dialog=dialog, Control=control, Event="NewDialog", Value=dest, Order="9").text="NOT Installed"
    rootdir = sub(product, "Directory", Id="TARGETDIR", Name="SourceDir")
    menu = sub(rootdir, "Directory", Id="ProgramMenuFolder")
    local = sub(rootdir, "Directory", Id="LocalAppDataFolder")
    app = sub(sub(local, "Directory", Id="PORTKIT", Name="PortKit"), "Directory", Id="APP", Name="App")
    feature = sub(product, "Feature", Id="Complete", Title="PortKit", Level="1")
    dirs = {"": app}
    def directory(path):
        if path not in dirs:
            parent, _, name = path.rpartition("/")
            dirs[path] = sub(directory(parent), "Directory", Id="D"+str(len(dirs)), Name=name)
        return dirs[path]
    sources = dict(files, **{"bin/portkit.cmd":Path("portkit.cmd"), "monitor.cmd":Path("monitor.cmd")})
    with zipfile.ZipFile(runtime) as z:
        for member in z.infolist():
            if not member.is_dir():
                sources["runtime/"+member.filename.split("/",1)[1]] = Path(z.extract(member, cache/target))
    for i, (path, source) in enumerate(sources.items()):
        parent, _, name = path.rpartition("/")
        key = guid(path)
        comp = sub(directory(parent), "Component", Id=f"C{i}", Guid=key, Win64="yes")
        sub(comp, "RegistryValue", Root="HKCU", Key=r"Software\PortKit\Components", Name=key,
            Type="integer", Value="1", KeyPath="yes")
        sub(comp, "File", Id=f"F{i}", Name=name, Source=str(source.resolve()))
        if path == "runtime/bin/javaw.exe":
            sub(product, "CustomAction", Id="PortKitUninstall", FileKey=f"F{i}",
                ExeCommand=r'-jar "[APP]target\monitor-1.0.jar" --uninstall',
                Execute="immediate", Return="check")
            sequence = sub(product, "InstallExecuteSequence")
            sub(sequence, "Custom", Action="PortKitUninstall", After="InstallValidate").text = (
                'Installed AND REMOVE~="ALL" AND NOT UPGRADINGPRODUCTCODE AND UILevel >= 3')
        if path == "monitor.cmd":
            sub(comp, "Shortcut", Id="StartMenu", Name="PortKit Monitor", Directory="ProgramMenuFolder",
                Target=f"[#F{i}]", WorkingDirectory="APP")
        if path == "bin/portkit.cmd":
            sub(comp, "Environment", Id="PortKitPath", Name="PATH", Value="[APP]bin",
                Action="set", Part="last", System="no", Permanent="no")
        sub(feature, "ComponentRef", Id=f"C{i}")
    wxs = cache / (target + ".wxs")
    obj = wxs.with_suffix(".wixobj")
    ET.ElementTree(root).write(wxs, encoding="utf-8", xml_declaration=True)
    subprocess.run([tools/"candle.exe", "-nologo", "-arch", arch, "-out", obj, wxs], check=True)
    subprocess.run([tools/"light.exe", "-nologo", "-sval", "-spdb", "-ext", tools/"WixUIExtension.dll",
                    "-out", output.with_suffix(".msi"), obj], check=True)

for target in sys.argv[1:] or pins:
    print("Packaging", target, flush=True)
    win = target.startswith("windows-")
    runtime = cache / (target + (".zip" if win else ".tar.gz"))
    verify(runtime, pins[target])
    (windows if win else unix)(target, runtime, dist / f"PortKit-{version}-{target}.setup")
with (dist/"SHA256SUMS.txt").open("w", newline="\n") as sums:
    for artifact in sorted(dist.glob(f"PortKit-{version}-*")):
        with artifact.open("rb") as stream:
            print(hashlib.file_digest(stream, "sha256").hexdigest(), artifact.name, sep="  ", file=sums)
