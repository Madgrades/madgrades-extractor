# Corrections

The extractor ships its corrections in [`corrections.textproto`](../src/main/resources/madgrades/extractor/corrections.textproto), with [`corrections.proto`](../src/main/proto/madgrades/extractor/corrections.proto) as its schema. Each rule says where it applies, what it changes, and why. The why is one of two kinds:

- **A data error:** the report or the extraction got something wrong, such as a spreadsheet error printed in place of a GPA. These are suggested fixes, which `clean` applies unless run with `--no-corrections`.
- **A personal request:** someone asked for their name to be corrected, or to be removed. These always apply, to raw output too, however the tool is run. They match on instructor ID, never on a name, and cite only where the request was made.

`clean` warns about a data error rule that applies to the reports but changes nothing, and `--strict` makes that a failure. Without corrections, any value that can't be cleaned fails the run, with its source line.

To propose a correction, open an issue or a pull request that adds a rule.

## Known source-report quirks

Some registrar source-PDF errors are preserved verbatim in raw and cleaned output rather than rewritten with per-row rules:

- **Fall 2002 (`1032`) `Ave GPA` calculation bug:** The registrar's Fall 2002 grade report weighted `D = 2.0` (the same as `C`) instead of `1.0` when computing `Ave GPA`. For example, on page 1 of the `1032` report, `Cooperatives` (`323 001`, 46 grades: `28.3% A, 13.0% AB, 28.3% B, 10.9% BC, 8.7% C, 10.9% D`) prints `Ave GPA = 3.098` (standard `D = 1.0` gives `2.989`; `D = 2.0` gives `3.098`), and `Production Economics` (`420 001`, 12 grades) prints `3.208` instead of `3.042`. Across all of term `1032`, over 1,018 non-LAW sections are inflated by 0.05 to 1.00 GPA points. Raw output keeps the printed GPA. `clean` leaves `ave_gpa` blank for every `1032` section with D grades (rule `1032-gpa-weights-d-as-c`), so compute their GPA from the grade counts. Term `1032` also has `#Num!` GPA cells, combined section numbers (such as `001 305`), and a duplicate `N` column header where other terms print `NW`.
