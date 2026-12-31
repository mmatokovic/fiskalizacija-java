"""Compare public JVM descriptors and compile the README consumer on both versions."""
import os
import re
import subprocess
import tempfile
from pathlib import Path
from zipfile import ZipFile

BASELINE = "0.2.0"
CENTRAL = "https://repo.maven.apache.org/maven2/io/github/mmatokovic/fiskalizacija"


def api(jar):
    with ZipFile(jar) as archive:
        classes = [name[:-6].replace("/", ".") for name in archive.namelist()
                   if name.startswith("io/github/mmatokovic/fiskalizacija/") and name.endswith(".class")
                   and "/internal/" not in name and not name.endswith("package-info.class")]
    output = subprocess.check_output(["javap", "-classpath", jar, "-public", "-s", *classes], text=True)
    symbols = set()
    for line in output.splitlines():
        if line.endswith("{"):
            owner = line.split("{")[0].split("<")[0] if line.startswith("public ") else None
            if owner:
                owner = re.split(r" extends | implements ", owner.strip())[0]
                symbols.add(owner)
        elif line.startswith("  public "):
            member = line.split("(")[0].rstrip(";").split()[-1]
            kind = "static" if " static " in line else "instance"
        elif line.strip().startswith("descriptor:") and owner:
            symbols.add(f"{owner} {kind} {member} {line.strip()}")
    if not symbols:
        raise SystemExit(f"No public API in {jar}")
    return symbols


def read_invoice(jar, work):
    source = Path("README.md").read_text(encoding="utf-8").split("## Quick start")[1].split("```java")[1].split("```")[0]
    path = work / "ReadInvoice.java"
    path.write_text(source, encoding="utf-8")
    subprocess.run(["javac", "-cp", jar, path], check=True)
    sample = "fiskalizacija-examples/src/main/resources/primjer-eracun.xml"
    output = subprocess.check_output(["java", "-cp", f"{jar}{os.pathsep}{work}", "ReadInvoice", sample], text=True)
    if output.strip() != "1-P1-1":
        raise SystemExit(f"Unexpected invoice number with {jar}: {output}")


with tempfile.TemporaryDirectory() as tmp:
    for module in ("core", "eracun", "spring-boot-starter"):
        artifact = f"fiskalizacija-{module}"
        old = Path(tmp) / f"{artifact}-{BASELINE}.jar"
        subprocess.run(["curl", "-fsSL", "--retry", "3", f"{CENTRAL}/{artifact}/{BASELINE}/{old.name}", "-o", old],
                       check=True)
        current, = Path(artifact, "target").glob(f"{artifact}-*-SNAPSHOT.jar")
        missing = api(old) - api(current)
        if missing:
            raise SystemExit("Missing public API:\n" + "\n".join(sorted(missing)))
        if module == "core":
            for version in (old, current):
                read_invoice(version, Path(tmp))
        print(f"{artifact} passed against {BASELINE}")
