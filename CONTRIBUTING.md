# Contributing

## Build

```bash
./mvnw verify        # Windows: mvnw.cmd verify
```

Use JDK 21 or later. The wrapper checks the Maven distribution against its SHA-512 checksum.
Unit tests use local fixtures and a test certificate. See the [integration guide](docs/guide.md#testing)
for the optional public Fina DEMO tests and the separate Porezna service tests. Setting `FISK_P12`
enables calls to the test services, so leave it unset for offline builds.

Run `python3 -B .github/scripts/test_release.py` from the repository root to check release handling and the
versions in the README. The core coverage report is in `fiskalizacija-core/target/site/jacoco/index.html`.

## Sources

The library follows the official sources, which are the documentation for its development:

- [porezna.gov.hr](https://porezna.gov.hr): technical specifications, XSD schemas and examples of Porezna uprava
- [web.dzs.hr](https://web.dzs.hr): KPD product classification
- [ec.europa.eu](https://ec.europa.eu): EN 16931 and European eInvoicing
- [narodne-novine.nn.hr](https://narodne-novine.nn.hr): Zakon o fiskalizaciji and its pravilnici

## Rules

- `fiskalizacija-core` must have no external dependencies, only the JDK.
- The public API is `io.github.mmatokovic.fiskalizacija` (shared), `io.github.mmatokovic.fiskalizacija.b2b` (Fiskalizacija 2.0) and `io.github.mmatokovic.fiskalizacija.b2c` (Fiskalizacija 1.0). `fiskalizacija-eracun` adds
  `io.github.mmatokovic.fiskalizacija.eracun` and `fiskalizacija-spring-boot-starter` adds
  `io.github.mmatokovic.fiskalizacija.spring`. Everything else goes in `io.github.mmatokovic.fiskalizacija.internal`, which
  `module-info.java` does not export.
- Write javadoc where it tells the reader something the signature does not. Doclint checks syntax and references.
- Domain names (classes, fields, methods) stay in Croatian and follow the official XSD and specification terms.
- Every behaviour change comes with a test, preferably against an official Porezna uprava example in
  `src/test/resources/primjeri`.
- Keep the [English](docs/guide.md) and [Croatian](docs/guide-hr.md) integration guides in sync.
- Record user-visible changes in [CHANGELOG.md](CHANGELOG.md) under `Unreleased`.
- The build must pass without compiler or javadoc warnings.

## Releasing

Tag a commit on `main` to set the published version. The default `revision` in `pom.xml` is for local snapshot builds.

1. Rename `## [Unreleased]` in `CHANGELOG.md` to `## [X.Y.Z] - YYYY-MM-DD`, add a new empty `## [Unreleased]`
   above it and update the snapshot for the next development cycle. For a stable release, update the README
   in the same commit, including the compatibility table, Maven coordinates and Javadoc links. Keep prereleases
   out of the installation instructions. Verify the changes on `main` before tagging.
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
