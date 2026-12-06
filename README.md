# madgrades-extractor

Extract structured tabular data from UW–Madison academic PDF reports.

This repository owns the extraction and transformation step between source PDFs and downstream datasets. It handles PDF-specific structure, carries contextual information across pages and sections, applies narrowly scoped cleanup rules, and produces flat records suitable for analysis or further processing.

Raw PDFs are maintained separately in [`madgrades-pdf-archive`](https://github.com/Madgrades/madgrades-pdf-archive). Converting extracted records into Madgrades' relational data model is also outside the scope of this repository.

## Overview

This tool extracts data from the University of Wisconsin–Madison's [Percentage Distribution of Grades Reports (PDGR)](https://registrar.wisc.edu/grade-reports/#:~:text=Course%20Grade%2DDistribution%20Reports) and [Departmental Instructional Reports (DIR)](https://registrar.wisc.edu/curricular-build/#dir:~:text=The%20Departmental%20Instructional%20Report%20%28DIR%29%20contains%20every%20scheduled%20course%20section%20for%20every%20department%2E), interprets the data as a human would, converts them to tabular form, and outputs them as CSV files.

* **Accurate:** This extractor was designed and built with accuracy as its most important feature from its conception. Though verifying 100% accuracy would be a monumental task, this tool's output has tested against the outputs of all other similar projects. As of August 2026, this tool extracts 1,940,159 PDF lines with 1,272,804 rows of actual data, while having only 6 known inaccuracies, resulting in an estimated 99.9995% accuracy.
* **Fast:** Built with [tabula-java](https://github.com/tabulapdf/tabula-java), this tool is dramatically faster than comparable tools built on other PDF parsing libraries. Additionally, this tool can take advantage of multithreading.
* **Maintainable:** Despite the inherent headaches that come with extracting data from PDFs, this tool was intended to be maintainable. It was built with the mindset that there are more new PDF formats to come, and they may even look wildly different from existing ones.

## Responsibilities

This project is responsible for:

* reading UW–Madison academic PDFs
* identifying records and relevant fields
* handling page boundaries, repeated headers, section transitions, and other PDF layout quirks
* carrying contextual values into individual records when necessary
* applying deterministic cleanup and correction rules
* producing flat tabular output
* measuring extraction consistency and detecting likely regressions

It is not responsible for:

* downloading or archiving source PDFs
* maintaining Madgrades' relational database schema
* building an API, frontend, or general-purpose data platform

## Getting Started

1. Ensure you have a Java 8 Runtime Environment.

2. Build from source with Maven: clone this repository and build with `mvn clean install`.

3. Obtain the report PDFs you want to extract data from. The recommended source is [this archive](https://github.com/Madgrades/madgrades-pdf-archive).

4. Run with `java -jar Madison-Courses-Extractor.jar` and the usage instructions.

## Development

Building needs JDK 21 (the jar itself still runs on Java 8). The Maven Wrapper downloads the pinned Maven version:

```
./mvnw verify                      # compile (warnings are errors), check formatting, run golden tests
./mvnw spotless:apply              # format the code
UPDATE_GOLDENS=1 ./mvnw test       # rewrite goldens after an intended output change, then review the diff
```

Golden tests run a few real pages from each report format (`src/test/resources/fixtures`) through the extractor and compare the CSVs with `src/test/resources/goldens`. A changed golden is a changed extraction result, so say why in the commit.

## Usage

`madgrades-extractor extract` (or just `madgrades-extractor` with PDFs) writes one raw CSV per PDF. `clean` and `normalize` are described [below](#cleaning-optional).

```
Usage: madgrades-extractor extract [-ehvV] [-o=<outputDirectory>]
                                   [-t=<threadCount>] INPUT...
Extracts raw CSVs from report PDFs, one per PDF, faithful to the PDF.
      INPUT...     PDF files and/or directories to process.
  -e, --excluded   Also write excluded rows output files.
  -h, --help       Show this help message and exit.
  -o, --output-dir=<outputDirectory>
                   Directory where output files will be written.
  -t, --threads=<threadCount>
                   Number of extraction threads.
  -v, --verbose    Print abnormal-row warnings.
  -V, --version    Print version information and exit.
```

> [!WARNING]
> Due to Tabula not being thread-safe, as you increase the number of threads, memory requirements go up.

## Docker

Without installing Java, run the published image from the directory holding your files:

```
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/work" ghcr.io/madgrades/madgrades-extractor -o raw reports/
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/work" ghcr.io/madgrades/madgrades-extractor clean -o clean raw/
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/work" ghcr.io/madgrades/madgrades-extractor normalize -o tables clean/
```

Images are tagged `latest` (the head of `main`) and `sha-<commit>`. For development, the repo includes a dev container (`.devcontainer/`) with JDK 21, for VS Code, Codespaces or any editor that supports dev containers.

## Cleaning (optional)

Raw output is faithful to each PDF, so columns and conventions differ between report formats and years. `clean` turns a directory of raw CSVs into `grades/<term>.csv` and `dir/<term>.csv`, keeping each report's shape but with the same columns and types for every term:

```
java -jar madgrades-extractor.jar extract -o raw reports/
java -jar madgrades-extractor.jar clean -o clean raw/
```

- `.` means zero. Sections with 5 or fewer grades are redacted in the reports (GPA `***`, blank grades). They get `redacted = true` and blank, not zero, values.
- Counts are `round(num_grades * pct / 100)`; the printed percentages are kept alongside.
- Report rows are kept at their grain: a DIR section with several meetings or instructors has several rows.
- Every row has a `source` column pointing at its raw CSV line and PDF page.

The fields, what each means and which raw headers hold it are in [`clean/Schema.kt`](src/main/kotlin/com/madgrades/extractor/clean/Schema.kt).

## Normalizing (optional)

`normalize` turns the output of `clean` into relational tables, one row per key, with the key columns first:

```
java -jar madgrades-extractor.jar normalize -o tables clean/
```

| Table | One row per | Key |
| --- | --- | --- |
| `subjects.csv` | subject | `subject_code` |
| `instructors.csv` | instructor | `instructor_id` |
| `offerings/<term>.csv` | course offered under a subject and number, with its title and cross-listing | `term_code`, `subject_code`, `course_number`, `offer` |
| `sections/<term>.csv` | section, from the DIRs | `term_code`, `subject_code`, `course_number`, `offer`, `session`, `component`, `section` |
| `meetings/<term>.csv` | time and place a section meets | the section's key, plus every meeting column |
| `teachings/<term>.csv` | instructor of a section | the section's key, `instructor_id`, `instructor_role` |
| `grades/<term>.csv` | grade distribution, from the grade reports | `term_code`, `subject_code`, `course_number`, `section`, `section_extra`, `occurrence` |

- Names in `subjects` and `instructors` are the latest term's (its most common value, if it has several). Course titles change and numbers get reused, so titles stay per term in `offerings`, from that term's grade report.
- The reports don't say what's cross-listed, so `offerings` infers it per term: listings with the same course number that share an identical section (session, component, section number, meetings and instructors) are one course, named by its listing with the lowest offer number, e.g. `320-561`. From 1204 on, the DIRs number a cross-listed course's listings, and `cross_listing_basis` is `offer_numbers` when those numbers confirm it. Otherwise it's `shared_sections`, or blank for terms without a DIR, whose cross-listing is unknown.
- Grouping a course across terms is left to consumers: cross-listings change over time, and the university can reuse a retired number for a different course.
- `grades` is its own table because grade reports don't print a section's session or component and go back further than the DIRs. It joins to `sections` on term, subject, course and section.
- `occurrence` numbers sections a grade report prints more than once (e.g. the same section number in two sessions), in report order.
- Lines of one section that disagree on its enrollment or school fail the run. Tables are described in [`normalize/Tables.kt`](src/main/kotlin/com/madgrades/extractor/normalize/Tables.kt).

## Corrections

The extractor ships its corrections in [`corrections.textproto`](src/main/resources/madgrades/extractor/corrections.textproto), with [`corrections.proto`](src/main/proto/madgrades/extractor/corrections.proto) as the schema. Each rule says where it applies, what it does, and its justification, which is one of:

- **A data error:** the report or extraction got something wrong, such as a spreadsheet error printed in place of a GPA. These are suggested fixes: `clean` applies them unless run with `--no-corrections`.
- **A personal request:** someone asked for a name correction or to be removed. These **always apply**, to raw output too, however the tool is run. They match on instructor ID, never on a name, and cite only where the request was made.

`clean` warns about a data error rule that applies to the reports but changes nothing; `--strict` makes that a failure. Without corrections, any value that can't be cleaned fails the run with its source line. [madgrades-course-data](https://github.com/Madgrades/madgrades-course-data) is the canonical run of this tool and its corrections.

## Documentation

To learn more about the design philosophy for this extractor, known limitations, and implementation details, read [docs.md](./docs.md)

*This project is unaffiliated with UW–Madison* 
