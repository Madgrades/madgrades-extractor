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
- Every row's `source` column points to its raw CSV line and PDF page. The line is the file line the row starts on, so it links straight to the row even after a cell that wraps onto a second line, such as a long course or instructor name.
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
- `designations.csv`: `code`, `category`, `value`, `designation_code` (`QR-A`, `COMM-B`, `H`, breadth letters such as `H|S` for a two-choice breadth, `FL-2`, `ETHNIC`, a level) and `section_specific`, true for designations whose text says they apply only to some sections, such as a hypothetical `Workplace - Workplace Experience in some sections`. No edition so far prints such a line, so the column is false throughout. Honors Optional is not section specific: the catalog prints no such limit on it. The 2026-27 Guide prints `Comm QR - Communication B` for what older editions print as `Gen Ed - Communication Part B`, and `Humanities or Social Science` for `Either Humanities or Social Science`; both wordings get the same code. `Core GenEd` lines, new in 2026-27, have no code (see [DECISIONS.md](DECISIONS.md)).
- `requisites.jsonl`: one object per course with requisites: `code`, `text`, `status`, `tree` (an AND/OR tree of courses, standing, consent, programs, placement, general education, credits, audience restrictions and unread text; a `credits` node counted across several subjects, "3 credits in HISTORY, GEOG or ENVIR ST", has the list as printed in `subject` and each in `subjects`, and a restriction such as "Not open to students declared in Art BS" is an `audience` node with its text as printed), `exclusions` (courses whose credit bars enrollment) and `edges` (each course the tree needs: `required`, `one_of` or `concurrent`).

  A course node can carry `min_grade` ("a grade of C or better in PSYCH 202", `C`) and `before_term` ("MATH 221 taken prior to Fall 2024", `Fall 2024`): the course counts only with that grade or only if taken before that term. The other parts carry stable ids, the same on every course that prints them: standing `ids` (`standing:graduate-professional`, whichever of "graduate/professional" or "grad/prof" was printed, as `levels` is), consent `id` (`consent:instructor`), placement `ids` (`placement:math-221`), general education `id` (`gened:qr-a`) and program `ids` (`program:data-science-bs`), one per name, taken from the name's longest spelling in the edition so an abbreviated name shares the full one's id. Entries are read in Unicode's NFKC form, so the "fi" and "fl" ligatures older editions print become plain letters.
- `requisites.csv`: the same requisites as rows, `tree` and `exclusions` as JSON: `code`, `text`, `status`, `tree`, `exclusions`.
- `requisite_edges.csv`: the same edges as rows: `code`, `required_code`, `kind`.

It fails when a field has the wrong shape (Last Taught that isn't a term, which is text from the next entry). `guide-catalog/coverage.md` lists, per edition, how many requisites were read, the commonest unread phrases, cross-listed copies that disagree (the fuller copy is kept), and subjects whose entry count moved more than 10% since the edition before.

**Tables.** `normalize`, given a clean directory with `guide-catalog/`, writes one file per edition of `catalog_course` (`courses.csv` without `last_taught` and `sections`), `catalog_listing`, `catalog_designation`, `catalog_requisite` and `catalog_requisite_edge`. Each row starts with `edition_id` (`guide-catalog:ay:2025-26:1`) and `period_id` (`ay:2025-26`), as docs/DATA-HISTORY.md in madgrades.com defines them.

## Programs

The undergraduate Guide (each catalog edition's `undergrad.pdf`) has the same layers and edition names as the catalog's courses.

**Raw.** `programs` reads each undergraduate PDF and writes only `<edition>/`, as printed:

- `toc.csv`: the table of contents lines, with their `page` and `indent` (points from the column's left edge). The contents are the first run of pages mostly of dotted leaders; the index at the back is not read.
- `headings.csv`: every heading line (text set at least a quarter larger than the page's body), with `line` (its number in the PDF's reading order), `page`, `column`, `size` (the type's points: a larger heading's section holds the smaller ones after it) and `text`.
- `prose.csv`: every line of prose in a section that also holds a requirement table, such as "Complete one course from:" above one, or in a part of such a section that has no table of its own, such as "ELECTIVES": `line`, `page`, `column`, `start` (whether it starts a paragraph), `name` and `text`. A small table that names each row on the left, such as "Professional Electives" beside what they are, has the name in `name` and the words beside it in `text`. A part under a heading of requirements is kept without any table too, and so are the footnotes under a "FOOTNOTES" heading.
- `table_lines.csv`: every line of every requirement table, a table starting at a `Code Title Credits` or `Code Title` header and running across columns and pages to its `Total Credits` line, the next heading, or a paragraph's line (text that runs on into the credits column at a word's spacing). Columns: `line`, `table` (numbered from 1 in the edition), `row` (the table's lines from 1), `page`, `column`, `indent` (points from the column's left edge), `bold`, `start` (whether the line starts a row rather than wrapping the one above), and the line's words in the cell under whose header each starts: `code`, `title` and `credits`.
- `marks.csv`: every footnote's number set small above a line: `line`, `page`, `column`, `start` (whether it is at the column's edge, where the footnote itself starts, and not after the words the footnote is about), `text`, which can hold several numbers, as in "1, 2", and `of`, the number of the line it marks. That's the line after it, or the one before when the number didn't fit after that line's words and is printed below them.

**Clean.** `clean`, given a raw directory with `guide-programs/`, reads only those files and writes `guide-programs/<edition>/`:

- `programs.csv`: every contents entry naming a major, certificate or minor (`Name, BS`, `Name, Certificate`, `Name, Minor`, with any words after the degree as `qualifier`, such as `(CALS)`), or a named option (`Parent: Option`, whose parent is the longest part before a colon naming a major listed before it, with the same degree when the entry prints one). Columns: `program` (numbered from 1), `name` as printed, `kind` (`major`, `certificate`, `minor` or `option`; a colon-named entry with its own degree and no such parent, like `Business: Accounting, BBA`, is a major), `degree` (letters only: `B.S.` is `BS`), `qualifier`, `parent` and `option`, an option's degree and qualifier being its parent's unless it prints its own, `page`, and `found`, whether a heading spelling its name was found on its page or the two after (its requirements are read only then).
- `requirement_groups.csv`: a program's tables run from its heading to the next contents entry's. Tables under headings that aren't the program's own requirements ("How to get in", honors, courses that count toward residence, advice, lists of what doesn't count) are left out. Tables of prerequisites for admission are kept when the Guide prints them under a heading of their own, as Pharmacology and Toxicology's are. Each label row (a code cell that isn't a course, such as "Complete one of the following:", joined with its wrapped lines) starts a group: `program`, `group`, `section` (the heading above the table, after the one it's under when the program prints it again under another: `AFRICA: Language Courses`; two of the same size that repeat the same headings, such as two alternative paths, aren't told apart), `label`, `rule`, `rule_count`, `credits_min`, `credits_max`, `page`, `column`.
  - A course set further left than the ones before it, or with credits of its own after courses that share their label's, is no longer the label's choice: it starts a group with an empty label.
  - A paragraph right above a table that asks for courses or credits ("Complete one course from:") is its first group's label. One above several headings with a table each ("Complete courses from two of these areas:") is a group with no items, followed by theirs.
  - A heading with no table beside others with one, such as "ELECTIVES" over "Additional POLI SCI courses to attain 30 credits in the major.", is a group with no items whose label is its whole text. One under an option's or area's heading has that heading in its `section`, as in `FOCUS AREAS WITHIN THE MAJOR: Applied Economics`. So is one with no table anywhere near it, when it's under a program's requirements and asks for courses or credits. A list keeps its bullets ("Complete: • 9 credits of Humanities breadth; and • ...") and a named row its name ("Professional Electives: Select 14 credits ..."). One whose paragraphs are each just a course is a group of those courses. It's left out when the text only advises, when it's longer than 300 characters and names no course or number of credits, and when it's about transfer, honors, admission or a college's requirements.
  - What a program asks of grades and residence ("RESIDENCE AND QUALITY OF WORK", or the School of Education's "GPA AND OTHER GRADUATION REQUIREMENTS") is a group with no items and no ranges. A footnote, a total or a named row in a section's words is a group of its own. So is a rule printed beside the tables, such as "No more than 6 credits of Directed Study may count", and a footnote, which starts with the rows its number is on: "MATH 221, MATH 222: A grade of C or higher is required". One whose number is on a sentence, or on words not kept here, has no such words, unless it needs them: "2.000 GPA in all major courses: This includes only courses in the tables above". One on rows under several headings is in the section around them all. A footnote that only recommends something, whose number isn't found or is on more than 24 rows, or that is longer than 1,500 characters isn't kept.
  - What a table's lists add up to is its last group, `Total Credits`, with no items, unless it's what the table's one list already says it takes.
  - A row like "Any DANCE course" among a group's courses is a group with no items of its own, and the courses after it stay in the group they are printed in.
  - A placement or exam score printed as the first of a label's choices is told in the label: "Complete one option: Placement into MATH 221". So are credits in a subject's courses: "Complete one of the following: 3 additional SPANISH credits numbered 300 or above".
  - `rule` is how much of the group the words ask for: `all` ("Complete the following:", "Required courses", or a group of a table whose credits, with what its other groups ask for, add up to its `Total Credits`, unless its words have a student choose or a row after it says "Or higher"), `courses` ("Complete two:", "Select one of the following courses:", "(complete one)") or `credits` ("Select 9 credits from the following:"), with the number of courses or the fewest credits in `rule_count`. Both are minimums: a label asking for "one course for at least 3 credits" is `courses` 1. A heading's "One course from each of the following areas:" gives each table under it `courses` 1, and its "Select one course from the following:" is about the table under it when that is all the heading holds. A name for a list right above a table ("United States or European History Courses", "Ethics, Computing & Society", "Sequence 1") is its label, and what the text before it asks is a group with no items. Neither counts beside another instruction, or when the text above says other courses can count. A rule is about its own group only: `all` under "Option 1" holds once a student picks that option.
  - `rule` and `rule_count` are empty when the words state none ("Capstone", "Option A:"), state several that differ, count something else ("one of the following sequences"), set only a maximum ("You may take only one"), let other courses count, or have a word that could change what the number counts ("unless", "typically"). A footnote is a group of its own and never one of the list's courses, so a list with a rule can have a substitute only its footnote names. Empty doesn't mean every course is required: show the label's words.
- `requirement_items.csv`: each course row of a group: `program`, `group`, `item`, `alternative` (a row starting "or" is the next alternative of the item above), `courses` (codes taken together, joined by ` & ` as rows starting "&" are; a code wrapped after a slash or hyphen is joined back, and a code printed with no space before its title, like `COMP SCI 538Introduction`, is split from it), `title`, `credits_min`, `credits_max`, `page`, `column`.
- `requirement_ranges.csv`: courses a group's label names by number, such as "A A E courses numbered 200 or above": `program`, `group`, `subject`, `from` and `to` (empty for "or above"). A label with an exception, such as "except GEOSCI 331", has none, since its numbers would let the excepted courses count.

**Tables.** `normalize` writes one file per edition of `program`, `program_requirement_group`, `program_requirement_item` and `program_requirement_range`, each row starting with the catalog edition's `edition_id` and `period_id`.

Given both `guide-programs/` and `cdr-major-codes/`, `normalize` also writes `program_cip/<edition>.csv`, linking majors to CIP codes by rules alone, and prints each edition's share of majors linked. Names compare case-folded, with `&` read as "and" and dashes and other punctuation as spaces; a major `Name, BS` links to the UW-Madison (`MSN`) majors named `Name` that grant a `BS` at the bachelors level when they share one CIP code; an option takes its parent major's link; each edition uses the CDR list of its academic year, or else the nearest year's. Columns: `edition_id`, `period_id`, `program`, `name`, `kind` (majors and options only), `degree`, `cdr_edition_id`, `cip_code`, `major_code`, `status` (`linked`, `inherited` or `unlinked`) and `reason`, why an unlinked row isn't.

## CDR major codes

The Universities of Wisconsin's Institutional List of CDR Major Codes has the same layers, an edition per list named like the catalog's (`2025-26.1.pdf`).

**Raw.** `cdr-major-codes` writes `<edition>.csv`: every row of the list as printed, read across the whole page: `page`, `unit` (`MSN` is UW-Madison), `cip_code` (six digits), `major_code`, `major_name`, `abbreviation`, and the degree letters under each level's header: `associate`, `bachelors`, `masters`, `education_specialist`, `doctorate_practice` (the clinical or professional doctorate), `doctorate` and `professional`.

**Clean.** `clean`, given a raw directory with `cdr-major-codes/`, writes `cdr-major-codes/<edition>.csv`: one row per major and degree: `academic_year`, `unit`, `cip_code` dotted (`05.0201`), `major_code`, `major_name`, `abbreviation`, `level` (one of the level columns), `degree` and `page`. It fails when a file isn't named for an edition or a CIP code isn't six digits.

**Tables.** `normalize` writes `cdr_major/<edition>.csv`: `edition_id` (`cdr-major-codes:ay:2025-26:1`), `period_id` (`ay:2025-26`) and the clean columns after `academic_year`.

## DAPIR top 100

DAPIR's yearly "100 Largest Courses" workbooks have the same layers, an edition per workbook named like the catalog's (`2025-26.1.xlsx`).

**Raw.** `dapir-top100` writes `<edition>.csv`: every non-empty row of every sheet as printed, as `sheet`, `row` (its row number) and a column per letter (`A`, `B`, ...).

**Clean.** `clean`, given a raw directory with `dapir-top-100/`, writes `dapir-top-100/<edition>.csv`. Each workbook has three lists: fall, spring, and the two terms combined. Every row keeps that grain: `academic_year`, `scope` (`fall`, `spring` or `combined`), `term_code` (blank for combined), `rank`, `subject_code` (the registrar's numeric code, printed to 2018-19), `subject` as printed (a name to 2018-19, then the abbreviation, joined with `; ` for a cross-listed course), `course_number`, `title` and `enrollment`. Before 2012-13 there is no rank column, so rank is the row order. It fails when a list's title names a term outside its year, a year lacks a list or has two, or a list has fewer than 99 or more than 105 rows.

**Tables.** `normalize` writes `dapir_rank/<edition>.csv`: `edition_id`, `period_id` (`term:1262` for a single term's list, `ay:2025-26` for the combined one), `scope`, `rank`, `subject_code`, `subject`, `course_number`, `title` and `enrollment`.
