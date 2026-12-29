package io.github.svetka17.livetraductor;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

// Host-only exercise of the actual JNI methods and Kotlin reducer. No conversation output.
public final class Smoke {
    public static void main(String[] args) throws Exception {
        Bridge b = Bridge.INSTANCE;
        long model = b.loadAsr(args[0], args[1]);
        if (model == 0 || b.start(model, "es,ru") != 0) throw new AssertionError("model/language");
        long session = b.start(model, args[2]);
        if (session == 0) throw new AssertionError("session");
        int size = b.chunk(model)*16;
        float[] block = new float[size];
        var segments = new Segments(1, new Direction());
        int finals = 0, drafts = 0;
        var source = System.in;
        while (true) {
            var bytes = source.readNBytes(4*size);
            int count = bytes.length/4;
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(block, 0, count);
            var events = count == 0 ? b.finish(session) : b.push(session, block, count);
            for (Phrase p : segments.accept(new String(events, StandardCharsets.UTF_8), count == 0)) {
                if (p.getFinal()) finals++;
                else if (!p.getText().isBlank()) drafts++;
            }
            if (count == 0) break;
        }
        b.end(session);
        b.freeAsr(model);
        System.out.printf("%s chunk=%d drafts=%d finals=%d%n", args[2], size, drafts, finals);
        if (args.length > 3 ? finals != 0 || drafts != 0 : finals == 0 || drafts == 0)
            throw new AssertionError("unexpected speech events");
    }
}
