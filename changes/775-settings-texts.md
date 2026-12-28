title: Settings in Russian and Hebrew: model, download and install messages are translated
issue: 775
events: settings_models, settings_model, settings_downloads, settings_ai, settings_about
---
The model catalogue, its filters and sorting, download and import messages, the AI page's errors, the crash card, the install source, the wiki list and the names of languages now show in the phone's language; they used to stay English on a Russian or Hebrew phone.

Test:
- Set the phone to Russian, open On-device AI > Models: the sort, the filters, the sizes and the model marks are Russian.
- Start a download, stop the network, and look at the download's line and toast: Russian.
- Add a file that is not a model with Add your own: the message is Russian.
- Open On-device AI > Translation language packs and Dictionary & learning: each language is named in Russian, the pack's own name after it ("Немецкий · Deutsch").
- Open About and Help: the install source and the wiki pages' descriptions are Russian (the wiki itself is English, and the row says so).
- Do the same in Hebrew: the texts are Hebrew, and names like Obtainium or .gguf sit in the right place in the sentence. In a model's lines on the Models page, each number stays with its own word ("131K" with "הקשר", the downloads with "הורדות").

Watch for:
- A message that still shows English, or a number or name missing from a sentence.
- A Latin name in a Hebrew sentence in the wrong order.
