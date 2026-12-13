# Test-only languages of the typing simulator (#250)

Each folder is one language the simulator can type (`./gradlew :app:simulate -PsimLangs=uk,de,ar`).
They are test data, not shipped keyboards. Results for them are report-only.

| file | what | source and licence |
|---|---|---|
| `layout.xml` | the letter layout, in the app's layout format | written for this project (the usual phone layout of the language) |
| `sentences.txt` | 400 sentences to type | Tatoeba, CC BY 2.0 FR (below) |
| `sentence_ids.txt` | the Tatoeba ids of those sentences, in the same order | Tatoeba, CC BY 2.0 FR |
| `dict.txt` | `word<TAB>count`: the words of all other Tatoeba sentences of the language | counted from Tatoeba, CC BY 2.0 FR |
| `names.txt` (de, uk) | the words written with a capital away from a sentence's start (#370; German: its nouns), for the case check of `ProperNounsEvalTest` | counted from Tatoeba, CC BY 2.0 FR, by `tools/make_proper_nouns.py <lang> <export> dict.txt names.txt` |

## Tatoeba

Sentences and word counts come from Tatoeba (https://tatoeba.org/), licensed under
Creative Commons Attribution 2.0 France (CC BY 2.0 FR, https://creativecommons.org/licenses/by/2.0/fr/).
Each sentence can be found, with its author, at `https://tatoeba.org/sentences/show/<id>` for the ids in
`sentence_ids.txt`.

Downloaded 2026-12-11 from the per-language exports:

- uk: https://downloads.tatoeba.org/exports/per_language/ukr/ukr_sentences.tsv.bz2
- de: https://downloads.tatoeba.org/exports/per_language/deu/deu_sentences.tsv.bz2
- ar: https://downloads.tatoeba.org/exports/per_language/ara/ara_sentences.tsv.bz2

How the files were made (the downloads stay outside the repository):

- `sentences.txt`: every 50th sentence by id (id divisible by 50), with 4 to 14 words and only the
  language's letters and plain punctuation (no digits, no other scripts, no Arabic diacritics); the
  first 400 by id.
- `dict.txt`: all the other sentences (the held-out ones are not counted), split into words of the
  language's letters (with inner `'` or `-`), lower-cased; the 25,000 most frequent words seen at
  least twice (Arabic has fewer).
