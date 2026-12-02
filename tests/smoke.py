"""Load the actual distribution and exercise its registered extensions in isolated IDEA."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from build import SDK, CP, DIST, JAVAC, ROOT, info

with tempfile.TemporaryDirectory(prefix="ado-idea-") as folder:
    tmp = Path(folder)
    plugins = tmp / "plugins"
    with ZipFile(DIST) as archive:
        archive.extractall(plugins)
    cls = tmp / "classes"
    cls.mkdir()
    subprocess.run([JAVAC, "-proc:none", "-cp", CP, "-d", cls, ROOT / "tests/SmokeStarter.java"], check=True)
    lib = plugins / "smoke/lib"
    lib.mkdir(parents=True)
    with ZipFile(lib / "smoke.jar", "w") as archive:
        archive.writestr("META-INF/plugin.xml", """<idea-plugin><id>dev.ado.test</id><name>ADO Integration Test</name>
<version>1</version><vendor>Test</vendor><depends>dev.ado.idea.templates</depends><extensions defaultExtensionNs="com.intellij">
<appStarter id="ado-smoke" implementation="dev.ado.test.SmokeStarter"/></extensions></idea-plugin>""")
        for file in cls.rglob("*.class"):
            archive.write(file, file.relative_to(cls))
    repo = tmp / "repo"
    for directory in ["ci", ".git", "tools"]:
        (repo / directory).mkdir(parents=True)
    (repo / "ci/inc.yml").write_text("parameters:\n- name: targetOS\n  type: string\n  values: [linux, windows]\nsteps: []\n")
    (repo / "tools/build.sh").touch()
    shared = tmp / "shared"
    shared.mkdir()
    (shared / "other.yml").write_text("steps: []\n")
    (repo / ".ado-template-repos.properties").write_text("shared=../shared\n")
    pipeline = repo / "ci/azure-pipelines.yml"
    pipeline.write_text("""steps:
- ${{ if eq(variables.os, 'A') }}:
  - template: 'inc.yml'
    parameters:
      targetOS: linux
- ${{ elseif eq(variables.os, 'B') }}:
  - template: /ci/inc.yml
- ${{ else }}:
  - template: other.yml@shared
- task: Bash@3
  inputs:
    filePath: tools/build.sh
- ${{ else }}:
  - template: missing.yml
""")
    dummy = "IntellijIdeaRulezzz"
    examples = {
        "first": "steps:\n- template: inc.yml\n  parameters:\n    @\n",
        "second": "steps:\n- template: inc.yml\n  parameters:\n    another: yes\n    @\n",
        "path": "steps:\n- template: @\n",
        "choice": "steps:\n- template: inc.yml\n  parameters:\n    targetOS: @\n",
        "function": "steps:\n- ${{ @ }}:\n  - script: hi\n",
        "member": "parameters:\n- name: deployEnv\n  type: string\nsteps:\n- script: echo ${{ parameters.@ }}\n",
        "macro": "variables:\n  branchName: main\nsteps:\n- script: echo $(@)\n",
        "task": "steps:\n- task: @\n",
        "type": "parameters:\n- name: values\n  type: @\nsteps: []\n",
    }
    (repo / "ci/cycle.yml").write_text("steps:\n- template: cycle.yml\n- template: dynamic.yml@unknown\n")
    for name, source in examples.items():
        (repo / "ci" / (name + ".yml")).write_text(source.replace("@", dummy))
    launch = json.loads(info.read_text())["launch"][0]
    java = SDK.parent / launch["javaExecutablePath"] if launch["javaExecutablePath"].startswith("Contents/") else SDK / launch["javaExecutablePath"]
    if not java.exists():
        java = Path(JAVAC).with_name("java")
    args = [a.replace("$APP_PACKAGE", str(SDK.parent)) for a in launch["additionalJvmArguments"]]
    cmd = [java, *args, "-Xmx1400m", "-Djava.awt.headless=true", "-Didea.home.path=" + str(SDK),
           "-Didea.config.path=" + str(tmp/"config"), "-Didea.system.path=" + str(tmp/"system"),
           "-Didea.plugins.path=" + str(plugins), "-Didea.log.path=" + str(tmp/"log"),
           "-Dide.no.platform.update=true", "-Didea.trust.all.projects=true", "-cp",
           os.pathsep.join(str(SDK / "lib" / name) for name in launch["bootClassPathJarNames"]),
           launch["mainClass"], "ado-smoke", pipeline]
    if "--ide" not in sys.argv:
        jar = plugins / "ado-pipeline-templates/lib/ado-pipeline-templates.jar"
        classpath = os.pathsep.join([str(cls), CP, str(jar)])
        subprocess.run([JAVAC, "-proc:none", "-cp", classpath, "-d", cls, ROOT / "tests/CoreSmoke.java", ROOT / "tests/EditorTests.java"], check=True)
        cmd = [java, *[a for a in args if a.startswith("--add-opens")], "-Djava.awt.headless=true", "-Didea.home.path=" + str(SDK),
               "-Didea.config.path=" + str(tmp/"config"), "-Didea.system.path=" + str(tmp/"system"),
               "-cp", classpath, "dev.ado.test.CoreSmoke", pipeline]
    run = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=110)
    print(run.stdout[-5000:])
    if run.returncode or "ADO INTEGRATION OK" not in run.stdout:
        logfile = tmp / "log/idea.log"
        if logfile.exists():
            print(logfile.read_text(errors="replace")[-4200:])
        sys.exit(1)
