# Output

Each stage reads the previous stage's output.

## Raw CSVs

`extract` writes one CSV per PDF, named by term and report: `1264-PDGR.csv` for a grade report, `1272-DIR.csv` for a DIR. Columns and values are as the PDF prints them, so they differ between report formats and years. The one exception is redaction: the registrar printed two grade reports, 1032 (Fall 2002) and 1224 (Spring 2022), without redacting sections with 5 or fewer grades, so `extract` redacts those rows the way every other report prints them. With `-e`, it also writes the lines it left out, such as page headers, to `<term>-<report>-excluded.csv`. `extract` fails when a grade report's sections don't add up to the number of grades on its last page's Grand Total line; four old reports (1064, 1072, 1084 and 1094) print no such number, so theirs isn't checked.

## Clean CSVs

`clean` writes `grades/<term>.csv` and `dir/<term>.csv`. Each keeps its report's rows, but with the same columns and types for every term:

- `.` in a report means zero.
- The registrar redacts sections with 5 or fewer grades: the GPA prints as `***` and the grades are blank. These rows have `redacted = true`, and their grades are blank, meaning unknown, rather than zero.
- Grade counts are `round(num_grades * pct / 100)`, with the printed percentages kept alongside.
- A DIR lists a section once per meeting time and instructor, so a section can have several rows.
- Every row's `source` column points to its raw CSV line and PDF page.
- `clean` fails when a section with 5 or fewer grades isn't redacted, or when more than 3% of a term's sections (Law aside) print a GPA their grade counts don't give, beyond rounding. Every term is under 2.5%; a misread column is far over.

[`clean/Schema.kt`](../src/main/kotlin/com/madgrades/extractor/clean/Schema.kt) defines every field, and which raw headers hold it.

## Tables

`normalize` writes relational tables with one row per key, key columns first. Tables that belong to a term are written one file per term.

### subjects.csv

One row per `subject_code`, with its abbreviation and names. Names are the latest term's, or its most common value if it prints several.

### instructors.csv

One row per `instructor_id`, with the instructor's latest name.

### offerings/\<term\>.csv

One row per course offered under a subject and number, keyed by `term_code`, `subject_code`, `course_number` and `offer`, with its title that term. Titles are per term because they change, and the university can reuse a retired course number for a different course.

The reports don't say which courses are cross-listed, so it's inferred per term. Listings with the same course number that share an identical section (session, component, section number, meetings and instructors) are one course. `cross_listing` names the course by its listing with the lowest offer number, e.g. `320-561`. `cross_listing_basis` says how that was decided:

- `offer_numbers`: from 1204 on, the DIRs number each listing of a cross-listed course, and those numbers confirm the grouping.
- `shared_sections`: shared sections alone. Before 1204, this can't tell cross-listed courses from courses that share a classroom and meeting time.
- blank: the term has no DIR, so its cross-listing is unknown.

Grouping a course across terms is left to consumers, since cross-listings change over time.

### sections/\<term\>.csv

One row per section in a DIR, keyed by `term_code`, `subject_code`, `course_number`, `offer`, `session`, `component` and `section`, with its school and enrollment. If a section's DIR lines disagree on these, the run fails.

### meetings/\<term\>.csv

One row per time and place a section meets: the section's key plus the meeting's times, days and facility.

### teachings/\<term\>.csv

One row per instructor of a section: the section's key plus `instructor_id` and, from 1204 on, `instructor_role`.

### grades/\<term\>.csv

One row per grade distribution in a grade report, keyed by `term_code`, `subject_code`, `course_number`, `section`, `section_extra` and `occurrence`. Grade reports don't print a section's session or component, and they go back further than the DIRs, so this table joins to `sections` on term, subject, course and section. `occurrence` numbers sections a report prints more than once, such as the same section number in two sessions.

[`normalize/Tables.kt`](../src/main/kotlin/com/madgrades/extractor/normalize/Tables.kt) defines every table.

## Export

`export` packages the tables for download:

- One CSV per table, combining every term.
- `course-data.sqlite`, with every table. Numbers are stored as numbers, booleans as 1 or 0, and blanks as NULL. Codes such as section `001` stay text. Each table's key is indexed, plus a few common lookups such as `teachings.instructor_id`.
- `datapackage.json`, a [Data Package](https://datapackage.org) descriptor with every file's description and every column's type and meaning.

Column types and descriptions come from [`normalize/Tables.kt`](../src/main/kotlin/com/madgrades/extractor/normalize/Tables.kt), so the database and descriptor always match the tables.

## Catalog

The Guide course catalog has the same three layers. An edition is named by its academic year and its edition number in the PDF archive's manifest, such as `2025-26.1` for the fall catalog and `2025-26.2` for its spring update, and the PDF must be named so (`2025-26.1.pdf`).

**Raw.** `catalog` reads each courses PDF and writes only its raw layer, `<edition>/`, interpreting nothing:

- `entries.csv`: one row per printed entry, in reading order: `page` and `column` of its header (1 left, 2 right, 0 full width), `last_page`, `header` (the header line and any wrapped title lines), `credits` (the credits line), `description`, and each labelled field with its label, as printed: `requisites`, `course_designation`, `repeatable_for_credit`, `last_taught` and `learning_outcomes` (whose outcomes each end with their `Audience:` line). Lines are separated by newlines; a field the entry doesn't print is empty.
- `toc.csv`: the table of contents' subject lines, with their page.

Two columns are read in order by splitting each page at the empty band near its middle, after dropping the running header. A header wrapped at its dash or inside its listings is joined back into one line. A run fails when a line looks like a course header but doesn't parse, a labelled field appears twice in an entry, or an entry has no credits line.

**Clean.** `clean`, given a raw directory with a `guide-catalog/` folder, reads only those raw files and writes `guide-catalog/<edition>/`:

- `courses.csv`: one row per course. A cross-listed course prints under each of its subjects and is kept once, keyed by `code`, its listings sorted and joined with `/` plus its number (`COMP SCI/E C E 354`). Columns: `title`, `credits_min`, `credits_max`, `description`, `requisites` (the text as printed), `requisite_status` (`full`, `partial`, `unparsed` or `none`), `repeatable`, `last_taught`, `last_taught_term` (its term code), `sections` (the subjects it printed under), `page`, `column` and `learning_outcomes`.
- `listings.csv`: `code`, `subject`, `number`, one row per listing.
- `designations.csv`: `code`, `category`, `value`, `designation_code` (`QR-A`, `COMM-B`, `H`, breadth letters such as `H|S` for "either", `FL-2`, `ETHNIC`, a level) and `section_specific`, true for designations that apply only to some sections, such as Honors Optional.
- `requisites.jsonl`: one object per course with requisites: `code`, `text`, `status`, `tree` (an AND/OR tree of courses, standing, consent, programs, placement, general education, credits and unread text), `exclusions` (courses whose credit bars enrollment) and `edges` (each course the tree needs: `required`, `one_of` or `concurrent`).
- `requisites.csv`: the same requisites as rows, `tree` and `exclusions` as JSON: `code`, `text`, `status`, `tree`, `exclusions`.
- `requisite_edges.csv`: the same edges as rows: `code`, `required_code`, `kind`.

It fails when a field has the wrong shape (Last Taught that isn't a term, which is text from the next entry). `guide-catalog/coverage.md` lists, per edition, how many requisites were read, the commonest unread phrases, cross-listed copies that disagree (the fuller copy is kept), and subjects whose entry count moved more than 10% since the edition before.

**Tables.** `normalize`, given a clean directory with `guide-catalog/`, writes one file per edition of `catalog_course` (`courses.csv` without `last_taught` and `sections`), `catalog_listing`, `catalog_designation`, `catalog_requisite` and `catalog_requisite_edge`. Each row starts with `edition_id` (`guide-catalog:ay:2025-26:1`) and `period_id` (`ay:2025-26`), as docs/DATA-HISTORY.md in madgrades.com defines them.

## DAPIR top 100

DAPIR's yearly "100 Largest Courses" workbooks have the same layers, an edition per workbook named like the catalog's (`2025-26.1.xlsx`).

**Raw.** `dapir-top100` writes `<edition>.csv`: every non-empty row of every sheet as printed, as `sheet`, `row` (its row number) and a column per letter (`A`, `B`, ...).

**Clean.** `clean`, given a raw directory with `dapir-top-100/`, writes `dapir-top-100/<edition>.csv`. Each workbook has three lists: fall, spring, and the two terms combined. Every row keeps that grain: `academic_year`, `scope` (`fall`, `spring` or `combined`), `term_code` (blank for combined), `rank`, `subject_code` (the registrar's numeric code, printed to 2018-19), `subject` as printed (a name to 2018-19, then the abbreviation, joined with `; ` for a cross-listed course), `course_number`, `title` and `enrollment`. Before 2012-13 there is no rank column, so rank is the row order. It fails when a list's title names a term outside its year, a year lacks a list or has two, or a list has fewer than 99 or more than 105 rows.

**Tables.** `normalize` writes `dapir_rank/<edition>.csv`: `edition_id`, `period_id` (`term:1262` for a single term's list, `ay:2025-26` for the combined one), `scope`, `rank`, `subject_code`, `subject`, `course_number`, `title` and `enrollment`.
