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
JAVA = ROOT / "app/src/main/java"
NPC = JAVA / "ru/pearl/walk"
JAR_URL = "https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar"
JAR_SHA256 = "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed"


def jdk(tool):
    if os.environ.get("JAVA_HOME"):
        return str(Path(os.environ["JAVA_HOME"]) / "bin" / (tool + ".exe" if os.name == "nt" else tool))
    return shutil.which(tool) or tool


def keystore_stub(work):
    source = work / "NpcKeyStore.java"
    source.write_text("package ru.pearl.walk; final class NpcKeyStore { String load() { return null; } }",
                      encoding="utf-8")
    return source


def run(json_jar=None):
    with tempfile.TemporaryDirectory(prefix="plaza-npc-") as work:
        work = Path(work)
        jar = Path(json_jar).resolve() if json_jar else work / "json-20240303.jar"
        if not json_jar:
            urllib.request.urlretrieve(JAR_URL, jar)
        if hashlib.sha256(jar.read_bytes()).hexdigest() != JAR_SHA256:
            raise ValueError("Expected org.json:json:20240303")

        # Tests exercise the real game classes with Android asset and credential stubs.
        sources = [NPC / name for name in ("NpcSystem.java", "NpcRagdoll.java", "NpcEncounters.java", "NpcDialogue.java")]
        suites = ("NpcAgentCheck", "NpcAgencyCheck", "NpcConversationMotionCheck", "NpcDailyCheck", "NpcDailyAssetCheck", "NpcInteractionCheck", "NpcNavigationCheck", "NpcPlacesCheck", "NpcDriveNavigationCheck",
                  "NpcQualityCheck", "NpcSurvivalCheck", "NpcTraversalCheck", "NpcVehicleCheck", "NpcNeuralTextCheck", "NpcVoiceModelCheck")
        sources.extend((ROOT / "validation/android").rglob("*.java"))
        sources.append(keystore_stub(work))
        sources.extend(ROOT / "tests" / "npc" / (suite + ".java") for suite in suites)
        subprocess.run([jdk("javac"), "--release", "17", "-encoding", "UTF-8", "-cp", str(jar),
                        "-sourcepath", str(JAVA), "-d", str(work), *map(str, sources)], cwd=ROOT, check=True)
        for suite in suites:
            subprocess.run([jdk("java"), "-cp", str(work) + os.pathsep + str(jar), "ru.pearl.walk." + suite],
                           cwd=ROOT, check=True)


if __name__ == "__main__":
    run(sys.argv[1] if len(sys.argv) > 1 else None)
