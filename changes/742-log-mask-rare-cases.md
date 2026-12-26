title: Debug mode's log hides the rare addresses it missed and no longer hides too much
issue: 742
events: key, word, learn_word
---
Debug mode's log now also hides an address that the keyboard did not type (a paste through the app's menu, autofill, a drop, the app's draft) when you type into it in an app that does not give the keyboard its whole text, and the domain after a fullwidth or small @ (＠, ﹫). An address whose part before the @ is only symbols ("_@site.com") counts as one. The words before a period that turns out to be part of an address are hidden in the learning events too. In an app that gives the keyboard no text at all, the last word of an address is hidden too, and the field's text in the log shows no part of it; the edit panel's arrows, Backspace and Paste, and a field that does not tell where its cursor is, hide what is typed into an address as the keys do. It also hides less: a mention ("@name", also "_@name_"), a link or "e.g." no longer hides what you type after it in such an app, a real address hides only what is typed into it or after Backspace, cursor keys or a tap, and once the keyboard reads the field without an address, nothing is hidden for it. In Chinese, Japanese or Thai text without spaces, the text after the address and before a comma, colon or bracket in front of it stays readable; a mark an address may hold ("!", "?", "'", "+" and the like, "anna!work@example.com") is no such break, so the address is hidden whole; the text glued to the address may be part of it, so it becomes stars with it, and so does the rest of the run after a domain written in such letters ("anna@例子.中国"). A part before the @ in quotes or brackets there, commas, dots or other marks in it included ("联系「张三」@example.com", "联系\"a,b\"@example.com"), a name with an apostrophe or a middle dot ("o'neil", "安娜·李"), such letters inside the domain ("shop商店.example.com") and a fullwidth dot in it are hidden whole. The field's text in the log becomes all stars only when it is a single word that may be left of an address; ordinary chat after the app's draft, or after a message with an address was sent, stays readable.

Test:
- Turn Debug mode on. In an app that does not give the keyboard its whole text (some web pages, a terminal), paste "anna@example.com" through the app's own menu and type "xy" right after it. In Share logs, the keys x and y are stars.
- In the same app, type "hi @bob see www.example.com ok fine ": the keys of "fine" are readable.
- Type "write anna@example.com hello there ": the keys of "there" are readable; press Backspace back into the address and type: those keys are stars.
- In the same app, type "mail anna@example.com hello ", open the edit panel, press its left arrow until the cursor is behind "com" and type "xy": the keys x and y are stars.
- Type "mail anna＠example.com " with a fullwidth @: "example" and "com" are stars in every event, also in learn_word after the third time.
- Paste "我的邮箱是：anna@example.com请联系我" and close the keyboard: in the text event only the address is stars. Without the colon, "我的邮箱是" is stars too; "请联系我" stays readable.
- Paste "联系「张三」@example.com" and close the keyboard: "张三" and the domain are stars in the text event.
- Paste "邮箱：anna!work@example.com" and close the keyboard: "anna!work" and the domain are stars, "邮箱：" stays readable.
- In an app that does not give the keyboard its whole text, with a draft in the field, type "how are you " and close the keyboard: the text event shows the words.

Watch for:
- Letters typed into an address readable in the key events, in any app.
- A chat with mentions, links or abbreviations turning to stars after them.
- Typing slower with Debug mode on than off in such an app.
