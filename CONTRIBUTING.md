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

3. The release workflow accepts new tags pushed by the repository owner on commits reachable from `main`.
   Use a version such as `v1.0.0` or `v1.0.0-rc.1` with exactly one non-empty changelog entry. Snapshots are rejected.
4. After verification, the workflow signs and checks the bundle, uploads it to Central and waits for publication
   before creating the GitHub release. Qualified versions are marked as prereleases.

Use **Re-run failed jobs** to resume confirmation or GitHub publication without uploading again. If an upload
loses its response, check the tag in Central Portal before retrying. Matching published files are reused.
Partial or conflicting releases stop the workflow. Never move a release tag.

Keep `CENTRAL_USERNAME`, `CENTRAL_TOKEN`, `GPG_PRIVATE_KEY` and `GPG_PASSPHRASE` in the `release` environment.
Restrict creation of `v*` tags to release maintainers and protect them against updates and deletion.
Local `-Prelease` deployments still wait for manual publication. CI uses a disposable key and skips upload.
