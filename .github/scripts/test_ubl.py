import io
import unittest
from zipfile import ZipFile

from check_ubl import digest
from official_ubl import DZS, MANIFEST, PAGE, check, extension


class UblTest(unittest.TestCase):
    def test_import_locations(self):
        def schema(location, name):
            archive = io.BytesIO()
            with ZipFile(archive, "w") as files:
                files.writestr("common/HRExtensionAggregateComponents-1.xsd",
                               '<schema xmlns="http://www.w3.org/2001/XMLSchema">'
                               f'<import namespace="urn:a" {location}/><element name="{name}"/></schema>')
            return extension(archive.getvalue())

        original = schema('schemaLocation="a.xsd"', "Amount")
        self.assertEqual(original, schema("", "Amount"))
        self.assertNotEqual(original, schema("", "Other"))

    def test_snapshots(self):
        xml = '<a:Item xmlns:a="urn:a" x="1" y="2"><a:Name> A </a:Name></a:Item>'
        same = '<Item xmlns="urn:a" y="2" x="1">\n <Name> A </Name>\n</Item>'
        self.assertEqual(digest(xml), digest(same))
        for changed in (xml.replace("urn:a", "urn:b"), xml.replace(" A ", "A"), xml.replace("1", "3")):
            self.assertNotEqual(digest(xml), digest(changed))

    def test_catalogue(self):
        docs = [line.split(maxsplit=2) for line in MANIFEST.read_text(encoding="utf-8").splitlines()]
        html = "".join(f'<a href="api/dokumenti/{doc}">{name}</a>' for _, doc, name in docs)
        html += '<a href="api/dokumenti/999">Validator</a>'
        pages = {PAGE: html.encode(), DZS: b'KPD 2025. novi 119/2026. 01.01.2027 '
                 b'<span id="uiClassificationVersion_uiEndingDate">31.12.2027</span>'}
        errors = list(check(lambda url: pages.get(url, b"changed")))
        self.assertEqual(len(errors), len(docs) + 2)
        self.assertTrue(any("999" in e for e in errors))
        self.assertTrue(any("KPD" in e for e in errors))


if __name__ == "__main__":
    unittest.main()
