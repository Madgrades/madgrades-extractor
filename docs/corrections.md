# Corrections

The extractor ships its corrections in [`corrections.textproto`](../src/main/resources/madgrades/extractor/corrections.textproto), with [`corrections.proto`](../src/main/proto/madgrades/extractor/corrections.proto) as its schema. Each rule says where it applies, what it changes, and why. The why is one of two kinds:

- **A data error:** the report or the extraction got something wrong, such as a spreadsheet error printed in place of a GPA. These are suggested fixes, which `clean` applies unless run with `--no-corrections`.
- **A personal request:** someone asked for their name to be corrected, or to be removed. These always apply, to raw output too, however the tool is run. They match on instructor ID, never on a name, and cite only where the request was made.

`clean` warns about a data error rule that applies to the reports but changes nothing, and `--strict` makes that a failure. Without corrections, any value that can't be cleaned fails the run, with its source line.

To propose a correction, open an issue or a pull request that adds a rule.
