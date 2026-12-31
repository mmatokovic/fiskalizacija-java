package io.github.mmatokovic.fiskalizacija;

import java.io.Serial;
import java.util.List;

/** Potpisani zahtjev ne prolazi službenu XSD shemu, pa nije poslan. */
public class NeispravanZahtjevException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    @SuppressWarnings("serial")
    private final List<String> greske;

    public NeispravanZahtjevException(List<String> greske) {
        super(Oib.prikrij(String.join("; ", greske)));
        this.greske = List.copyOf(greske);
    }

    public List<String> greske() {
        return greske;
    }
}
