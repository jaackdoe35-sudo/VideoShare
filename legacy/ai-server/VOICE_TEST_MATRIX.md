# Voice engine validation matrix

VideoShare Voice Studio is intentionally speaker-agnostic. A release is not considered validated after one person's voice works.

## Test set

Use consented reference samples representing:

- male and female speakers
- deep, medium and high pitch
- young and older speakers
- Nigerian/West African English, British English and American English
- fast and slow speaking rates
- quiet studio recordings and ordinary phone recordings
- different microphone qualities

## Same-text comparison

Run the same neutral sentence through every reference profile. Record:

1. intelligibility
2. naturalness
3. speaker similarity
4. pronunciation stability
5. unwanted artifacts
6. generation time

Keep the reference sample separate from the generated audio so the test is repeatable.

## Acceptance rule

Do not optimize the application around one voice. If an engine performs well on one speaker but fails on several other voices, treat that as an engine limitation rather than changing the Android UI to hide it.
