title: Names like "Justin" are not split in two
issue: 1081
---
A name of the word list typed with a capital inside a sentence stays whole. Before, the next word could turn "Justin" into "Just in" and "Нина" into "Ни на".

Test:
- English: type "I know what Justin the" and a space: "Justin" stays.
- Russian: type "его Нина втором" and a space: "Нина" stays.
- A missed space is still found: type "такты думаешь" in Russian: "так ты думаешь".

Watch for:
- Two words without a space, the first with a capital, that are no longer split.