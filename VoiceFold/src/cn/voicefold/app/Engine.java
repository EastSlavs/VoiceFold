package cn.voicefold.app;
import java.io.IOException;
final class Engine {
    static { System.loadLibrary("voice"); }
    interface Progress { boolean step(long positionMs, long totalMs, int parts); }
    static native long[] probe(int fd) throws IOException;
    static native long[] run(int fd, String path, int[] flags, Progress listener) throws IOException;
}
