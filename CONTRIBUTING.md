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

- `fiskalizacija-core` must have no external dependencies, only the JDK. Maven Enforcer runs
  `jdk-only-core` during validation and permits only test-scoped dependencies, including transitives.
  CI also runs `jdeps --list-deps` on the standalone core JAR on both supported CI JDKs.
- The public API is `io.github.mmatokovic.fiskalizacija` (shared), `io.github.mmatokovic.fiskalizacija.b2b` (Fiskalizacija 2.0) and `io.github.mmatokovic.fiskalizacija.b2c` (Fiskalizacija 1.0). `fiskalizacija-eracun` adds
  `io.github.mmatokovic.fiskalizacija.eracun` and `fiskalizacija-spring-boot-starter` adds
  `io.github.mmatokovic.fiskalizacija.spring`. Everything else goes in `io.github.mmatokovic.fiskalizacija.internal`, which
  `module-info.java` does not export.
- Put each record component on its own line, including in nested records. Use the existing eight-space
  continuation indent. CI checks the layout with the JDK parser. Run
  `git ls-files -z '*.java' | xargs -0 java .github/scripts/CheckRecordLayout.java` locally.
- Write javadoc where it tells the reader something the signature does not. Doclint checks syntax and references.
- Domain names (classes, fields, methods) stay in Croatian and follow the official XSD and specification terms.
- Every behaviour change comes with a test, preferably against an official Porezna uprava example in
  `src/test/resources/primjeri`.
- Keep `ph-ubl-hr` aligned with PHIVE's UBL 2.1 dependency. Verify its HR extension XSD against the
  [official UBL 2.1 eRačun archive](https://porezna.gov.hr/fiskalizacija/api/dokumenti/198) when either changes.
- Keep the [English](docs/guide.md) and [Croatian](docs/guide-hr.md) integration guides in sync.
- Record user-visible changes in [CHANGELOG.md](CHANGELOG.md) under `Unreleased`.
- The build must pass without compiler or javadoc warnings.

## UBL regression checks

After `./mvnw clean verify`, run `python3 .github/scripts/check_ubl.py`. The snapshots cover the full
generated XML for the [official examples](fiskalizacija-core/src/test/resources/primjeri/IZVORI.md).
They ignore namespace prefixes, attribute order and indentation. Review XML changes under
`fiskalizacija-eracun/target/ubl` before using `--print` to update `.github/scripts/ubl.sha256`.

The Monday 06:00 UTC workflow also runs `python3 .github/scripts/official_ubl.py`. Review new links,
changed documents and KPD changes before updating `official_ubl.sha256`. The validator ZIP includes
the KPD code list. The separate DZS check covers the version, start date, end date and legal basis.
The workflow compares the local fixtures against the official archive and the HR extension schema
against the configured ph-ubl-hr JAR. It ignores import locations resolved from the classpath.
Run `python3 -B .github/scripts/test_ubl.py` to test the checks offline.

## Release readiness

### 0.3.0

Wait for a published `phive-rules-eracun` release with HR CIUS 1.0.5. Keep PHIVE as the source of
HR CIUS rules. Before tagging, integrate the release and verify that Invoice and CreditNote select
1.0.4 through 31 December 2026 and 1.0.5 from 1 January 2027 by issue date. Test both sides of the
boundary and historical documents. Check the Java 21 and 25 builds and the Java 21 migration notice.

### 1.0.0

- [ ] After 0.3.0, review the exported types, record components, error contracts and configuration defaults.
- [ ] Freeze the proposed API at `1.0.0-rc.1` and publish the candidate using the release procedure.
- [ ] Test upgrading a consumer, review compatibility reports and document migration steps.
- [ ] Resolve regressions and repeat verification before tagging 1.0.0. If the API changes, test another candidate.

CI runs japicmp against 0.2.0 for all three published modules on JDK 21. It fails on binary
incompatibilities outside the internal packages. Run `python3 .github/scripts/check_api.py` after
`./mvnw clean verify`. The README consumer runs against 0.2.0, then against the new core JAR
without recompilation, then after recompilation. This tests a consumer upgrade on the same JDK.
The move from Java 17 to Java 21 is still a platform requirement.
Update the baseline in `.github/scripts/check_api.py` after release. Review source compatibility separately,
especially record patterns, reflection and serialisation.

The weekly check follows B2B schemas and specifications plus the first matching B2C specification, WSDL
and certificate links on the official pages. The B2C files were checked on 31 December 2026.
On rotation verify the new chain, intended role, subject and validity dates. Update public test fixtures
and hashes after review. Keep historical signer evidence for archived responses.

Review the public API and compatibility, run the full build and rehearse the release. Cover B2B and B2C
with official examples, XSD validation, Fina’s public DEMO signing tests and mock service tests for
acceptance, rejection and invalid signatures. Verify the signatures of responses from available TEST
operations and document which calls were exercised and which limitations remain.

Testing all operations with an authorised business certificate is optional. Contributors with access
to the TEST environment can share redacted results. Maintainers need no business certificate to release 1.0.0.

AS4 exchange is not a prerequisite for a stable fiscalization SDK. If added, isolate it in an optional module
with its own AMS/MPS discovery, SBDH, certificate/trust and AS4 transport tests, following the
[official technical standards](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/eracun).
An access point must also pass the [official conformance testing](https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/bezgotovinski-racuni-novosti/o/pokrenut-portal-za-testiranje).

## Compatibility policy for 1.x

The public packages listed under [Rules](#rules) and documented starter configuration form the supported API.
The 1.x line targets Java 21 or later. Preserve binary and source compatibility for supported usage in patch
and minor releases. Keep existing record components, method signatures and configuration keys stable.
Deprecate APIs with a documented replacement before removal in a major release. Raising the minimum Java
version or making incompatible public API changes requires a new major version.

Patch releases fix defects. Minor releases may add compatible functionality. Official schema, validation
rule and certificate changes can affect acceptance of existing data. Explain the affected versions, dates
and migration steps in the changelog. Internal packages, exact diagnostic text and sample code are outside
the compatibility guarantee. Compare each release to the latest stable baseline and review behaviour as
well as the binary report.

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
