// Build logic of the app (#644): the dictionary compiler, BuildLexicons. It runs the app's own word
// list code, so the compiled file holds exactly what the app would build from the text: the engine
// files below are copied in from app/src/main and compiled here as well. They use only the Kotlin and
// Java libraries (see the note at the top of each).
plugins {
    `kotlin-dsl`
}

val engine = "com/github/dm17ryk/smartaikeyboard/engine"

// A copy, not a source folder of its own: a folder shared by two modules confuses the IDE.
val sharedEngineSources by tasks.registering(Sync::class) {
    from(rootDir.resolve("../app/src/main/java")) {
        include(
            "$engine/Lexicon.kt", "$engine/WordIndex.kt", "$engine/LexiconFile.kt", "$engine/Misspellings.kt",
            "$engine/Casing.kt",
            // The word pairs and their endings (#644 stage 2).
            "$engine/BigramModel.kt", "$engine/Endings.kt", "$engine/LongIntMap.kt", "$engine/CompiledPairs.kt",
            // The letter model (#644 stage 3).
            "$engine/CharModel.kt",
        )
    }
    into(layout.buildDirectory.dir("shared-engine"))
}

sourceSets.main {
    kotlin.srcDir(sharedEngineSources)
}
