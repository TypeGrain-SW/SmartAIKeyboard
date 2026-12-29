title: A word inside an identifier is no longer split in two
issue: 986
---
A word glued to a user name, an identifier or a path ("user_воттак") no longer gets a space put into it on Space.
Its other corrections stay, and the same word typed alone is still split.

Test:
- Type "user_воттак" and Space: it stays as typed. Type "воттак" and Space: "вот так".
Watch for:
- A word glued to a period or a digit before it that should have been split.
