# Decisions

## Core GenEd designations get no code (2026-12)

The 2026-27 Guide adds a `Core GenEd` category with seven values: `Civics & Perspectives`, `Communication & Literacy`, `Humanities & Arts`, `Mathematics & Quantitative Reasoning`, `Natural Science & Wellness`, `Natural Science & Wellness + Lab` and `Social & Behavioral Science`. Their `designation_code` is left empty.

A code is added only when the Guide's own wording gives each value a clear, stable short code, as it does for `COMM-A`/`QR-B` (the A and B parts), Honors (`(H)`, `(!)`, `(%)`) and the breadth names. The Core GenEd key at the front of the 2026-27 spring courses PDF prints only the full names. The one abbreviation in it, "MQR" in the prose for Math & Quantitative Reasoning, covers one value of seven, and the key's own heading for it ("Math & Quantitative Reasoning") differs from the course lines ("Mathematics & Quantitative Reasoning"). Any other short code would be one we made up, and a made-up code becomes a filter value that downstream readers trust. Consumers can match on `category` and `value` until the Guide prints codes; when it does, add them here and in `Designations.code()`.
