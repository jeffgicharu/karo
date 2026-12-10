# AI assistant on the evaluation set

Run on 10 December 2026. Regenerate with `./gradlew :services:ledger:aiEval` (needs `KARO_ANTHROPIC_KEY`), or
run the "AI matching evaluation" workflow in GitHub Actions.

Model: claude-opus-5-5. 36 labelled cases. Right: 35 (97%). Named the wrong student: 1. Gave no answer where one was expected: 0. Cost of the run: US$0.3186.

A wrong guess is the costly error, since a bursar might accept it; no answer only leaves the payment in the queue. Suggestions are never applied without a person.

| Case | What it tests | Suggested | Confidence | Right |
|---|---|---|---|---|
| C01 | exact admission number | MA-2023-0142 | 0.95 | yes |
| C02 | admission number, odd spacing | MA-2023-0142 | 0.95 | yes |
| C03 | transposed digits, payer is the guardian | MA-2023-0142 | 0.90 | yes |
| C04 | last digits only | MA-2023-0412 | 0.88 | yes |
| C05 | guardian's phone, amount clears balance | MA-2023-0157 | 0.93 | yes |
| C06 | ambiguous first name, payer is guardian | MA-2023-0157 | 0.95 | yes |
| C07 | ambiguous first name, class decides | MA-2024-0215 | 0.85 | yes |
| C08 | siblings split by guardian phone | MA-2024-0032 + MA-2024-0031 | 0.85 | yes |
| C09 | both sibling names | MA-2024-0032 + MA-2024-0031 | 0.60 | yes |
| C10 | admission ending and first name | MA-2022-0219 | 0.95 | yes |
| C11 | bank narrative with full name | MA-2022-0219 | 0.90 | yes |
| C12 | nickname for Wanjiku, payer's surname | MA-2023-0412 | 0.93 | yes |
| C13 | misspelled name | MA-2023-0142 | 0.88 | yes |
| C14 | Swahili: school fees for Wycliffe | MA-2023-0161 | 0.90 | yes |
| C15 | no information | none | - | yes |
| C16 | no information, unknown payer | none | - | yes |
| C17 | name of nobody at the school | none | - | yes |
| C18 | siblings by first names | MA-2025-0019 + MA-2025-0020 | 0.95 | yes |
| C19 | siblings' surname from their guardian's phone; amount covers one child, so either: abstain | none | - | yes |
| C20 | narrative with guardian and child | MA-2024-0222 | 0.95 | yes |
| C21 | unique first name, amount clears balance | MA-2024-0222 | 0.90 | yes |
| C22 | ambiguous: a first name and a surname | none | - | yes |
| C23 | first name, payer is guardian | MA-2022-0301 | 0.95 | yes |
| C24 | short admission ending | MA-2022-0088 | 0.85 | yes |
| C25 | full name and class shorthand | MA-2023-0277 | 0.95 | yes |
| C26 | surname only, payer is guardian | MA-2023-0405 | 0.95 | yes |
| C27 | first name, part payment | MA-2024-0150 | 0.95 | yes |
| C28 | guardian phone in narrative | MA-2022-0190 | 0.60 | yes |
| C29 | full name | MA-2025-0071 | 0.93 | yes |
| C30 | full name and class | MA-2024-0092 | 0.95 | yes |
| C31 | admission number with extra words | MA-2024-0118 | 0.95 | yes |
| C32 | short first name, payer is guardian | MA-2025-0044 | 0.95 | yes |
| C33 | name in reverse order | MA-2023-0333 | 0.95 | yes |
| C34 | class written in words | MA-2025-0008 | 0.95 | yes |
| C35 | very short name, nothing else | MA-2022-0088 | 0.75 | no |
| C36 | first name, payer is guardian | MA-2024-0047 | 0.95 | yes |
