title: The accurate voice model no longer loses parts of sentences
issue: 1293
---
Typegrain's more accurate model for Russian and English could leave out half a sentence, above all in a quiet room and after a pause. What tells it where speech begins got used to the silence of the room, and then missed the voice. Now it hears soft, distant and hesitating speech far better, and writes fewer words into plain noise.

Test:
- Use the more accurate model in a quiet room. Say a long sentence with pauses of one to three seconds in it: every part is written.
- Put the phone on the table and speak from a metre away.

Watch for:
- Words that nobody said, next to a fan, music or other people's talk.
