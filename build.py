#!/usr/bin/env python3
"""Build offline against the IntelliJ IDEA installation selected by IDEA_HOME."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parent
SDK = Path(os.environ.get("IDEA_HOME", "/Applications/IntelliJ IDEA.app/Contents"))
if (SDK / "Contents").is_dir():
    SDK = SDK / "Contents"
info = next(p for p in [SDK / "Resources/product-info.json", SDK / "product-info.json"] if p.exists())
version = json.loads(info.read_text())["buildNumber"]
branch = version.split(".")[0]
target = os.environ.get("ADO_BUILD_TARGET", branch)
if branch not in {"261", "263"} or target not in {"261", branch}:
    raise SystemExit(f"Unsupported SDK/target combination: {version} / {target}")
CP = os.pathsep.join(str(SDK / folder / "*") for folder in ["lib", "plugins/yaml/lib", "plugins/yaml/lib/modules"])
JAVAC = next((str(p) for p in [SDK / "jbr/Contents/Home/bin/javac", SDK / "jbr/bin/javac"] if p.exists()), shutil.which("javac"))
filename = "ado-pipeline-templates-1.0.1-idea-2026.1.zip" if target == "261" else "ado-pipeline-templates-1.0.0.zip"
DIST = ROOT / "dist" / filename


def build():
    with tempfile.TemporaryDirectory() as temp:
        out = Path(temp) / "classes"
        out.mkdir()
        sources = sorted((ROOT / "src/main/java").rglob("*.java"))
        subprocess.run([JAVAC, "-encoding", "UTF-8", "-proc:none", "--release", "21", "-cp", CP, "-d", out, *sources], check=True)
        jar = Path(temp) / "ado-pipeline-templates.jar"
        with ZipFile(jar, "w", ZIP_DEFLATED) as archive:
            for folder in [ROOT / "src/main/resources", out]:
                for p in sorted(folder.rglob("*")):
                    if not p.is_file():
                        continue
                    entry = p.relative_to(folder).as_posix()
                    if entry == "META-INF/plugin.xml" and target == "261":
                        plugin = ElementTree.parse(p).getroot()
                        plugin.find("version").text = "1.0.1"
                        plugin.find("idea-version").attrib.update({"since-build": "261.24374.151", "until-build": "261.*"})
                        archive.writestr(entry, ElementTree.tostring(plugin, encoding="utf-8"))
                    else:
                        archive.write(p, entry)
        DIST.parent.mkdir(exist_ok=True)
        with ZipFile(DIST, "w", ZIP_DEFLATED) as archive:
            archive.write(jar, "ado-pipeline-templates/lib/" + jar.name)
        print(DIST)


if __name__ == "__main__":
    build()
