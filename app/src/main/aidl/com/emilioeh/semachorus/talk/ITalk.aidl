package com.emilioeh.semachorus.talk;

/** The talking model lives in its own process. If Android closes it to free memory, the app itself stays open. */
interface ITalk {
    /** With chip it runs on the phone's AI chip, otherwise on the processor. With beside it takes as little memory as it can. */
    void load(String path, int context, int threads, boolean chip, boolean beside);
    /** Null when it was stopped. */
    float[] choose(int call, in byte[] prompt, in byte[] letters);
    byte[] say(int call, in byte[] prompt, int most, float heat, int seed);
    oneway void stop(int call);
}
