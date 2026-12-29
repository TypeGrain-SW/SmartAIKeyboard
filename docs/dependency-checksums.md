# Checksums of the build's libraries

`gradle/verification-metadata.xml` holds the SHA-256 of every library, plugin and tool that Gradle
downloads for this project, `buildSrc` included. Gradle refuses a file that has another checksum or is not
in the list, in CI, in a release and on your PC, also when the file is in its cache already. So it does not
matter which server a file came from ([#872](https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/872)).

## When a library changes

A pull request that changes a library version is red until the list has the new files: "Dependency
verification failed". Dependabot does not write the list, so this is so for its pull requests too.

A Dependabot pull request that is older than the list needs the comment `@dependabot rebase` first.

1. Wait for the workflow **Dependency checksums** of the pull request (it starts when a file under
   `gradle/` or a build file changes). It goes red, says which files are new and which are no longer
   needed, and keeps the new list.
2. Read what it says. New files should belong to the library that changed. **ANOTHER CHECKSUM** means that
   a version already in use has a different file now: do not take it before you know why.
3. Commit the new list to the pull request, with its number:

   ```
   pwsh tools/take_checksums.ps1 925
   ```

   It needs git and `gh`, no Gradle, and leaves your own branch alone.

CI starts again by itself. After a commit of yours Dependabot no longer updates its pull request; the
comment `@dependabot recreate` starts it over, and then step 3 is needed again.

A library that is named in `app/build.gradle.kts` and not in the version catalog does not start the
workflow. Start it by hand, `gh workflow run dependency-checksums.yml --ref <branch>`, then do step 3.

sherpa-onnx (speech recognition, #996) is such a library: its version is in `app/build.gradle.kts`, and the file
comes from its maker's GitHub release (`settings.gradle.kts`), as it is in no Maven repository. Dependabot does not
see it. With a new version, bring the license files in `app/src/main/assets/libraries` up to date too.

A new version of Gradle also needs its checksum in `gradle/wrapper/gradle-wrapper.properties`
(`distributionSha256Sum`), from <https://gradle.org/release-checksums/>.

Do not write the list with Gradle on your PC: it only adds to the list, and only the files of your system.
To try a library for a moment, use `./gradlew --dependency-verification lenient ...`.

## What the list is made from

The workflow starts with an empty Gradle home and asks the repositories themselves, not the copy of Maven
Central that the other jobs ask first. `aapt2` is one file per system: `tools/verification_metadata.py` adds
those of Windows and macOS from Google's repository. The job "Checksums on Windows" then builds on Windows
from an empty Gradle home.

The checksums say that a file is the same as on the day it was listed. They do not say that this file was
good.

## What it does not cover

| Download | What checks it |
|---|---|
| The Gradle distribution | `distributionSha256Sum` in the wrapper's properties |
| The Gradle wrapper's jar, in git | `gradle/actions/setup-gradle` in CI |
| The on-device model's libraries (`native/llm`) | their own SHA-256, `native/llm/release.sha256` |
| Robolectric's Android jars, for the tests | **not our list**: Robolectric downloads them itself and compares only with a checksum from the same server |
| Android SDK packages, the JDK | **not our list**: Google's `sdkmanager` and `setup-java` |
| Sources and Javadoc for Android Studio | **nothing**: no build uses them, and Android Studio could not load them otherwise |
