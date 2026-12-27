# Contributing

## Build

```bash
./mvnw verify        # Windows: mvnw.cmd verify
```

Only JDK 21+ is required; the wrapper downloads Maven. Unit tests need no network and no real certificate.
`B2bTestnoOkruzenjeIT` calls the real Porezna uprava test environment and runs only when `FISK_P12`,
`FISK_P12_LOZINKA` and `FISK_OIB` are set (see the README). Coverage report: `fiskalizacija-core/target/site/jacoco/index.html`.

## Sources

The library follows the official sources, which are the documentation for its development:

- [porezna.gov.hr](https://porezna.gov.hr): technical specifications, XSD schemas and examples of Porezna uprava
- [web.dzs.hr](https://web.dzs.hr): KPD product classification
- [ec.europa.eu](https://ec.europa.eu): EN 16931 and European eInvoicing
- [narodne-novine.nn.hr](https://narodne-novine.nn.hr): Zakon o fiskalizaciji and its pravilnici

## Rules

- `fiskalizacija-core` must have no external dependencies, only the JDK.
- The public API is `io.github.mmatokovic.fiskalizacija` (shared), `io.github.mmatokovic.fiskalizacija.b2b` (Fiskalizacija 2.0) and `io.github.mmatokovic.fiskalizacija.b2c` (Fiskalizacija 1.0); `fiskalizacija-spring-boot-starter` adds
  `io.github.mmatokovic.fiskalizacija.spring`. Everything else goes in `io.github.mmatokovic.fiskalizacija.internal`, which
  `module-info.java` does not export.
- Write javadoc where it tells the reader something the signature does not. Doclint checks syntax and references.
- Domain names (classes, fields, methods) stay in Croatian and follow the official XSD and specification terms.
- Every behaviour change comes with a test, preferably against an official Porezna uprava example in
  `src/test/resources/primjeri`.
- Record user-visible changes in [CHANGELOG.md](CHANGELOG.md) under `Unreleased`.
- The build must pass without compiler or javadoc warnings.

## Releasing

Releases are cut from `main` with a tag; the version comes from the tag, so nothing is committed back.

1. Rename `## [Unreleased]` in `CHANGELOG.md` to `## [X.Y.Z] - YYYY-MM-DD`, add a new empty `## [Unreleased]`
   above it, and commit to `main`.
2. Tag the merge commit on `main` and push the tag:

   ```bash
   git tag vX.Y.Z
   git push origin vX.Y.Z
   ```

3. The `release` workflow checks that the tag is on `main` and that the changelog has the version, then builds,
   signs, publishes to Maven Central and waits for publication to complete.
4. Only after Central confirms publication, the workflow creates a public GitHub release with that changelog section.
   Tags with a version qualifier are marked as prereleases. A published version can never be removed from Maven Central.

Manual local deploys using `-Prelease` retain the default validation-only behavior; the tag workflow explicitly enables automatic publication.

The workflow needs the repository secrets `CENTRAL_USERNAME`, `CENTRAL_TOKEN` (a Central Portal user token),
`GPG_PRIVATE_KEY` and `GPG_PASSPHRASE`. It runs in the `release` environment, where a required reviewer can be added.
