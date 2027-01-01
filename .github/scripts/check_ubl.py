"""Compare all generated documents with the UBL regression snapshots."""
import difflib
import hashlib
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

OUTPUT = Path("fiskalizacija-eracun/target/ubl")
SNAPSHOTS = Path(__file__).with_name("ubl.sha256")


def digest(xml):
    root = ET.fromstring(xml)
    for node in root.iter():
        if len(node) and node.text and not node.text.strip():
            node.text = None
        if node.tail and not node.tail.strip():
            node.tail = None
    canonical = ET.canonicalize(ET.tostring(root), rewrite_prefixes=True)
    return hashlib.sha256(canonical.encode()).hexdigest()


if __name__ == "__main__":
    expected = SNAPSHOTS.read_text(encoding="utf-8").splitlines()
    actual = [f"{digest(f.read_bytes())}  {f.name}" for f in sorted(OUTPUT.glob("*.xml"), key=lambda f: f.name)]
    if sys.argv[1:] == ["--print"]:
        print(*actual, sep="\n")
    elif not actual or expected != actual:
        print(*difflib.unified_diff(expected, actual, "baseline", "generated", lineterm=""), sep="\n")
        sys.exit("Review generated UBL before updating ubl.sha256")
