package app.futuremagic.tts;

import java.io.IOException;

final class Pcm {
    static { System.loadLibrary("futuremagic_pcm"); }
    private static native int convert(byte[] input, int length, byte[] output, int rate,
                                      int format, int channels, int[] cursor);
    private final int rate, format, channels, frameSize, maxChunk;
    private final Wave.Sink sink;
    private final int[] cursor = {0, -65536};
    private final byte[] input, output;
    private int pending;

    Pcm(int rate, int format, int channels, int max, Wave.Sink sink) throws IOException {
        if (rate < 1000 || rate > 384000 || channels < 1 || channels > 8 || max < 2 ||
            (format != 2 && format != 3 && format != 4)) throw new IOException("Unsupported PCM format");
        this.rate = rate;
        this.format = format;
        this.channels = channels;
        this.sink = sink;
        this.maxChunk = max & ~1;
        frameSize = channels * (format == 2 ? 2 : format == 3 ? 1 : 4);
        input = new byte[512 * frameSize];
        output = new byte[2 * ((512 * Wave.RATE + rate - 1) / rate)];
    }

    void accept(byte[] bytes) throws IOException {
        for (int offset = 0; offset < bytes.length;) {
            int count = Math.min(input.length - pending, bytes.length - offset);
            System.arraycopy(bytes, offset, input, pending, count);
            offset += count;
            pending += count;
            int length = pending - pending % frameSize;
            if (length == 0) continue;
            int used = convert(input, length, output, rate, format, channels, cursor);
            if (used < 0) throw new IOException("PCM conversion failed");
            for (int start = 0; start < used; start += maxChunk) {
                int size = Math.min(maxChunk, used - start);
                if (start == 0) sink.write(output, size);
                else sink.write(java.util.Arrays.copyOfRange(output, start, start + size), size);
            }
            pending -= length;
            System.arraycopy(input, length, input, 0, pending);
        }
    }

    void finish() throws IOException {
        if (pending != 0) throw new IOException("Incomplete audio frame");
    }
}
