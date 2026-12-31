"""Check binary compatibility, upgrade a compiled consumer and rebuild it."""
import hashlib
import os
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

BASELINE = "0.2.0"
CENTRAL = "https://repo.maven.apache.org/maven2"
GROUP = "io/github/mmatokovic/fiskalizacija"
JAPICMP = "1.1.0"
SHA256 = "beb37e11f1db1defa2be3671d7172158ce99860e1e2783dc149b30567da3e947"


def download(path):
    dest = work / path.split("/")[-1]
    subprocess.run(["curl", "-fsSL", "--retry", "3", f"{CENTRAL}/{path}", "-o", dest], check=True)
    return dest


def spring_classpath(parent):
    boot = ET.parse(parent).findtext("{*}properties/{*}spring-boot.version")
    group = "org/springframework"
    pom = download(f"{group}/boot/spring-boot/{boot}/spring-boot-{boot}.pom")
    framework = ET.parse(pom).findtext(".//{*}dependency[{*}artifactId='spring-context']/{*}version")
    if not framework:
        raise SystemExit(f"No spring-context version in {pom}")
    return os.pathsep.join(str(download(f"{group}/{artifact}/{version}/{artifact.split('/')[-1]}-{version}.jar"))
                           for artifact, version in (("boot/spring-boot-autoconfigure", boot),
                                                     ("boot/spring-boot", boot),
                                                     ("spring-context", framework), ("spring-core", framework)))


def read_invoice(old, current):
    source = Path("README.md").read_text(encoding="utf-8").split("## Quick start")[1].split("\x60\x60\x60java")[1].split("\x60\x60\x60")[0]
    path = work / "ReadInvoice.java"
    path.write_text(source, encoding="utf-8")
    sample = "fiskalizacija-examples/src/main/resources/primjer-eracun.xml"
    for compile_with, run_with in ((old, old), (None, current), (current, current)):
        if compile_with:
            subprocess.run(["javac", "-cp", compile_with, path], check=True)
        cmd = ["java", "-cp", f"{run_with}{os.pathsep}{work}", "ReadInvoice", sample]
        if subprocess.check_output(cmd, text=True).strip() != "1-P1-1":
            raise SystemExit(f"Unexpected invoice number with {run_with}")


with tempfile.TemporaryDirectory() as tmp:
    work = Path(tmp)
    tool = download(f"com/github/siom79/japicmp/japicmp/{JAPICMP}/japicmp-{JAPICMP}-jar-with-dependencies.jar")
    if hashlib.sha256(tool.read_bytes()).hexdigest() != SHA256:
        raise SystemExit("Unexpected japicmp checksum")
    for module in ("core", "eracun", "spring-boot-starter"):
        artifact = f"fiskalizacija-{module}"
        old = download(f"{GROUP}/{artifact}/{BASELINE}/{artifact}-{BASELINE}.jar")
        current, = Path(artifact, "target").glob(f"{artifact}-*-SNAPSHOT.jar")
        cmd = ["java", "-jar", tool, "--old", old, "--new", current,
               "--exclude", "io.github.mmatokovic.fiskalizacija.internal",
               "--only-incompatible", "--error-on-binary-incompatibility"]
        if module == "spring-boot-starter":
            parent = download(f"{GROUP}/fiskalizacija-parent/{BASELINE}/fiskalizacija-parent-{BASELINE}.pom")
            cmd.extend(["--old-classpath", spring_classpath(parent), "--new-classpath", spring_classpath("pom.xml")])
        subprocess.run(cmd, check=True)
        if module == "core":
            read_invoice(old, current)
