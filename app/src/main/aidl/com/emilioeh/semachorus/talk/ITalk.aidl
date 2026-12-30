package com.emilioeh.semachorus.talk;

/** The talking model lives in its own process. If Android closes it to free memory, the app itself stays open. */
interface ITalk {
    /** With chip it runs on the phone's AI chip, otherwise on the processor. */
    void load(String path, int context, int threads, boolean chip);
    /** Null when it was stopped. */
    float[] choose(int call, in byte[] prompt, in byte[] letters);
    byte[] say(int call, in byte[] prompt, int most, float heat, int seed);
    /** What say has written so far. */
    byte[] heard(int call);
    oneway void stop(int call);
}
