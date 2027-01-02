#!/usr/bin/env python3
"""
Builds the language pack of one language from downloaded sources (#989, part of #476).

    python -I tools/langpacks/make_pack.py --lang es --downloads <folder> --work <folder> --out <folder>

The downloads folder, as the files are named at their source (README.md says where they are from):
  eswiki-<date>-pages-articles-multistream*.bz2   the dump, or some of its numbered parts
  spa_sentences.tsv.bz2                           Tatoeba, also of the languages of --others
  rude/<list>_es.txt                              lists of rude words (RUDE_LISTS), one entry a line

Written: lang-es-<version>.zip, checked as the catalogue tool checks it. In the work folder: the sentences read from the
sources (kept for the next run while neither the source nor the reader changes), and for a person to read what the pack
holds and dropped.tsv. The same downloads give the same bytes. No output of this tool belongs into the repository.
"""
import argparse
import collections
import concurrent.futures
import contextlib
import glob
import hashlib
import itertools
import json
import os
import re
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.join(HERE, '..', 'packs')]
import catalog  # noqa: E402
import layouts  # noqa: E402
import make_words  # noqa: E402
import pack_pairs  # noqa: E402
import pack_words  # noqa: E402
import read_text  # noqa: E402

OTHERS = ['en', 'fr', 'it', 'es', 'de', 'pt-BR', 'ru']  # whose words are looked for among the language's own
# A language whose neighbour is often quoted in its Wikipedia has the words of that one looked for, too.
NEIGHBOURS = {'be': ['uk'], 'da': ['sv', 'nb'], 'et': ['fi'], 'fi': ['sv'], 'mk': ['bg', 'sr'], 'nb': ['sv', 'da'], 'sk': ['cs'], 'sl': ['hr']}
# Many write these on a plain keyboard or without a look at their letters, though those have keys: "cok" for "çok".
PLAIN_TYPED = {'az', 'sq', 'tr'}
LICENSE = 'CC-BY-SA-4.0'
LEAST = 3  # a word of Wikipedia seen less often is not looked at
RUDE_LISTS = {
    'ldnoobw': ('List of Dirty, Naughty, Obscene, and Otherwise Bad Words', 'Shutterstock, Inc. and contributors', 'CC-BY-4.0',
                'https://github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words'),
    'censor-text': ('censor-text profanity list', 'the contributors of censor-text', 'Unlicense',
                    'https://github.com/censor-text/profanity-list'),
    'ldnoobw-v2': ('LDNOOBW V2', 'the contributors of LDNOOBW V2', 'CC0-1.0',
                   'https://github.com/LDNOOBWV2/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words_V2'),
}
SPARE_LIST = 'ldnoobw-v2'  # partly translated by a machine: only for a language the others lack
# Its Bulgarian file lost letters: old ones stand for those of today, "ѣ" for two. The reading that is a word of the pack counts.
DAMAGED = {'bg': {'ѣ': 'ту', 'ѡ': 'с', 'ѧ': 'ц', 'ѯ': 'я', 'ѫ': 'ъ', 'ѥ': 'ф', 'ѩ': 'ш'},
           # The Azerbaijani one is in English letters: "sh" is "ş" (TRANSCRIBED), "e" is "e" or "ə".
           'az': {'e': 'eə', 'i': 'iı', 'o': 'oö', 'u': 'uü', 'y': 'yı'}}
TRANSCRIBED = {'az': (('gh', 'ğ'), ('sh', 'ş'), ('ch', 'ç'), ('kh', 'x'))}
LIST_OF = {'bs': 'hr'}  # Bosnian has no list: it takes the Croatian one, with its endings and its ordinary words
NOT_RUDE = os.path.join(HERE, 'not_rude.tsv')
# Common ones the open lists lack, found in the packs (#1012); their forms are made as for the others.
RUDE_MORE = {
    'bg': {'хуй'}, 'ca': {'merda', 'polla', 'puta', 'puto'}, 'et': {'hoor'}, 'eu': {'puta', 'zakil'},
    'es': {'joda', 'jodan', 'jodas', 'jode', 'joder', 'jodida', 'jodidamente', 'jodido', 'jodidos', 'jodiendo', 'polla', 'pollas'},
    'fi': {'huora', 'huoraamme'}, 'gl': {'carallo', 'cona', 'merda', 'puta', 'puto'}, 'hr': {'jebi', 'jebote', 'kurac', 'kurca', 'kurcu'},
    'hu': {'buzi', 'buzik'}, 'lv': {'sūds'}, 'mk': {'кур'}, 'nb': {'hore', 'horer', 'horen'}, 'sr': {'јебем', 'јеби', 'јеботе', 'педер'},
    'sv': {'hora', 'horan', 'jävla', 'jävligt', 'skit', 'skiten', 'skitsnack', 'skitstövel'}, 'uk': {'курва', 'курво', 'лайно', 'хуйня'},
}
ASSETS = os.path.normpath(os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'assets'))
BUNDLED = os.path.join(ASSETS, 'langpacks')
# The lists the app has for its own languages (AssetSource.path), by their names in a pack (LanguageManifest.fileOf).
APP_FILES = {'misspell.tsv': 'misspell/%s.txt', 'misspell_endings.tsv': 'misspell/%s.endings', 'spelling.tsv': 'spelling/%s.txt',
             'abbrev.tsv': 'abbrev/%s.txt', 'names.tsv': 'names/%s.txt', 'phrases.tsv': 'phrases/%s.txt', 'emoji.tsv': 'emoji/%s.txt',
             'rules.txt': 'rules/%s.txt', 'rude.txt': 'rude/%s.txt'}
# Rules of a language the app does not have yet. The two forms of the Greek s are one letter: "λογοσ" is "λόγος". German
# (#1033): nouns have capitals, two nouns make a new one, "maedchen" is "Mädchen", and "weiss" gets "weiß" as an offer only.
RULES = {
    'el': {'finalForms': {'ς': 'σ'}},
    'de': {'nounCapitals': True, 'compoundJoints': ['s', 'n', 'en', 'es'], 'digraphs': {'ae': 'ä', 'oe': 'ö', 'ue': 'ü', 'ss': 'ß'},
           'offeredLetters': 'ß'},
}
# Compounds without capitals (#1087): what may stand between two words of one, besides nothing.
RULES.update({lang: {'compoundJoints': joints} for lang, joints in (
    ('da', ['s', 'e']), ('nb', ['s', 'e']), ('sv', ['s']), ('nl', ['s', 'en', 'e']), ('fi', ['n']), ('hu', []), ('et', []), ('is', []))})
# "ի՞նչ" (what?) has its question mark inside, and is one word, left as typed. The stress and the exclamation stand there, too.
RULES['hy'] = {'wordMarks': '՛՜՞'}
RULES['fa'] = {'wordMarks': '\u200c', 'letterMarks': '\u200c'}  # #1291: the half-space stands inside a word
RULES['ca'] = {'wordMarks': '·', 'letterMarks': '·'}  # #994: "col·legi" is one word
for lang in ('ca', 'fr', 'it'):
    RULES.setdefault(lang, {})['elidedParts'] = pack_words.ELIDED[lang]  # #1051: what stands behind one is corrected
PARTS_WITH_PAIRS = {'ca'}  # languages whose elided parts have the pairs of pack_pairs.before_parts
PLAIN_COST = 0.3  # of a letter behind a long press typed as its plain key, as Russian "ь" for "ъ" (assets/spelling/ru.txt)
# Endings that make another form of a rude word: (cut off, put on). Only forms among the pack's words are taken.
RUDE_ENDINGS = {
    # Not "a" to "o": that makes a harmless word of one that is rude in the other gender only.
    'es': [('', 's'), ('', 'es'), ('n', 'na'), ('n', 'nas'), ('r', 'ra'), ('r', 'ras'), ('o', 'a'), ('o', 'os'), ('o', 'as'), ('a', 'as')],
    'de': [('', 'e'), ('', 'n'), ('', 'en'), ('', 'er'), ('', 's'), ('', 'es'), ('', 'em'), ('e', 'en'), ('en', 'e'), ('en', 't'),
           ('en', 'st')],
    'uk': [('', 'а'), ('', 'у'), ('', 'и'), ('', 'і'), ('', 'ом'), ('', 'ів'), ('', 'ами'), ('', 'ам'), ('', 'ах'), ('а', 'и'), ('а', 'у'),
           ('а', 'і'), ('а', 'ою'), ('а', ''), ('а', 'ам'), ('а', 'ами'), ('а', 'ах'), ('ий', 'а'), ('ий', 'е'), ('ий', 'і'), ('ий', 'ого'),
           ('ий', 'ому'), ('ий', 'им'), ('ий', 'их'), ('ий', 'ими'), ('ий', 'у'), ('ти', 'в'), ('ти', 'ла'), ('ти', 'ли'),
           ('ь', 'і'), ('ь', 'ю'), ('ь', 'ей'), ('ь', 'ям'), ('ь', 'ями'), ('ь', 'ях'), ('о', 'а'), ('о', 'у'), ('о', 'ом'),
           ('й', 'я'), ('й', 'ю'), ('й', 'ї'), ('й', 'єм'), ('й', 'їв'), ('й', 'ями'), ('й', 'ям'), ('й', 'ях')],
    'fr': [('', 's'), ('', 'e'), ('', 'es'), ('er', 'e'), ('er', 'es'), ('er', 'é'), ('er', 'és'), ('er', 'ée'), ('er', 'ées'),
           ('er', 'ent'),
           ('er', 'ez'), ('er', 'ait'), ('er', 'ant'), ('é', 'er'), ('eur', 'euse'), ('eux', 'euse'), ('eux', 'euses')],
    # No "-are" to "-o" or "-a", and no "-o" to "-a": "scopo" is a purpose, "cessa" is "stops".
    'it': [('o', 'i'), ('a', 'e'), ('e', 'i'), ('ca', 'che'), ('ga', 'ghe'), ('co', 'chi'), ('io', 'i'), ('are', 'ato'), ('are', 'ata'),
           ('are', 'ati'), ('are', 'ate'), ('are', 'ano'), ('are', 'ando'), ('ere', 'e'), ('ere', 'ono'), ('ere', 'uto'), ('ere', 'uta'),
           ('ere', 'uti'), ('ere', 'endo'), ('arsi', 'are'), ('arsi', 'ato'), ('arsi', 'ata'), ('arsi', 'ati'), ('arsi', 'ate')],
    'pt': [('', 's'), ('ao', 'ão'), ('ao', 'ões'), ('ão', 'ões'), ('oes', 'ões'), ('oes', 'ão'), ('ar', 'a'), ('ar', 'am'),
           ('ar', 'ou'), ('ar', 'ado'),
           ('ar', 'ada'), ('ar', 'ando'), ('er', 'e'), ('er', 'em'), ('er', 'eu'), ('er', 'ido'), ('er', 'ida'), ('er', 'idos'),
           ('er', 'endo'), ('ro', 'ros')],
    'pl': [('', 'a'), ('', 'u'), ('', 'y'), ('', 'i'), ('', 'e'), ('', 'em'), ('', 'om'), ('', 'owi'), ('', 'ów'), ('', 'ami'), ('', 'ach'),
           ('a', 'y'), ('a', 'i'), ('a', 'ę'), ('a', 'ą'), ('a', 'o'), ('a', 'ie'), ('a', ''), ('a', 'ami'), ('a', 'ach'), ('a', 'om'),
           ('ek', 'ka'), ('ek', 'ki'), ('ek', 'kiem'), ('ek', 'kowi'), ('ek', 'ków'), ('ka', 'ek'), ('ka', 'ce'), ('o', 'a'), ('o', 'em'),
           ('y', 'a'), ('y', 'ą'), ('y', 'e'), ('y', 'ego'), ('y', 'emu'), ('y', 'ej'), ('y', 'ych'), ('y', 'ym'), ('y', 'ymi'),
           ('ić', 'i'), ('ić', 'ił'), ('ić', 'iła'), ('ić', 'ili'), ('ić', 'ę'), ('ić', 'isz'), ('ić', 'ą'), ('yć', 'y'), ('yć', 'ył'),
           ('yć', 'yła'), ('yć', 'ę'), ('yć', 'ą'), ('ać', 'a'), ('ać', 'ał'), ('ać', 'ała'), ('ać', 'ali'), ('ać', 'am'), ('ać', 'ają'),
           ('ać', 'ie'), ('ać', 'ią'), ('ać', 'ię'), ('ąć', 'ął'), ('ąć', 'ęła')],
    'nl': [('', 'en'), ('', 's'), ('', 'je'), ('', 'jes'), ('', 'e'), ('', 'ig'), ('', 'ige'), ('en', ''), ('en', 't'), ('en', 'te'),
           ('en', 'ten'), ('en', 'de'), ('en', 'den'), ('en', 'end'), ('en', 'ende'), ('kken', 'k'), ('kken', 'kt'), ('ffen', 'f'),
           ('ffen', 'ft'), ('ppen', 'pt'), ('t', 'tten'), ('l', 'llen'), ('k', 'kken'), ('f', 'ven')],
    'ro': [('', 'ul'), ('', 'ului'), ('', 'ule'), ('', 'i'), ('', 'ii'), ('', 'ilor'), ('', 'a'), ('', 'ă'), ('', 'e'), ('', 'uri'),
           ('ă', 'a'), ('ă', 'e'), ('ă', 'ei'), ('ă', 'ele'), ('ă', 'elor'), ('ă', 'i'), ('at', 'ată'), ('at', 'ați'), ('at', 'ate'),
           ('at', 'atul'), ('ar', 'ară'), ('ar', 'arul'), ('ar', 'ari'), ('ar', 'arii')],
    'cs': [('', 'a'), ('', 'u'), ('', 'y'), ('', 'i'), ('', 'e'), ('', 'em'), ('', 'ů'), ('', 'ům'), ('', 'ech'), ('', 'ové'), ('a', 'y'),
           ('a', 'u'), ('a', 'ou'), ('a', 'o'), ('a', 'ě'), ('a', ''), ('a', 'ám'), ('a', 'ami'), ('a', 'ách'), ('ka', 'ce'), ('ka', 'ek'),
           ('o', 'a'), ('o', 'u'), ('o', 'em'), ('ec', 'ce'), ('ec', 'ci'), ('ec', 'cem'), ('ec', 'ců'), ('ek', 'ku'), ('ek', 'ky'),
           ('at', 'á'), ('at', 'ám'), ('at', 'áš'), ('at', 'ají'), ('at', 'al'), ('at', 'ala'), ('at', 'ali'), ('at', 'aný'),
           ('it', 'í'), ('it', 'ím'), ('it', 'il'), ('it', 'ila'), ('it', 'ili'), ('it', 'ený'), ('ý', 'á'), ('ý', 'é'), ('ý', 'ého')],
    'sv': [('', 'en'), ('', 'ar'), ('', 'arna'), ('', 'er'), ('', 's'), ('', 'et'), ('', 'n'), ('a', 'an'), ('a', 'or'), ('a', 'orna'),
           ('a', 'ade'), ('a', 'ar'), ('a', 'at'), ('a', 'ad'), ('er', 'rar'), ('er', 'ern'), ('ger', 'gern'), ('ger', 'grar'),
           ('e', 'ar')],
    # Not a lone "-t" or "-k" behind every vowel only: Hungarian puts more than one ending on a word, these are the first.
    'hu': [('', 't'), ('', 'k'), ('', 'ok'), ('', 'ot'), ('', 'ek'), ('', 'et'), ('', 'ök'), ('', 'öt'), ('', 'a'), ('', 'e'), ('', 'ja'),
           ('', 'je'), ('', 'om'), ('', 'em'), ('', 'od'), ('', 'ed'), ('', 'ba'), ('', 'be'), ('', 'ban'), ('', 'ben'), ('', 'nak'),
           ('', 'nek'), ('', 'ra'), ('', 're'), ('', 'ról'), ('', 'ről'), ('', 'tól'), ('', 'től'), ('', 'os'), ('', 'es'), ('', 'ik'),
           ('', 'ni'), ('', 'ott'), ('', 'ett'), ('a', 'ák'), ('a', 'át'), ('a', 'ája'), ('a', 'ám'), ('a', 'ád'), ('a', 'ának'),
           ('a', 'ában'), ('a', 'ába'), ('a', 'ával'), ('a', 'ás'), ('a', 'ára'), ('ik', 'ni'), ('ik', 'ott'), ('ik', 'ol'), ('ik', 'nak')],
    'el': [('α', 'ες'), ('α', 'ας'), ('α', 'ων'), ('ας', 'α'), ('ας', 'ες'), ('ης', 'η'), ('ης', 'ες'), ('ης', 'ηδες'), ('ος', 'ου'),
           ('ος', 'ο'), ('ος', 'οι'), ('ος', 'ους'), ('ος', 'ε'), ('ος', 'η'), ('ος', 'ης'), ('ος', 'α'), ('ο', 'α'), ('ο', 'ου'),
           ('ό', 'ά'), ('ό', 'ού'), ('ό', 'ών'), ('ί', 'ιά'), ('ί', 'ιού'), ('ί', 'ιών'), ('ή', 'ές'), ('ή', 'ής'), ('ώ', 'άς'),
           ('ώ', 'άει'),
           ('ώ', 'άμε'), ('ώ', 'άνε'), ('ώ', 'ήσω'), ('ώ', 'ήσει'), ('ώ', 'ήσε')],
    'da': [('', 'en'), ('', 'et'), ('', 'e'), ('', 'er'), ('', 's'), ('', 'ene'), ('', 'erne'), ('', 'n'), ('', 'r'), ('', 'rne'),
           ('ik', 'ikke'), ('ik', 'ikken'), ('ik', 'ikkene')],
    'nb': [('', 'en'), ('', 'et'), ('', 'e'), ('', 'er'), ('', 's'), ('', 'ene'), ('', 'n'), ('', 'r'), ('', 'ne'), ('a', 'e'), ('a', 'en'),
           ('e', 'a'), ('ig', 'ige'), ('a', 'et')],
    'fi': [('', x) for x in 'n a ä ssa ssä sta stä lla llä lta ltä lle t ja jä ksi an än en in un yn ni si kin'.split()]
          + [('nen', x) for x in 'sen sta stä set sia siä siksi sena senä'.split()] + [('a', 'oja'), ('a', 'at'), ('ä', 'iä'), ('ta', 'n'),
           ('ta', 't'), ('ta', 'i'), ('ta', 'taa'), ('tu', 'dun'), ('ttu', 'tun'), ('ttu', 'tuja'), ('ttu', 'tut'), ('pä', 'vän'),
           ('ää', 'ään')],
    'bg': [('', 'та'), ('а', 'ата'), ('а', 'и'), ('а', 'ите'), ('о', 'а'), ('о', 'ото'), ('о', 'ата'), ('', 'ът'), ('', 'а'), ('', 'и'),
           ('', 'ите'), ('', 'ове'), ('е', 'ето'), ('е', 'ета'), ('к', 'ци'), ('к', 'ците'), ('я', 'и')],
    'hr': [('a', 'e'), ('a', 'i'), ('a', 'u'), ('a', 'om'), ('a', 'o'), ('a', 'ama'), ('', 'a'), ('', 'u'), ('', 'i'), ('', 'om'),
           ('', 'ovi'), ('', 'e'), ('', 'ama'),
           ('o', 'a'), ('o', 'u'), ('o', 'ima'), ('ac', 'ca'), ('ac', 'ci'), ('ak', 'ci'), ('ak', 'ka'), ('ati', 'ao'), ('ati', 'ala'),
           ('ati', 'ali'),
           ('ati', 'am'), ('ati', 'aš'), ('ati', 'an'), ('ati', 'ana'), ('ati', 'ano'), ('ati', 'e'), ('ati', 'u'), ('en', 'ena'),
           ('en', 'eni'), ('en', 'eno')],
    'sr': [('а', 'е'), ('а', 'и'), ('а', 'у'), ('а', 'ом'), ('а', 'о'), ('а', 'ама'), ('', 'а'), ('', 'у'), ('', 'и'), ('', 'ом'),
           ('', 'ови'), ('', 'е'), ('', 'ама'),
           ('о', 'а'), ('о', 'у'), ('о', 'има'), ('ац', 'ца'), ('ац', 'ци'), ('ак', 'ци'), ('ак', 'ка'), ('ати', 'ао'), ('ати', 'ала'),
           ('ати', 'али'),
           ('ати', 'ам'), ('ати', 'аш'), ('ати', 'ан'), ('ати', 'ана'), ('ати', 'ано'), ('ати', 'е'), ('ати', 'у'), ('ен', 'ена'),
           ('ен', 'ени'), ('ен', 'ено')],
    # Not "o" to "a", as in Italian: "polla" and "pollo" are two things.
    'ca': [('', 's'), ('', 'os'), ('', 'es'), ('a', 'es'), ('ca', 'ques'), ('ga', 'gues'), ('ó', 'ons'), ('ó', 'ona'), ('ó', 'ones'),
           ('ar', 'a'), ('ar', 'o'), ('ar', 'en'), ('ar', 'at'), ('ar', 'ada'), ('ar', 'ant'), ('ar', 'ava'), ('t', 'da'), ('t', 'des')],
    'be': [('', 'а'), ('', 'у'), ('', 'ы'), ('', 'і'), ('', 'ом'), ('', 'аў'), ('', 'оў'), ('', 'амі'), ('', 'ам'), ('', 'ах'), ('а', 'ы'),
           ('а', 'у'), ('а', 'і'), ('а', 'ай'), ('а', ''), ('а', 'ам'), ('а', 'амі'), ('а', 'ах'), ('ы', 'ая'), ('ы', 'ае'), ('ы', 'ыя'),
           ('ы', 'ага'), ('ы', 'аму'), ('ы', 'ым'), ('ы', 'ых'), ('ы', 'ымі'), ('ы', 'ую'), ('ць', 'ў'), ('ць', 'ла'), ('ць', 'лі'),
           ('ь', 'і'), ('ь', 'ю'), ('ь', 'яў'), ('ь', 'ям'), ('ь', 'ямі'), ('ь', 'ях')],
    'sl': [('a', 'e'), ('a', 'i'), ('a', 'o'), ('a', 'ah'), ('a', 'am'), ('a', 'ami'), ('a', ''), ('', 'a'), ('', 'u'), ('', 'i'), ('', 'e'),
           ('', 'om'), ('', 'ov'), ('', 'ih'), ('ec', 'ca'), ('ec', 'ci'), ('ec', 'cem'), ('ec', 'cev'), ('ati', 'am'), ('ati', 'a'),
           ('ati', 'al'), ('ati', 'ala'), ('ati', 'ali'), ('iti', 'im'), ('iti', 'i'), ('iti', 'il'), ('iti', 'ila'), ('iti', 'ili')],
    'lt': [('as', x) for x in 'o ui ą e ai ų ams us ais uose'.split()] + [('is', x) for x in 'io iui į iai ių ius iais'.split()]
          + [('a', x) for x in 'os ą ai oje ų oms as'.split()] + [('ė', x) for x in 'ės ę ei ių es ėms ėje'.split()]
          + [('ti', x) for x in 'a o ta tas ti'.split()],
    'lv': [('s', x) for x in 'a am u i iem us os ā'.split()] + [('a', x) for x in 'as ai u ā ām ās'.split()]
          + [('e', x) for x in 'es ei i ē ēm ēs u'.split()] + [('t', x) for x in 'ts ta ti ja'.split()],
    'et': [('', x) for x in 'i d t s st sse l le lt ks ga de te id a e u ni ta'.split()] + [('ma', x) for x in 'da b n nud s takse tud'.split()],
    'az': [('', x) for x in 'ı i u ü a ə da də dan dən ın in un ün lar lər ları ləri ım im um üm sı si su sü'.split()]
          + [('mək', x) for x in 'ir irəm irlər di dim ib im iş işmək əcək əcəm'.split()],
    'eu': [('a', x) for x in ('', 'k', 'ak', 'aren', 'ari', 'en', 'ek')] + [('', x) for x in ('a', 'ak', 'k', 'aren', 'en', 'ek')],
    'gl': [('', 's'), ('er', 'e'), ('er', 'en'), ('er', 'eu'), ('er', 'ido'), ('er', 'ida'), ('er', 'idos'), ('er', 'endo'), ('er', 'eron')],
    'hy': [('', x) for x in 'ը ի ին ն ներ ները ների ներին ով ից'.split()],
    'is': [('ur', x) for x in ' i s inn inum ar a um'.split(' ')] + [('a', x) for x in 'an u ur um una unnar unni'.split()] + [('ss', 'ss' + x) for x in 'i a ar um inum ins'.split()]
          + [('t', 't' + x) for x in 'i s inu ið'.split()],
    'cy': [('', x) for x in 's io od iau iaid'.split()],
    'sq': [('ë', x) for x in ('a', 'ën', 'ës', 'at', 'ave')] + [('a', x) for x in ('ën', 'ës', 'at', 'ave')] + [('', x) for x in ('i', 'in', 'it')],
    # Behind "k", "t" or a vowel; the list has most forms itself. "sikke" (a coin) and "siklet" (a weight) are no such forms.
    'tr': [('', x) for x in 'ı i u ü a e ya ye yı yi yu yü da de ta te dan den tan ten ın in un ün nın nin nun nün lar ler ları leri ların lerin '
                            'lara lere ım im um üm ımı imi umu ümü ıma ime uma üme sı si su sü sını sini sunu sünü ına ine una üne ını ini '
                            'unu ünü'.split()]
          + [('mek', x) for x in 'er erim ersin iyor iyorum iyorlar ti tim tin tiler tiğim tiğimin miş ecek eceğim eyim ik ikler iş işme işmek '
                                 'işiyor işti ilmek ildi ilmiş tir tirme tirin'.split()]
          + [('mak', x) for x in 'ar arım ıyor ıyorum tı tım tın mış acak acağım ayım'.split()],
    'mk': [('', 'от'), ('', 'и'), ('', 'ите'), ('', 'ови'), ('', 'овите'), ('', 'а'), ('а', 'ата'), ('а', 'и'), ('а', 'ите'), ('о', 'а'),
           ('о', 'ото'), ('о', 'ата'), ('е', 'ето'), ('е', 'иња'), ('к', 'ци'), ('к', 'ците'), ('а', 'ам'), ('а', 'аш'), ('а', 'аат')],
}
RUDE_ENDINGS['sk'] = RUDE_ENDINGS['cs'] + [('ať', 'á'), ('ať', 'al'), ('ať', 'ala'), ('ať', 'ali'), ('a', 'ách'), ('', 'ov'), ('', 'och'), ('ec', 'cov'), ('o', 'á')]


class Missing(Exception):
    """A download the pack needs is not there."""


def tatoeba_file(downloads, lang):
    names = [os.path.join(downloads, code + '_sentences.tsv.bz2') for code in make_words.known(make_words.table_row(lang), 'iso639_3')]
    for path in names:
        if os.path.isfile(path):
            return path
    raise Missing('%s: none of %s' % (lang, ', '.join(names) or 'its Tatoeba codes is known'))


def wiki_dumps(downloads, lang):
    wiki = re.search(r'dumps\.wikimedia\.org/(\w+)/', make_words.table_row(lang)['source_url'])
    if not wiki:
        raise Missing('%s has no Wikipedia in sources.tsv' % lang)
    pattern = os.path.join(downloads, wiki.group(1) + '-*-pages-articles*.xml*.bz2')  # not "...-multistream-index.txt.bz2"
    paths = sorted(glob.glob(pattern))
    if not paths:
        raise Missing('no ' + pattern)
    return paths


# --- the sentences ---

def state(lang, source, common):
    """What the sentences of [source] depend on: another state, and they are read again."""
    files = [source, os.path.join(HERE, 'read_text.py'), os.path.join(HERE, 'make_words.py')] + ([common] if common else [])
    row = json.dumps(make_words.table_row(lang), sort_keys=True)  # not the whole table: another language's row changes nothing
    return '\n'.join(['%s %s' % (os.path.basename(p), text_sha(p)) for p in files] + ['row ' + row]) + '\n'


def text_sha(path):
    """SHA-256 of a file; of the repository's own ones without the line ends git gives them on Windows."""
    if path.endswith(('.py', '.tsv')):
        with open(path, 'rb') as f:
            return hashlib.sha256(f.read().replace(b'\r\n', b'\n')).hexdigest()
    return make_words.sha256(path)


def read(lang, source, folder, common=None):
    """The files of sentences of one source; read again only when something changed."""
    if common:
        outputs = [os.path.basename(source).split('.xml')[0] + read_text.part_name(source) + '.txt']
    else:
        outputs = ['tatoeba.%s.txt' % part for part in read_text.PARTS]
    outputs = [os.path.join(folder, name) for name in outputs]
    note = outputs[0] + '.state'
    now = state(lang, source, common)
    if all(map(os.path.isfile, outputs)) and os.path.isfile(note):
        with open(note, encoding='utf-8') as f:
            if f.read() == now:
                return outputs
    if os.path.isfile(note):
        os.remove(note)
    read_text.main(['--lang', lang, '--source', 'wikipedia' if common else 'tatoeba', '--out', folder]
                   + (['--common', common] if common else []) + [source])
    with open(note, 'w', encoding='utf-8', newline='\n') as f:
        f.write(now)
    return outputs


def read_all(lang, others, downloads, work, jobs):
    """(Tatoeba's counted sentences, the Wikipedia ones, the language and the counted ones of each other)."""
    folders = {x: os.path.join(work, 'text', x) for x in [lang, *others]}
    sources = {x: tatoeba_file(downloads, x) for x in folders}
    dumps = wiki_dumps(downloads, lang)
    train = {x: os.path.join(folders[x], 'tatoeba.train.txt') for x in folders}
    with concurrent.futures.ProcessPoolExecutor(jobs) if jobs > 1 else contextlib.nullcontext() as pool:
        run = pool.map if pool else map
        list(run(read, folders, sources.values(), folders.values()))
        wiki = list(run(read, [lang] * len(dumps), dumps, [folders[lang]] * len(dumps), [train[lang]] * len(dumps)))
    wiki = [outputs[0] for outputs in wiki]
    for path, dump in zip(wiki, dumps):
        if not os.path.getsize(path):
            raise Missing('%s holds no sentence of the language' % dump)
    return train[lang], wiki, [(x, train[x]) for x in others]


# --- the files of the pack ---

def base(lang):
    """The language without its region: both kinds of Portuguese share the sentences of Tatoeba and the lists of rude words."""
    return lang.split('-')[0]


# A Welsh word changes its first letter behind many others: "cath", "gath", "chath", "nghath".
RUDE_STARTS = {'cy': [('p', x) for x in ('b', 'ph', 'mh')] + [('t', x) for x in ('d', 'th', 'nh')] + [('c', x) for x in ('g', 'ch', 'ngh')]
                     + [('b', x) for x in 'fm'] + [('d', 'dd'), ('d', 'n'), ('g', ''), ('g', 'ng'), ('m', 'f')]}


def rude_words(paths, words, lang):
    """The entries of the lists that are one word, and their forms among the pack's [words]; every form when that is None."""
    letters = make_words.Letters(lang, make_words.table_letters(lang))
    listed = LIST_OF.get(base(lang), base(lang))
    entries = set()
    for path in paths:
        with open(path, encoding='utf-8') as f:
            entries |= {letters.lowered(line.strip()) for line in f}
    with open(NOT_RUDE, encoding='utf-8') as f:
        fine = {word for line in f if not line.startswith('#') for of, word in [line.rstrip('\n').split('\t')] if of == listed}
    for old, new in TRANSCRIBED.get(listed, ()):
        entries |= {w.replace(old, new) for w in entries}
    damaged = DAMAGED.get(listed, {})
    # These are only marked where the pack has them, but it may have a form and not the word: that is asked at the end.
    more = RUDE_MORE.get(listed, set()) | {''.join(x) for w in entries if len(w) < 20 and set(w) & set(damaged)
                                           for x in itertools.product(*(damaged.get(c, c) for c in w))}
    more, always = ({w for w in some - fine if len(w) > 1 and letters.is_word(w) and re.fullmatch(r"[^\W\d_]+(?:['-][^\W\d_]+)*", w)}
                    for some in (more, entries))
    entries = always | more
    forms = {w[:len(w) - len(cut)] + put for w in entries for cut, put in RUDE_ENDINGS.get(listed, ()) if w.endswith(cut) and len(w) > 2}
    forms |= {put + w[len(cut):] for w in entries | forms for cut, put in RUDE_STARTS.get(listed, ()) if w.startswith(cut) and len(w) > 2 and not w.startswith('ch')}
    if lang == 'de':  # "Schatz", "Schätze": the last a, o or u takes its umlaut
        umlauts = {re.sub('(au|a|o|u)([^aeiouäöü]*)$', lambda m: {'au': 'äu', 'a': 'ä', 'o': 'ö', 'u': 'ü'}[m[1]] + m[2], w) for w in entries}
        forms |= {w + put for w in umlauts - entries for put in ('', 'e', 'en', 'er', 'ern')}
    if lang == 'es':  # one more syllable, and the accent goes: "ladrón", "ladrones"
        forms |= {pack_words.plain_letters(f) for f in forms if f.endswith(('es', 'na', 'nas', 'ra', 'ras'))}
    forms = entries | forms - fine
    forms |= {e + "'" + w for w in forms for e in pack_words.ELIDED.get(base(lang), ())}  # also where the pack has no "w" alone
    return sorted(always | {w for w in forms if words is None or w in words})


def rude_files(downloads, lang):
    found = {name: os.path.join(downloads, 'rude', '%s_%s.txt' % (name, LIST_OF.get(base(lang), base(lang)))) for name in sorted(RUDE_LISTS)}
    found = {name: path for name, path in found.items() if os.path.isfile(path)}
    return {name: path for name, path in found.items() if name != SPARE_LIST or len(found) == 1}


def credits_of(dumps, rude, own=()):
    day = '/'.join(sorted({re.sub(r'(\d{4})(\d\d)(\d\d)', r'\1-\2-\3', d) for d in re.findall(r'-(\d{8})-', ' '.join(map(os.path.basename, dumps)))}))
    out = [
        {'name': 'Wikipedia', 'by': 'the contributors of Wikipedia', 'license': LICENSE, 'link': 'https://creativecommons.org/licenses/by-sa/4.0/',
         'note': 'Words and word pairs counted from the articles (dump of %s), then cleaned and mixed with those of Tatoeba. Only words and '
                 'counts are taken, no text. The changed lists are shared under the same license.' % (day or 'an unknown day')},
        {'name': 'Tatoeba', 'by': 'the contributors of Tatoeba', 'license': 'CC-BY-2.0-FR', 'link': 'https://tatoeba.org',
         'note': 'Words and word pairs counted from the sentences. Only words and counts are taken, no text.'},
        {'name': 'Unicode CLDR', 'by': 'Unicode, Inc.', 'license': 'Unicode-3.0', 'link': 'https://www.unicode.org/license.txt',
         'note': 'Letters, names of languages and long-press letters.'},
    ]
    if not rude and 'rude.txt' not in own:  # Irish, Georgian: whoever installs the pack can read it there
        out[0]['note'] += ' No open list of rude words was found for this language: the pack marks none.'
    for name in rude:
        title, by, terms, link = RUDE_LISTS[name]
        out.append({'name': title, 'by': by, 'license': terms, 'link': link,
                    'note': 'Words the keyboard does not offer by itself. Single words taken, forms added.'})
    if own:
        out.append({'name': 'TypeGrain', 'by': 'the contributors of TypeGrain', 'license': 'PolyForm-Noncommercial-1.0.0',
                    'link': 'https://github.com/TypeGrain-SW/SmartAIKeyboard',
                    'note': 'The lists the app itself has for this language: %s. Their sources are in the NOTICE file there.' % ', '.join(sorted(own))})
    return out


def layout_row(lang):
    for row in layouts.load_table(layouts.LANGUAGES):
        if row['code'] == lang:
            return row
    raise Missing('%s has no layout in layouts/languages.tsv' % lang)


def long_press_of(lang):
    return layouts.long_press(layout_row(lang)['long_press'])


def hidden_letters(lang):
    """The letters that only a long press gives on the language's usual layout; in PLAIN_TYPED all behind one."""
    with open(os.path.join(layouts.FOLDER, layouts.layouts_of(layout_row(lang))[0] + '.xml'), 'rb') as f:
        keys = set(layouts.keys_of(layouts.parse(f.read())))
    return {letter for more in long_press_of(lang).values() for letter in more} - (set() if lang in PLAIN_TYPED else keys)


def spelling(lang, cost=PLAIN_COST):
    """Many never hold a key and write "despues", "fur": the plain letter stands for the one behind its long press, also
    for one with a key of its own on the usual layout, since another layout may lack it."""
    return ['%s\t%s\t%s\tkeys' % (plain, letter, cost) for plain, more in long_press_of(lang).items() for letter in more
            if len(plain) == len(letter) == 1 and letter.isalpha()]  # not Catalan "·", which is no other "l"


def rules_of(lang):
    """The rules of a language the app already has: its pack replaces the bundled one, so it must carry them, too."""
    if not os.path.isdir(BUNDLED):
        raise Missing('no %s: run the tool in a whole copy of the repository' % BUNDLED)
    path = os.path.join(BUNDLED, lang, 'manifest.json')
    if not os.path.isfile(path):
        return RULES.get(lang, {})
    with open(path, encoding='utf-8') as f:
        return json.load(f).get('rules', {})


def app_files(lang):
    """The app's own lists of a language it already has, but not its words: as soon as a pack is installed, the app reads
    nothing of its own for that language any more."""
    if not os.path.isfile(os.path.join(BUNDLED, lang, 'manifest.json')):
        return {}
    found = {}
    for name, asset in APP_FILES.items():
        path = os.path.join(ASSETS, *(asset % lang).split('/'))
        if os.path.isfile(path):
            with open(path, 'rb') as f:
                found[name] = f.read().replace(b'\r\n', b'\n')
    return found


def manifest_of(lang, version, files, credits):
    row = make_words.table_row(lang)
    own = row['own_name']
    names = layouts.layouts_of(layout_row(lang))
    manifest = {
        'format': 1, 'minFormat': 1, 'kind': 'language', 'id': lang, 'version': version,
        'name': own[0].title() + own[1:], 'englishName': row['name'], 'script': row['script'], 'rtl': row['direction'] == 'rtl',
        'layouts': names, 'defaultLayout': names[0],
        'longPress': {letter: ' '.join(more) for letter, more in long_press_of(lang).items()},
        'rules': rules_of(lang),
        'files': {}, 'credits': credits, 'license': LICENSE,
    }
    for name in names:
        if name not in layouts.GENERIC:  # those are in the app
            with open(os.path.join(layouts.FOLDER, name + '.xml'), 'rb') as f:
                files['layouts/%s.xml' % name] = f.read().replace(b'\r\n', b'\n')
    manifest['files'] = {n: {'sha256': hashlib.sha256(d).hexdigest(), 'bytes': len(d)} for n, d in sorted(files.items())}
    manifest['format'] = manifest['minFormat'] = catalog.needed_format(manifest, files)
    return manifest


def write_zip(path, files):
    """The same files give the same bytes: no dates, one order."""
    with zipfile.ZipFile(path, 'w') as z:
        for name in sorted(files, key=lambda n: (n != 'manifest.json', n)):
            info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            info.compress_type, info.create_system, info.external_attr = zipfile.ZIP_DEFLATED, 3, 0o644 << 16
            z.writestr(info, files[name], compresslevel=9)


def lines(rows):
    return ''.join(row + '\n' for row in rows).encode('utf-8')


# --- all of it ---

def word_files(lang, train, wiki_texts, other_texts, options, say=print, own=()):
    """(files of the pack by name, dropped.tsv, words with their frequency). [own]: words of their own beside OWN_WORDS."""
    lowered = pack_words.lowering(lang)
    talk = pack_words.forms_of([train], lowered)
    wiki = pack_words.forms_of(wiki_texts, lowered, LEAST)
    others = [(x, pack_words.forms_of([p], lowered, pack_words.MIN_CAPITALS)) for x, p in other_texts]
    witnesses = [forms for x, forms in others if x not in pack_words.NOUN_CAPITALS] if lang in pack_words.NOUN_CAPITALS else None
    say('%s: %d words of Tatoeba and %d of Wikipedia read' % (lang, talk.total, wiki.total))
    cleaner = pack_words.Cleaner(talk, wiki, options.weight, [forms for _, forms in others], witnesses,
                                 hidden_letters(lang), pack_words.OWN_WORDS.get(base(lang), set()).union(own),
                                 pack_words.limits(wiki.total), base(lang))
    words = cleaner.clean(lambda doubtful, kept: pack_words.at_home(wiki_texts, doubtful, kept, lowered))
    rows = pack_words.ranked(words, options.max_words)
    order = [w for w, _ in rows]
    kept = set(order)
    cleaner.drop(words, {w: 'cut' for w in words if w not in kept})
    talk_pairs = pack_pairs.count_pairs([train], order, lowered)
    wiki_pairs = pack_pairs.count_pairs(wiki_texts, order, lowered)
    glued = cleaner.glued(words, pack_pairs.by_words(wiki_pairs, order, pack_words.GLUED_RANK))
    cleaner.drop(words, glued)
    rows = [(w, n) for w, n in rows if w not in glued]
    # The elided parts come in as words. Those they push out go before the names and the pairs are made.
    heads = pack_words.ELIDED.get(base(lang), ())
    whole = pack_words.with_elided(rows, heads)[:options.max_words]
    room = {w for w, _ in whole}
    pushed = {w: 'cut' for w, _ in rows if w not in room}
    cleaner.drop(words, pushed)
    rows = [(w, n) for w, n in rows if w in room]
    names = {w for w in order if cleaner.is_talked_name(w)}
    pairs = pack_pairs.mix(talk_pairs, wiki_pairs, order, names, {**glued, **pushed}, pack_pairs.factor_of(talk.total, wiki.total, options.pair_share),
                           options.max_pairs)
    if lang in PARTS_WITH_PAIRS:
        factor = pack_pairs.factor_of(talk.total, wiki.total, options.pair_share)
        parts = pack_pairs.before_parts(wiki_texts, room, set(heads), lowered)
        for pair, n in pack_pairs.before_parts([train], room, set(heads), lowered).items():
            parts[pair] += factor * n
        more = sorted(((a, b, n) for (a, b), n in parts.items() if n >= pack_pairs.MIN_PAIR), key=lambda p: (-p[2], p))
        pairs = sorted(pairs + more, key=lambda p: -p[2])[:options.max_pairs]
    written = cleaner.names([w for w, _ in rows])  # before the elided parts come in: a lone "L" is a letter's name
    rows = whole
    short = cleaner.short_forms({w for w, _ in rows})
    for w, _ in rows:
        cleaner.dropped.pop(w, None)  # "l" was left out as a letter
    files = {
        'words.tsv': lines('%s\t%d' % row for row in rows),
        'bigrams.tsv': lines('%s %s\t%d' % pair for pair in pairs),
        'names.tsv': lines(written),
        'abbrev.tsv': lines(short),
    }
    whole = talk.count + wiki.count
    dropped = lines('%s\t%d\t%s' % (w, whole[w], why) for w, why in sorted(cleaner.dropped.items(), key=lambda x: (-whole[x[0]], x[0]))
                    if why != 'rare')
    reasons = collections.Counter(why.split(' ')[0] for why in cleaner.dropped.values())
    say('%s: %d words and %d pairs kept; left out: %s'
        % (lang, len(rows), len(pairs), ', '.join('%s %d' % x for x in sorted(reasons.items()))))
    return files, dropped, dict(rows), pairs


def held_out(lang, words, pairs, path):
    """How many of the held-out words the pack knows, and what one costs with and without the pairs; None without any."""
    lowered = pack_words.lowering(lang)
    with open(path, encoding='utf-8') as f:
        text = collections.Counter(lowered(w) for line in f for w in read_text.words_of(line.rstrip('\n')))
    if not any(w in words for w in text):
        return None
    known, _ = pack_words.cover(words, text)
    return known, pack_pairs.bits([], words, [path], lowered), pack_pairs.bits(pairs, words, [path], lowered)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--lang', required=True)
    parser.add_argument('--downloads', required=True)
    parser.add_argument('--work', required=True)
    parser.add_argument('--out', required=True)
    parser.add_argument('--version', type=int, default=1)
    parser.add_argument('--others', nargs='*', default=None, help='languages whose words are looked for (default: %s)' % ' '.join(OTHERS))
    parser.add_argument('--jobs', type=int, default=1, help='dumps read at once')
    parser.add_argument('--weight', type=float, default=pack_words.WEIGHT, help='of Tatoeba in the words')
    parser.add_argument('--pair-share', type=float, default=pack_pairs.TALK_SHARE, help='of Tatoeba in the pairs')
    parser.add_argument('--max-words', type=int, default=pack_words.MAX_WORDS)
    parser.add_argument('--max-pairs', type=int, default=pack_pairs.MAX_PAIRS)
    args = parser.parse_args(argv)
    if args.version < 1:
        parser.error('--version starts at 1')
    others = [x for x in (OTHERS + NEIGHBOURS.get(args.lang, []) if args.others is None else args.others) if base(x) != base(args.lang)]
    try:
        layout_row(args.lang)
        rules_of(args.lang)
        train, wiki, foreign = read_all(args.lang, others, args.downloads, args.work, args.jobs)
    except Missing as e:
        sys.exit('missing: %s' % e)
    own = app_files(args.lang)
    rude = {} if 'rude.txt' in own else rude_files(args.downloads, args.lang)
    # A rude word that looks like another one without its accents stays: the app never puts it in, but leaves it as typed.
    typed = rude_words(rude.values(), None, args.lang) if args.lang in PLAIN_TYPED else ()
    files, dropped, words, pairs = word_files(args.lang, train, wiki, foreign, args, own=typed)
    if rude:
        files['rude.txt'] = lines(rude_words(rude.values(), words, args.lang))
    files['spelling.tsv'] = lines(spelling(args.lang))
    files.update(own)
    files = {name: data for name, data in files.items() if data}
    manifest = manifest_of(args.lang, args.version, files, credits_of(wiki_dumps(args.downloads, args.lang), rude, own))
    files['manifest.json'] = (json.dumps(manifest, ensure_ascii=False, indent=1) + '\n').encode('utf-8')
    folder = os.path.join(args.work, 'pack', args.lang)
    for name, data in [*files.items(), ('../%s-dropped.tsv' % args.lang, dropped)]:
        path = os.path.normpath(os.path.join(folder, name))
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, 'wb') as f:
            f.write(data)
    os.makedirs(args.out, exist_ok=True)
    path = os.path.join(args.out, 'lang-%s-%d.zip' % (args.lang, args.version))
    write_zip(path + '.part', files)
    try:
        entry = catalog.read_pack(path + '.part')
    except catalog.Refused as e:
        os.remove(path + '.part')
        sys.exit('refused: %s' % e)
    os.replace(path + '.part', path)  # a pack from before stays when the new one is refused
    measured = held_out(args.lang, words, pairs, os.path.join(os.path.dirname(train), 'tatoeba.test.txt'))
    print('%s: %s' % (args.lang, '%.2f%% of the held-out words known; a word costs %.2f bits, %.2f with the pairs'
                      % (100 * measured[0], *measured[1:]) if measured else 'too few sentences to hold any out'))
    print('%s: %d bytes, SHA-256 %s' % (path, entry['size'], entry['sha256']))


if __name__ == '__main__':
    main()
