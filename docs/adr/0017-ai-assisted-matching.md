# 17. AI-assisted matching: suggestions only, measured, capped

- Status: accepted
- Date: 2026-12-10

## Context

The matching rules (ADR 10 and `domain/matching`) place most payments, but some references defeat any
fixed rule: nicknames ("shiku" for Wanjiku), misspellings ("Ackieng"), Swahili ("ada ya shule wycliffe"), a
sibling's name, or a guardian's name as the only clue. A language model reads these the way a bursar does.

It can also be wrong with confidence, it costs money per call, and it sends school data to a third party.

## Decision

- **Suggestions only.** The assistant never applies a payment. Its suggestions go to the review queue
  beside the rules', marked as the AI's, with a one-or-two-sentence explanation. Their confidence is capped
  at 0.95 so they never look certain. A bursar who accepts one is recorded as deciding `AI_ASSISTED`.
- **Only for what the rules could not place.** Payments that were not applied automatically and have no
  rules suggestion of 0.6 or more are sent, in the background, a few at a time.
- **Guardrails, in order:**
  - a kill switch: off by default, and off whenever no key is configured;
  - a monthly budget, enforced from the recorded token cost of every call. US$4 by default, kept below the
    Anthropic workspace's own US$5 limit, so Karo stops before Anthropic refuses;
  - an hourly rate limit;
  - one call per payment; a failed call can be retried after six hours;
  - an identical payment (same school, reference, payer phone and amount) reuses an earlier answer for free.
- **Data minimisation.** The model receives the payment's reference, narrative, payer name and amount, and
  the candidate students' admission numbers, names, classes, balances and guardians' names. It never
  receives phone numbers: only whether the payer's number belongs to a candidate's guardian, computed inside
  Karo. Candidates are referred to by codes (S1, S2...).
- **The model's answer is checked.** It comes back as structured output in a fixed shape, through the
  official Anthropic Java SDK. Every code must be a real candidate, no student may appear twice, and the
  shares must fit inside the payment. Anything else is discarded and recorded as invalid.
- **Model:** `claude-opus-5-5`, one configuration value (`KARO_AI_MODEL`):
  - effort is set to low explicitly, since this is a short judgement;
  - the stable instructions are a cached system prompt;
  - server-side refusal fallbacks are on, and the stop reason is checked before the answer is read.

  A cheaper model is a business decision about the budget; the evaluation below measures either.
- **Measured.** A labelled synthetic evaluation set (`services/ledger/src/test/resources/matching-eval`)
  holds messy references and the students they are really for. "Leave it to the bursar" is a valid label.
  - The rules are scored on it in every build. Nothing may be applied automatically to the wrong student.
  - The assistant is scored on it by hand or monthly in CI (`ai-evaluation.yml`), because each run costs
    money.
  - Results are in `docs/evaluation/`.

## Alternatives considered

- **Letting the model apply high-confidence matches.** Faster for bursars, but a confident wrong match moves
  a family's money onto someone else's account. The review step is cheap; the mistake is not.
- **Sending every unmatched payment.** Simpler, but it spends most of the budget on payments the rules
  already ranked well.
- **A forced tool call to get JSON back.** The current models reject forced tool choice. Structured outputs
  give the same guarantee directly.

## Consequences

- First measurement (10 December 2026, 36 cases): the assistant was right on 35 (97%) at about 0.9 US cents
  a suggestion. Its one miss was a guess on a three-letter name with nothing else to go on, which is why its
  answers stay suggestions.
- If the budget runs out mid-month, payments wait for the bursar as they would without the feature.
- The evaluation set must grow when a new kind of reference shows up in real use.
