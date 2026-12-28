package io.github.mmatokovic.fiskalizacija.internal.xml;

import org.junit.jupiter.api.Test;
import org.xml.sax.SAXException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class XmlTest {

    @Test
    void ogranicavaDubinuXmlDokumenta() throws Exception {
        assertEquals("a", Xml.parsiraj("<a>".repeat(256) + "</a>".repeat(256)).getDocumentElement().getLocalName());
        assertThrows(SAXException.class, () -> Xml.parsiraj("<a>".repeat(257) + "</a>".repeat(257)));
    }

    @Test
    void neDopustaDoctype() {
        assertThrows(SAXException.class, () -> Xml.parsiraj("<!DOCTYPE a><a/>"));
    }
}
