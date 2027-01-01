package io.github.mmatokovic.fiskalizacija.internal.http;

import io.github.mmatokovic.fiskalizacija.FiskalizacijaException;
import io.github.mmatokovic.fiskalizacija.internal.xml.Xml;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** SOAP omotnica i HTTP POST s ograničenom veličinom odgovora. */
public final class SoapPoziv {

    public static final String NS_SOAP = "http://schemas.xmlsoap.org/soap/envelope/";

    private static final int MAKS_ODGOVOR = 10 * 1024 * 1024;

    private SoapPoziv() {
    }

    public record Odgovor(
            int status,
            String tijelo) {
    }

    /** Nova SOAP omotnica; vraća njezin prazni {@code Body}. */
    public static Element novoTijelo() {
        Document doc;
        try {
            var dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            doc = dbf.newDocumentBuilder().newDocument();
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException(e);
        }
        var envelope = doc.createElementNS(NS_SOAP, "soapenv:Envelope");
        envelope.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:soapenv", NS_SOAP);
        doc.appendChild(envelope);
        return Xml.dodaj(envelope, NS_SOAP, "soapenv:Body");
    }

    public static Element poruka(Document dokument) {
        var omotnica = dokument.getDocumentElement();
        if (!NS_SOAP.equals(omotnica.getNamespaceURI()) || !"Envelope".equals(omotnica.getLocalName())) {
            return null;
        }
        var tijela = dokument.getElementsByTagNameNS(NS_SOAP, "Body");
        if (tijela.getLength() != 1 || tijela.item(0).getParentNode() != omotnica) {
            return null;
        }
        Element poruka = null;
        for (var n = tijela.item(0).getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e) {
                if (poruka != null) {
                    return null;
                }
                poruka = e;
            }
        }
        if (poruka == null || dokument.getElementsByTagNameNS("*", poruka.getLocalName()).getLength() != 1) {
            return null;
        }
        return poruka;
    }

    public static Element odgovor(int status, String tijelo, String ime, List<String> prostori) {
        Document dokument;
        try {
            dokument = Xml.parsiraj(tijelo);
        } catch (Exception e) {
            throw new FiskalizacijaException("Odgovor nije XML (HTTP " + status + ")", status, tijelo, e);
        }
        var el = poruka(dokument);
        if (el != null && NS_SOAP.equals(el.getNamespaceURI()) && "Fault".equals(el.getLocalName())) {
            throw new FiskalizacijaException("SOAP Fault: " + Xml.tekst(el, "faultstring")
                    + " (HTTP " + status + ")", status, tijelo, null);
        }
        if (el == null || !ime.equals(el.getLocalName()) || el.getNamespaceURI() == null
                || !prostori.contains(el.getNamespaceURI())) {
            throw new FiskalizacijaException("SOAP tijelo mora sadržavati točno jedan " + ime + " (HTTP " + status + ")",
                    status, tijelo, null);
        }
        return el;
    }

    /** @throws FiskalizacijaException ako slanje ne uspije ili je odgovor prevelik */
    public static Odgovor posalji(HttpClient http, URI adresa, Duration timeout, String contentType, String soapAction,
            String soap) {
        var odgovor = http.sendAsync(HttpRequest.newBuilder(adresa)
                        .timeout(timeout)
                        .header("Content-Type", contentType)
                        .header("SOAPAction", "\"" + soapAction + "\"")
                        .POST(HttpRequest.BodyPublishers.ofString(soap, StandardCharsets.UTF_8))
                        .build(),
                info -> ogranicenoTijelo(info.statusCode()));
        try {
            var r = odgovor.get(TimeUnit.NANOSECONDS.convert(timeout), TimeUnit.NANOSECONDS);
            return new Odgovor(r.statusCode(), new String(r.body(), StandardCharsets.UTF_8));
        } catch (TimeoutException e) {
            var uzrok = new HttpTimeoutException("request timed out");
            throw new FiskalizacijaException("Slanje na " + adresa + " nije uspjelo: " + uzrok.getMessage(), 0, null, uzrok);
        } catch (ExecutionException e) {
            var uzrok = e.getCause();
            if (uzrok instanceof FiskalizacijaException greska) {
                throw greska;
            }
            throw new FiskalizacijaException("Slanje na " + adresa + " nije uspjelo: " + uzrok.getMessage(), 0, null, uzrok);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FiskalizacijaException("Slanje prekinuto", 0, null, e);
        } finally {
            odgovor.cancel(true);
        }
    }

    private static HttpResponse.BodySubscriber<byte[]> ogranicenoTijelo(int status) {
        return new HttpResponse.BodySubscriber<>() {
            private final HttpResponse.BodySubscriber<byte[]> delegat = HttpResponse.BodySubscribers.ofByteArray();
            private Flow.Subscription pretplata;
            private long velicina;

            @Override
            public CompletionStage<byte[]> getBody() {
                return delegat.getBody();
            }

            @Override
            public void onSubscribe(Flow.Subscription s) {
                pretplata = s;
                delegat.onSubscribe(s);
            }

            @Override
            public void onNext(List<ByteBuffer> dijelovi) {
                for (var dio : dijelovi) {
                    velicina += dio.remaining();
                }
                if (velicina > MAKS_ODGOVOR) {
                    delegat.onError(new FiskalizacijaException(
                            "Odgovor je veći od " + MAKS_ODGOVOR + " bajtova (HTTP " + status + ")", status, null, null));
                    pretplata.cancel();
                    return;
                }
                delegat.onNext(dijelovi);
            }

            @Override
            public void onError(Throwable e) {
                delegat.onError(e);
            }

            @Override
            public void onComplete() {
                delegat.onComplete();
            }
        };
    }
}
