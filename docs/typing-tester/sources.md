# Sources of real conversation

For the typing tester (#1132, step 3): texts of living talk for tests, and counts of words for the dictionaries.
All terms were read on 2026-12-31, on the pages that are linked, not in articles about them. This is a reading by an engineer, not legal advice.

**Rules.** The repository and the app are public. So a source needs a licence that lets anybody use the text, also in a free or paid app.
A site that forbids collecting, or does not say, is not collected, and a block is not walked around. Texts stay on the PC under
`D:\Temp\talk1132\text\<lang>\`. The repository gets this table, the tool (`tools/talk/`) and no text.

**Verdicts.** *Tests and word counts*: taken. *Tests*: may be typed by the tester, not counted for the dictionaries. *Ask*: not taken before
somebody says yes (drafts below). *No*: not taken.

## Taken, or free to take

| Source | Languages | Kind of talk | Size | Age, gender, topic | Licence and terms | Verdict |
|---|---|---|---|---|---|---|
| Wikipedia talk pages, user talk, village pumps ([dumps](https://dumps.wikimedia.org/other/mediawiki_content_current/)) | all; he, ru, en taken | discussion of articles, help, quarrels, thanks | he 1.7 GB, ru 7.2 GB in 4 files, en 20 files; articles included | topic: the page; no age or gender | CC BY-SA 4.0 and GFDL ([dump licence](https://dumps.wikimedia.org/legal.html), [terms of use](https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use)). The dumps are published to be downloaded, commercial use included | **tests and word counts** |
| Stack Exchange, dump of April 2024 that the company put on the [Internet Archive](https://archive.org/details/stackexchange) | en (all sites), ru (`rus`, `ru.stackoverflow`), es, pt, ja; also sites in de, fr, it, uk about the language | comments: short, informal, to a person. The sites on parenting, relations, pets and travel are everyday talk | 27 to 156 MB for a site of everyday topics, `ru.stackoverflow` 1 GB | topic: site and question; no age or gender | CC BY-SA 2.5, 3.0 or 4.0 by date ([licence](https://stackoverflow.com/help/licensing)). The [terms](https://stackoverflow.com/legal/terms-of-service/public), section 6: the data dump is under CC BY-SA, other copying only for personal use | **tests and word counts**, this dump only |
| [WikiConv](https://convokit.cornell.edu/documentation/wikiconv.html) | en, de, ru, zh, el; no he | talk pages with every change, to 2018 | not measured | topic: the page | metadata CC0, comments CC BY-SA 3.0 ([record for German](https://figshare.com/articles/WikiConv_-_German/7376009), [for English](https://doi.org/10.6084/m9.figshare.7376003.v1)) | **tests and word counts**; not needed, the dumps are newer and have Hebrew |
| [OpenAssistant oasst2](https://huggingface.co/datasets/OpenAssistant/oasst2) | 35 by its card, he among them | volunteers write to an assistant and answer for it | 67 MB | none | Apache 2.0, on the dataset card | **tests**; not taken: people talk to a machine, and some answers may be a machine's |

### Stack Exchange: only the old dump

Since 2024 the company gives newer dumps only to a signed-in user who
[ticks a box](https://stackoverflow.com/help/data-dumps) that the file is not for training a language model. We train none, but the owner would
have to accept that by name, so the tool does not take them. The dump of April 2024 has no such condition.

### What CC BY-SA asks of us

- Tests: the text is not given to anybody, so nothing is owed.
- Word counts: name the source and the licence in the `NOTICE.txt` of the dictionary, as is done now for Wikipedia. Whether a list of counts is
  a derived work is open; our lists from Wikipedia already carry the credit, and these would be treated alike.

## Ask first

| Source | Languages | Kind of talk | Size | Age, gender, topic | What the terms say | Whom to ask |
|---|---|---|---|---|---|---|
| Reddit | all | everything | huge | topic: subreddit | [User agreement](https://redditinc.com/policies/user-agreement) (15 December 2026): no collecting of data by any means, "including to research, train, develop, maintain, or improve any products", without a signed agreement. [Data API terms](https://redditinc.com/policies/data-api-terms): content only to show it in an app, unchanged; the users own it; other uses need a separate agreement. Published copies (Pushshift and others) give no right the site did not give | Reddit; its terms speak of a separate agreement and of fees. **No** until then |
| LiveJournal | ru, en and others | diaries and comments | huge | not looked at | [Terms](https://www.livejournal.com/legal/tos-en.bml): no automatic scripts "to collect information from the Service" without the administration's special permit | the administration. **No** until then |
| Blog Authorship Corpus ([page](https://u.cs.biu.ac.il/~koppel/BlogCorpus.htm)) | en | blogs of 2004 | 19,320 writers, 140 million words | **age, gender, trade, star sign**: the best there is | "may be freely used for non-commercial research purposes". A keyboard given to the public is not clearly that | Prof. Moshe Koppel, Bar-Ilan University |
| [HeBERT emotion data](https://github.com/avichaychriqui/HeBERT) | he | comments under news of 3 sites, 2020 | 7 million words, 350,000 sentences by its description | topic: mostly Covid | the [Hebrew resource list](https://github.com/NNLP-IL/Hebrew-Resources) says MIT; its own page does not say that the writers or the news sites agreed | the authors, in their repository |
| [Taiga](https://tatianashavrina.github.io/taiga_site/), social media part | ru | social networks | part of 92 GB | some | the site says CC BY-SA 3.0, its [download page](https://tatianashavrina.github.io/taiga_site/downloads) "for personal and research purposes"; the posts are of people who were not asked | the maintainer, Tatiana Shavrina |
| [Corpus of Spoken Hebrew of HUJI](https://huji-corpus.com/) | he | telephone talk, written down | small | speakers are described | CC BY 4.0 by the Hebrew resource list; the site did not open from here, so its own terms are **not read** | Dr. Michal Marmorstein, Hebrew University |
| [Sahar support chats](https://github.com/BGU-AI-DataScience-Lab/Help-Seeking-Corpus) | he, ar | people in distress and volunteers | 300 conversations | **age and gender** | restricted, by request; very sensitive | nobody: better left alone, **no** |
| [Comments on Israeli politicians](https://zenodo.org/records/8017497) | he | Facebook | 2020 to 2021 | topic: politics | restricted access, for academic research | the authors by Zenodo; small hope |
| [HebrewSentiment](https://huggingface.co/datasets/omilab/hebrew_sentiment) | he | Facebook comments to the president | 12,804 comments | none | MIT on the collection, no word on the writers' rights | OMILab, in their repository |
| [WildChat](https://huggingface.co/datasets/allenai/WildChat-1M) | 68 | people write to a chat bot | 1 million conversations | not looked at | ODC-BY covers the database; much of the text is a machine's or pasted | not worth asking |

## No

| Source | Languages | Why |
|---|---|---|
| Habr, with its Q&A | ru | [Agreement](https://account.habr.com/ru/info/agreement): no copying and no commercial use of any part, content included, without permission |
| Pikabu | ru | [Terms](https://pikabu.ru/information/terms25621) and [rules](https://pikabu.ru/information/rules) give no licence to others, so the posts stay their writers'. The copies on Hugging Face name no licence |
| Tapuz | he | [Terms](https://www.tapuz.co.il/help/terms/) 6.2: personal and private use only |
| HWzone | he | [Terms](https://hwzone.co.il/community/terms/), 4: no copying of any part without written consent |
| FXP | he | the terms answer 403 to a program; [robots.txt](https://www.fxp.co.il/robots.txt) reserves the rights under the EU copyright directive. Not read further |
| Rotter, Stips | he | no terms could be read; without a licence the answer is no |
| jeuxvideo.com | fr | [Terms](https://www.jeuxvideo.com/cgu.htm): no reproduction without consent |
| Wykop | pl | [Terms](https://wykop.pl/regulamin): no licence for others found in them |
| gutefrage.net (de), Forocoches (es), Menéame (es), Tweakers (nl) | | the terms answer 403 to a program; not read, so no |

For the other big European languages the answer is the same as for Hebrew: the talk pages of their Wikipedia, with nothing to ask for.

## Hebrew

The [NNLP-IL list](https://github.com/NNLP-IL/Hebrew-Resources) of Hebrew collections was searched for talk, and the web beside it. The free ones found are
Knesset speeches with politicians' tweets, news, or speech recordings. Everyday talk by private people is there only in the collections under
*Ask first*. So Hebrew rests on the talk pages of the Hebrew Wikipedia: about 3 million words from the first 500 MB, and more in the rest. They are
living Hebrew with slips and slang, but the talk is mostly about articles.

## What the texts lack

- Age and gender: no free source has them. Only the Blog Authorship Corpus would give them, for English.
- Teenagers, family chat, voice-like short messages: not covered by any free source.
- Names: the tool takes out the names of the users of a page, not a name in another case or shortened, and no street addresses.

## Drafts of the questions

**Reddit.** "We make a free keyboard for Android, open source. To test its spelling correction and to count which words people use, we would like to
read public comments in several languages. We would keep no user names, publish no text, train no language model, and delete the text after counting.
Which agreement does this need, and what would it cost?"

**LiveJournal.** "По вашему соглашению для сбора информации скриптами нужно особое разрешение администрации. Мы делаем бесплатную клавиатуру для Android с открытым
кодом и хотим один раз собрать открытые комментарии, чтобы проверить исправление опечаток и посчитать слова. Имена не сохраняем, тексты не публикуем,
после подсчёта удаляем. Можно ли получить такое разрешение и на каких условиях?"

**Prof. Koppel (Blog Authorship Corpus).** "Your corpus is free for non-commercial research. We make a free open-source keyboard and would like to use
it to test typing correction for writers of different ages, and to publish word counts only, with credit. Is that within your terms? If the app is
sold one day, would it still be?"

**HeBERT authors.** "May the news comments you collected be used to test a free Hebrew keyboard and to count words, with credit and without
publishing the text? Did the news sites agree to such use?"

**Taiga.** "Is the social media part free for use outside research (word counts for a free keyboard, no text published), and under which licence?"

**HUJI corpus.** "We would like to use the transcripts, under CC BY 4.0, to test a free Hebrew keyboard. Is that licence right for the transcripts,
and where can they be downloaded as a file?"

## How the texts are made

`python -I tools/talk/talk.py fetch|wiki|stack` and `python -I tools/talk/unknown.py`; the options are in the files' heads. Used here:

| File | Part | SHA-256 of what was taken |
|---|---|---|
| hewiki 2026-12-01 `p2p2597793` | first 500 MB | `13191bc50ed3fbc44521ee1ac13af5d809b307f0643c9f412eef2c826f6d621f` |
| ruwiki 2026-12-01 `p4p2698458` | first 250 MB | `0a43a21c21615c758ea243f06378baa50d68a82ebbfbd2f99ea30aa9341dd7f2` |
| enwiki 2026-12-01 `p10p1102213` | first 150 MB | `e5547fc978f1f3b8c52feecb930d7a5b718f711fa2dd2bed3902eeadb87bb152` |
| Stack Exchange 2024-04: parenting, interpersonal, pets, travel, rus | whole | |

The start of a Wikipedia dump holds its oldest pages, so much of the talk is old.

## What was measured

Words the keyboard does not know, by its own lists. "Several" are the words that 5 or more writers use.

| | Messages | Writers | Words | Unknown | Of several writers |
|---|---|---|---|---|---|
| English | 160,826 | 26,375 | 6,339,153 | 1.06 % | 0.37 % (1,164 words) |
| Russian | 93,139 | 12,085 | 2,638,523 | 5.28 % | 1.64 % (2,698 words) |
| Hebrew | 81,826 | 8,660 | 2,974,705 | 3.95 % | 1.56 % (2,808 words) |

The most used unknown words lean to the place they come from: words of Wikipedia in all three, and grammar terms in Russian, where a third of the text is
about the Russian language. A word should enter a dictionary only after a person has looked at it.
