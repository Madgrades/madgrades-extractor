# madgrades-extractor

Extracts UW–Madison grade distribution and course schedule PDFs into CSVs.

## Background

UW–Madison's registrar publishes [grade distribution reports](https://registrar.wisc.edu/grade-reports/) and [Departmental Instructional Reports](https://registrar.wisc.edu/curricular-build/) (DIRs), which list every section's schedule and instructors, as PDFs. Their layout has changed many times over the years. This tool reads every format, the way a person would, and turns the reports into data.

It works in stages, each optional after the first:

- `extract` reads PDFs into raw CSVs, faithful to each PDF.
- `clean` gives the raw CSVs the same columns and types for every term, and applies [corrections](docs/corrections.md).
- `normalize` turns the clean CSVs into relational tables: subjects, instructors, and per term offerings, sections, meetings, teachings and grades.
- `export` packages the tables for download, as one CSV per table, a SQLite database and a [Data Package](https://datapackage.org) descriptor.

Accuracy comes first: as of August 2026, it extracted 1,272,804 rows from the full archive with 6 known inaccuracies. [madgrades-course-data](https://github.com/Madgrades/madgrades-course-data) publishes the output for every term, and the PDFs themselves are in [madgrades-pdf-archive](https://github.com/Madgrades/madgrades-pdf-archive).

## Install

The image runs anywhere Docker does:

```bash
docker pull ghcr.io/madgrades/madgrades-extractor
```

Or build the jar, which runs on Java 8 or newer, as described in [CONTRIBUTING.md](CONTRIBUTING.md).

## Usage

From a directory holding the PDFs:

```bash
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/work" ghcr.io/madgrades/madgrades-extractor extract -o raw reports/
```

```bash
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/work" ghcr.io/madgrades/madgrades-extractor clean -o clean raw/
```

```bash
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/work" ghcr.io/madgrades/madgrades-extractor normalize -o tables clean/
```

```bash
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/work" ghcr.io/madgrades/madgrades-extractor export -o export tables/
```

With the jar, run `java -jar madgrades-extractor.jar` with the same arguments. Each command explains its options with `--help`.

[docs/output.md](docs/output.md) describes the files each stage writes, and [docs/design.md](docs/design.md) how extraction works.

## Contributing

Issues and pull requests are welcome, including reports of wrong data and requests to correct or remove a name. See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

[MIT](LICENSE) © The Madgrades contributors. This project is not affiliated with UW–Madison.
