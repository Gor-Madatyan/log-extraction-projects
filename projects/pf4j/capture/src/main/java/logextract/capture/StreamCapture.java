package logextract.capture;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Replaces System.out and System.err so that every line printed during the run becomes a record. Lines are
 * buffered per thread and attributed to the code that wrote the line's terminating newline.
 */
public final class StreamCapture extends OutputStream {

    private static PrintStream originalOut;
    private static PrintStream originalErr;
    private static StreamCapture out;
    private static StreamCapture err;

    private final String recordType;
    private final PrintStream echo;
    private final Map<Thread, ByteArrayOutputStream> buffers = new ConcurrentHashMap<>();
    private final ThreadLocal<Boolean> emitting = ThreadLocal.withInitial(() -> false);

    private StreamCapture(String recordType, PrintStream echo) {
        this.recordType = recordType;
        this.echo = echo;
    }

    public static synchronized void install() {
        if (out != null) {
            return;
        }
        originalOut = System.out;
        originalErr = System.err;
        boolean echo = CaptureConfig.get().echo;
        out = new StreamCapture("stdout", echo ? originalOut : null);
        err = new StreamCapture("stderr", echo ? originalErr : null);
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    public static synchronized void uninstall() {
        if (out == null) {
            return;
        }
        System.out.flush();
        System.err.flush();
        System.setOut(originalOut);
        System.setErr(originalErr);
        out.drain();
        err.drain();
        out = null;
        err = null;
    }

    /** The console stream as it was before {@link #install()}, for the runner's own progress output. */
    public static PrintStream console() {
        return originalOut != null ? originalOut : System.out;
    }

    @Override
    public void write(int b) {
        if (echo != null) {
            echo.write(b);
        }
        if (b == '\n') {
            emitLine();
        } else {
            buffer().write(b);
        }
    }

    @Override
    public void write(byte[] bytes, int off, int len) {
        if (echo != null) {
            echo.write(bytes, off, len);
        }
        int start = off;
        int end = off + len;
        for (int i = off; i < end; i++) {
            if (bytes[i] == '\n') {
                buffer().write(bytes, start, i - start);
                emitLine();
                start = i + 1;
            }
        }
        if (start < end) {
            buffer().write(bytes, start, end - start);
        }
    }

    @Override
    public void flush() {
        // a flush does not end a line; partial lines stay buffered until their newline
        if (echo != null) {
            echo.flush();
        }
    }

    private ByteArrayOutputStream buffer() {
        return buffers.computeIfAbsent(Thread.currentThread(), t -> new ByteArrayOutputStream(256));
    }

    private void emitLine() {
        ByteArrayOutputStream buffer = buffers.remove(Thread.currentThread());
        String line = buffer == null ? "" : buffer.toString(StandardCharsets.UTF_8);
        if (line.endsWith("\r")) {
            line = line.substring(0, line.length() - 1);
        }
        emit(line, CodeOrigin.findCaller(CodeOrigin.STREAM_FRAMES));
    }

    private void emit(String line, CodeOrigin.Caller caller) {
        if (emitting.get()) {
            // something inside the capture code printed; never recurse into ourselves
            return;
        }
        emitting.set(true);
        try {
            LogSink.Entry entry = new LogSink.Entry();
            entry.origin = caller == null ? CodeOrigin.unresolved() : caller.origin;
            entry.recordType = recordType;
            entry.message = line;
            entry.caller = caller;
            LogSink.get().emit(entry);
        } finally {
            emitting.set(false);
        }
    }

    /** Emits lines left without a trailing newline (by any thread) at the end of the run. */
    private void drain() {
        for (Map.Entry<Thread, ByteArrayOutputStream> e : buffers.entrySet()) {
            if (e.getValue().size() > 0) {
                emit(e.getValue().toString(StandardCharsets.UTF_8), null);
            }
        }
        buffers.clear();
    }

}
