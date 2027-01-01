# Službeni primjeri eRačuna

Porezna uprava, [Primjeri eRačuna](https://porezna.gov.hr/fiskalizacija/api/dokumenti/158),
objavljeno 12. 12. 2025., provjereno 1. 1. 2027.

SHA-256 ZIP arhive `4ee27e233b8f803e900029c8617d5a2d78f47d262c4e25a9980e424be2b28695`.

Mapa `eracuni` sadrži 20 izvornih XML dokumenata s prilagođenim imenima datoteka.
Pri usporedbi zanemarujemo oznaku UTF-8 BOM i razlike u završecima redaka.

Za pozitivne testove `Primjeri.primjer` u memoriji pomiče datume iz 2025. u 2026.
i mijenja OIB 12345678901 u 12345678903 zbog kontrolne znamenke.
Službeni primjer leasinga bez KPD-a ostaje negativan test. Generator za usporedbu
koristi ogledni KPD 29.10.21. Oznaku treba odabrati prema stvarnoj isporuci.

Kod promjene arhive provjerite sadržaj, prilagodbe i rezultate parsera i validatora
prije izmjene kontrolnih zbrojeva. Upute su u CONTRIBUTING.md.
