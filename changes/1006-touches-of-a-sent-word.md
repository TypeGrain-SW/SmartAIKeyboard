title: A pasted word gets no touches of a word typed there before
issue: 1006
---
After a message was sent, a word pasted at the start of the emptied field was weighed with where the finger
had hit the letters of the sent word. Such letters now have no touches.

Test:
- In a chat type "cat" and Space, send, paste "cart", type "s" and Space: "carts" stays.

Watch for:
- A word gone back into by Backspace that is corrected differently from one typed in one go.
