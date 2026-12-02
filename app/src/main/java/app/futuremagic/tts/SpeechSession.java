package app.futuremagic.tts;

import java.io.InterruptedIOException;
import java.util.concurrent.atomic.AtomicInteger;

final class SpeechSession {
    private final AtomicInteger version=new AtomicInteger();
    int token(){ return version.get(); }
    void cancel(){ version.incrementAndGet(); }
    void check(int token) throws InterruptedIOException {
        if(token!=version.get()) throw new InterruptedIOException("Speech interrupted");
    }
}
