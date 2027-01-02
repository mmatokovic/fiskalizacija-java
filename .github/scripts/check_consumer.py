"""Run a standalone Maven consumer against the publication POMs and JARs."""
import os
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

parent = ET.parse("target/.flattened-pom.xml")
version = parent.findtext("{*}version")
wrapper = "mvnw.cmd" if os.name == "nt" else "./mvnw"

with tempfile.TemporaryDirectory() as tmp:
    work = Path(tmp)
    repo = work / "repo"
    for module in ("parent", "core", "eracun"):
        artifact = f"fiskalizacija-{module}"
        source = Path("." if module == "parent" else artifact)
        dest = repo / "io/github/mmatokovic/fiskalizacija" / artifact / version
        dest.mkdir(parents=True)
        shutil.copy(source / "target/.flattened-pom.xml", dest / f"{artifact}-{version}.pom")
        if module != "parent":
            shutil.copy(source / "target" / f"{artifact}-{version}.jar", dest)

    pom = work / "pom.xml"
    pom.write_text(f"""<project>
    <modelVersion>4.0.0</modelVersion>
    <groupId>consumer</groupId>
    <artifactId>example</artifactId>
    <version>1</version>
    <dependencies>
        <dependency>
            <groupId>io.github.mmatokovic.fiskalizacija</groupId>
            <artifactId>fiskalizacija-eracun</artifactId>
            <version>{version}</version>
        </dependency>
    </dependencies>
</project>""", encoding="utf-8")
    cp = work / "classpath"
    subprocess.run([wrapper, "-B", "-ntp", "-f", pom, f"-Dmaven.repo.local={repo}",
                    "org.apache.maven.plugins:maven-dependency-plugin:3.11.0:build-classpath",
                    f"-Dmdep.outputFile={cp}"], check=True)
    classpath = cp.read_text().strip()
    for bom in parent.findall("{*}dependencyManagement/{*}dependencies/{*}dependency"):
        group = bom.findtext("{*}groupId")
        if group.startswith("com.helger.") and bom.findtext("{*}scope") == "import":
            directory = repo.joinpath(*group.split("."))
            for jar in map(Path, classpath.split(os.pathsep)):
                if jar.parents[2] == directory and jar.parent.name != bom.findtext("{*}version"):
                    raise SystemExit(f"{jar.name} differs from {bom.findtext('{*}artifactId')}")
    args = work / "args"
    args.write_text('-cp "' + classpath.replace(os.sep, "/") + '"')
    subprocess.run(["java", f"@{args}", Path(__file__).with_name("ConsumerIT.java")], check=True)
