# Publishing the language packs

For the owner. `publish.py` puts the packs at two addresses and signs the list the app reads:

- main: `https://packs.typegrain-sw.com/` (the Cloudflare R2 bucket `typegrain-packs`);
- spare: the GitHub Release `language-packs` of this repository. It is never marked "latest": that is the app's place.

## Once, before the first time

1. In Cloudflare: make the bucket `typegrain-packs` and connect the domain `packs.typegrain-sw.com` to it
   (bucket > Settings > Custom Domains). Leave the `r2.dev` address off. Make no cache rule for this domain.
2. Sign in: `npx wrangler login` and `gh auth login`.
3. Python and Git for Windows must be there (Git brings `openssl`).

## Speech models

`speech_zip.py` makes the zips of the models the debug builds use, from their files on this PC (checked against
`ModelFiles.kt`), each with `model.json` (the catalogue entry) and `LICENSE.txt` (author and licence texts):

```powershell
python tools/packs/speech_zip.py D:\packs --source D:\Temp\asr53
```

Put them beside the language packs. A new model of a known engine needs no new app: a zip with its `model.json`.
A changed model needs a higher `version`. Wrangler puts at most 300 MB a file into R2, GitHub takes 2 GB.

## Publish

Put **every** pack that shall be on the list into one folder, also those that did not change:
`lang-<language>-<version>.zip`. A changed pack needs a higher version. In PowerShell, in the repository on
an up-to-date `master`:

```powershell
python tools/packs/publish.py D:\packs                               # dry run: shows it, changes nothing
python tools/packs/publish.py D:\packs --key D:\path\key.pem --publish   # asks for the password
```

Add `--first` the very first time only. The serial is chosen by the script: one more than the published one.

The password is not shown while you type it. It goes only to the `openssl` that signs; the key file stays
closed. A wrong password or another key stops everything before the first upload.

The order: zips to Cloudflare, zips to GitHub, all zips downloaded again and compared, then the list and
its signature to GitHub, then to Cloudflare, then both downloaded again and compared. Nothing published is
overwritten or deleted but `catalog.json` and `catalog.json.sig`.

**`PUBLISHED: serial N` in the last line means: all is up and the same at both addresses.**
After `NOT FINISHED`, read the reason, mend it and run the same command again (without `--first` when a list
is up already). It goes on from what is there.

### What a phone sees meanwhile

The list and its signature are two files, so for some seconds the new list stands beside the old
signature. The app then does not use the new list: it keeps the one it shows and says "The list could not be checked, so it
was not used. Try again later." Installed packs are not touched. No cache may keep either file
(`Cache-Control: no-store`), so this ends with the upload. If an upload breaks off just there, run the
command again soon: until then no phone gets a list from that address.

## Check

- The dry run at any time shows what is published: `published at ...: serial N` stands only where the
  signature is good by the key in the app.
- On a phone: Settings > Languages, look for packs, install one, type in it, remove it.

## Take a bad pack back

Phones never go back to a lower version by themselves, and a published zip stays where it is.

1. **Stop new installs now.** Take the pack's zip out of the folder, or put the older version's zip in its place, then
   publish with `--take-back de` (the language; once for each). Phones that have the bad pack keep it.
2. **Mend the phones that have it.** Build a good pack with a version higher than the bad one (it may be the
   old content again) and publish it as usual. The phones offer it as an update.

If a zip must really go (say, for a legal reason), first do step 1, then delete it by hand in Cloudflare and
in the GitHub Release.

## If the script asks for `--serial`

There is a list, but nowhere one with a good signature, so the script cannot know the last serial. Phones
refuse a serial lower than the last they read. Give a number surely higher than any published before.
If you cannot explain why the signature is bad, stop: someone else may have written to the bucket.

## Tests

`python3 tools/packs/test_publish.py` (CI runs it) plays both addresses, `npx` and `gh` on the PC, with a
key made for the test. `catalog.py` builds and checks single files; `format.json` is what a pack may hold.
