"""Run the NPC simulation and dialogue tests using JDK 17 and a fake transport."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
NPC = ROOT / "app/src/main/java/ru/pearl/walk"
JAR_URL = "https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar"
JAR_SHA256 = "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed"


def jdk(tool):
    if os.environ.get("JAVA_HOME"):
        return str(Path(os.environ["JAVA_HOME"]) / "bin" / (tool + ".exe" if os.name == "nt" else tool))
    return shutil.which(tool) or tool


def run(json_jar=None):
    with tempfile.TemporaryDirectory(prefix="plaza-npc-") as work:
        work = Path(work)
        jar = Path(json_jar).resolve() if json_jar else work / "json-20240303.jar"
        if not json_jar:
            urllib.request.urlretrieve(JAR_URL, jar)
        if hashlib.sha256(jar.read_bytes()).hexdigest() != JAR_SHA256:
            raise ValueError("Expected org.json:json:20240303")

        # The Android owners are compile-time stubs. Each test constructs the dialogue with its own mock transport.
        runner = work / "Runner.java"
        runner.write_text("package ru.pearl.walk; final class Runner { static final float RADIUS=.28f; float x,y,z,speed; }",
                          encoding="utf-8")
        keystore = work / "NpcKeyStore.java"
        keystore.write_text("package ru.pearl.walk; final class NpcKeyStore { String load() { return null; } }",
                            encoding="utf-8")
        sources = [NPC / name for name in ("NpcSystem.java", "NpcRagdoll.java", "NpcEncounters.java", "NpcDialogue.java")]
        suites = ("NpcQualityCheck", "NpcSurvivalCheck", "NpcVehicleCheck")
        sources.extend((runner, keystore))
        sources.extend(ROOT / "tests" / "npc" / (suite + ".java") for suite in suites)
        subprocess.run([jdk("javac"), "--release", "17", "-encoding", "UTF-8", "-cp", str(jar),
                        "-d", str(work), *map(str, sources)], cwd=work, check=True)
        for suite in suites:
            subprocess.run([jdk("java"), "-cp", str(work) + os.pathsep + str(jar), "ru.pearl.walk." + suite],
                           cwd=work, check=True)


if __name__ == "__main__":
    run(sys.argv[1] if len(sys.argv) > 1 else None)
