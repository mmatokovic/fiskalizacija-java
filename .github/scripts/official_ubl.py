"""Compare the eRačun catalogue and published files without changing the checkout."""
import hashlib
import io
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile

BASE = "https://porezna.gov.hr/fiskalizacija"
PAGE = BASE + "/bezgotovinski-racuni/eracun"
DZS = "https://web.dzs.hr/app/klasus/ClassificationVersionFrm.aspx?id=19680808"
MANIFEST = Path(__file__).with_name("official_ubl.sha256")


def fetch(url):
    return subprocess.check_output(["curl", "-fsSL", "--retry", "2", "--max-time", "60", url])


def extension(archive):
    with ZipFile(io.BytesIO(archive)) as files:
        name, = [n for n in files.namelist() if n.endswith("/HRExtensionAggregateComponents-1.xsd")]
        root = ET.fromstring(files.read(name))
    # ph-ubl resolves UBL imports from its classpath.
    for node in root.findall("{http://www.w3.org/2001/XMLSchema}import"):
        node.attrib.pop("schemaLocation", None)
    return ET.canonicalize(ET.tostring(root), strip_text=True)


def examples(archive):
    def normalize(data):
        return data.decode("utf-8-sig").replace("\r\n", "\n").strip()

    folder = Path("fiskalizacija-core/src/test/resources/primjeri/eracuni")
    with ZipFile(io.BytesIO(archive)) as files:
        official = sorted(normalize(files.read(n)) for n in files.namelist() if n.endswith(".xml"))
    return official == sorted(normalize(f.read_bytes()) for f in folder.glob("*.xml"))


def check(download):
    expected = {}
    for line in MANIFEST.read_text(encoding="utf-8").splitlines():
        digest, doc, name = line.split(maxsplit=2)
        expected[doc] = digest, name
    html = download(PAGE).decode("utf-8")
    links = re.findall(r'api/dokumenti/(\d+)"[^>]*>(.*?)</a>', html, re.S)
    titles = {doc: re.sub("<[^>]+>", "", body).strip() for doc, body in links}
    for doc, (digest, name) in expected.items():
        url = f"{BASE}/api/dokumenti/{doc}"
        if not titles.get(doc, "").startswith(name):
            yield f"Review missing or renamed {name} ({doc}) on {PAGE}"
            continue
        data = download(url)
        if hashlib.sha256(data).hexdigest() != digest:
            yield f"Review changed {name} at {url}"
        elif name == "Primjeri eRačuna" and not examples(data):
            yield f"Review local XML examples against {url}"
        elif name == "UBL2.1 eRačun":
            version = ET.parse("pom.xml").findtext("{*}properties/{*}ph-ubl.version")
            jar = f"https://repo.maven.apache.org/maven2/com/helger/ubl/ph-ubl-hr/{version}/ph-ubl-hr-{version}.jar"
            if extension(data) != extension(download(jar)):
                yield f"Review ph-ubl-hr {version} against {url}"
    for doc, title in titles.items():
        if doc not in expected and re.search("validator|ubl|primjeri eračuna|specifikacija osnovne|aplikacijski odgovor|kpd", title, re.I):
            yield f"Review new eRačun document {doc} on {PAGE}"
    dzs = download(DZS).decode("utf-8")
    active = re.search(r'id="uiClassificationVersion_uiEndingDate"[^>]*>\s*</span>', dzs)
    if not active or not all(token in dzs for token in ("KPD 2025. novi", "119/2026.", "01.01.2027")):
        yield f"Review KPD version and legal basis on {DZS}"


if __name__ == "__main__":
    errors = list(check(fetch))
    for error in errors:
        print(f"::error::{error}")
    sys.exit(bool(errors))
