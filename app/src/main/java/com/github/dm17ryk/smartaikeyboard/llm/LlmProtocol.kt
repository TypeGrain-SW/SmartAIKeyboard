package com.github.dm17ryk.smartaikeyboard.llm

/** Messages between LlmClient and LlmService. arg1 carries the request id, which every reply repeats. */
internal object LlmProtocol {
    // Client to service.
    const val STATUS = 1
    const val GENERATE = 2
    const val CANCEL = 3
    const val UNLOAD = 4

    // Service to client.
    const val STATUS_REPLY = 10
    const val LOADING = 11
    const val LOADED = 12
    const val PIECE = 13
    const val DONE = 14
    const val ERROR = 15

    const val KEY_AVAILABLE = "available"
    const val KEY_DEVICES = "devices"
    const val KEY_DEVICE = "device"
    const val KEY_DEVICE_CHOICE = "deviceChoice"
    const val KEY_MODEL_PATH = "modelPath"
    const val KEY_PROMPT = "prompt"
    const val KEY_MAX_TOKENS = "maxTokens"
    const val KEY_TEMPERATURE = "temperature"
    const val KEY_TEXT = "text"
    const val KEY_STATS = "stats"
    const val KEY_MILLIS = "millis"
    /**
     * True in an ERROR when the phone was too hot (#148): the run did not start, or the heat stopped it.
     * Such an ERROR has no text: the client says it in its own words (LlmClient.Listener.onHot).
     */
    const val KEY_HOT = "hot"
    /**
     * True in a DONE when the phone's heat held the run below full speed (#148, ThermalPolicy.Limits.slowed),
     * as the service read it when the run started: clients ask for the answer they want and the service
     * alone applies the limits, so only it knows.
     */
    const val KEY_SLOWED = "slowed"

    /**
     * Boolean in DONE: the answer stopped at its length limit (the token budget, or the room the prompt
     * left in the context), not at the model's own end, so it is cut off (NativeLlm.Stats.cutOff).
     */
    const val KEY_CUT_OFF = "cutOff"

    /**
     * True in an ERROR when the model itself failed: it did not load (a damaged file, an architecture
     * the engine lacks, too little memory). The client then goes back to the default model (#327).
     */
    const val KEY_MODEL_FAILED = "modelFailed"

    /**
     * String in ERROR (#775): why, as LlmFailure.Kind's code, so that Settings words it in the phone's
     * language; KEY_TEXT keeps the English sentence the keyboard shows.
     */
    const val KEY_REASON = "reason"

    /** String in ERROR (#775): the engine's own words about the failure (llama.cpp's last error); may be empty. */
    const val KEY_DETAIL = "detail"

    /**
     * Int in GENERATE: the longest context the model takes; 0 for the service's own (LlmService.N_CTX).
     * In LOADED and a failed load's ERROR: the context the model was loaded with.
     */
    const val KEY_N_CTX = "nCtx"

    /** Int in LOADED and a failed load's ERROR: the threads the model was loaded with. */
    const val KEY_THREADS = "threads"

    /**
     * Int in LOADED and a failed load's ERROR: the phone's free memory above its low-memory threshold
     * after the load, coarse (ModelKeeper.headroomMb); absent when unknown.
     */
    const val KEY_HEADROOM_MB = "headroomMb"

    /**
     * String in LOADING, LOADED and a failed load's ERROR (with [KEY_MILLIS], [KEY_N_CTX], [KEY_THREADS]):
     * why the model was loaded (ModelKeeper.Why.logName, #645), for the debug log. In UNLOAD: why the
     * client asks for it ([WHY_HIDDEN_HOT]; absent: a page asked).
     */
    const val KEY_WHY = "why"

    /** UNLOAD's [KEY_WHY] when the keyboard hid on a hot phone (ThermalPolicy.unloadWhenHidden). */
    const val WHY_HIDDEN_HOT = "hidden_hot"
}
