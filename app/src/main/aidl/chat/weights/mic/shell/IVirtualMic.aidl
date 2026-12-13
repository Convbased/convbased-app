package chat.weights.mic.shell;

/** The virtual microphone living in the shell process. PCM is mono 48 kHz s16le. */
interface IVirtualMic {
    /** Takes over the microphone of every other app and starts capturing. Returns null, or why it failed. */
    String start();

    void stop();

    /** Real microphone PCM: blocks until [samples] are captured or [timeoutMs] passes, zero-padded. */
    byte[] pull(int samples, int timeoutMs);

    /** Queues converted PCM for injection. */
    oneway void push(in byte[] pcm);

    /** JSON: armed, levelDb, targets (labels of apps recording now), error. */
    String status();
}
