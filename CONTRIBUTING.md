# Contributing

Thanks for helping improve the extractor.

## Reporting a problem

Open an issue for wrong or missing data, a report the extractor can't read, or a request to correct or remove a name. For data, include the term and the course or section. A name request can stay vague in public; we'll follow up.

## Development

Building needs JDK 21, although the jar runs on Java 8. The repo also has a [dev container](.devcontainer/devcontainer.json) with everything installed. The Maven Wrapper downloads the pinned Maven version:

```bash
./mvnw verify
```

This compiles with warnings as errors, checks formatting, and runs the unit, golden and end-to-end tests with a 90% line coverage floor. The jar is written to `target/madgrades-extractor.jar`.

To format the code:

```bash
./mvnw spotless:apply
```

### Golden tests

Golden tests run a few real pages from each report format through each stage and compare the output with goldens in `src/test/resources`. After an intended change in output, rewrite the goldens and review the diff:

```bash
UPDATE_GOLDENS=1 ./mvnw test
```

A changed golden is a changed dataset, so say why in the pull request.

### Writing tests

Tests use JUnit and [Truth](https://truth.dev). Each test checks one behavior, named in plain words, e.g. `` `a blank never replaces a value` ``. Setup is fine, and a test can be a single statement.

## Pull requests

Keep each pull request to one change, ideally one commit, and describe what it changes and how you tested it. When moving or renaming files, use `git mv` so history follows them.

## Corrections

Corrections are rules in [`corrections.textproto`](src/main/resources/madgrades/extractor/corrections.textproto), not code. See [docs/corrections.md](docs/corrections.md).
