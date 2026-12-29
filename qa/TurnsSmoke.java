package io.github.svetka17.livetraductor;

import java.io.*;
import java.nio.*;
import java.util.*;
import kotlin.Unit;

// Stream two public samples separated by silence through the Android turn selector on Linux.
public final class TurnsSmoke {
    public static void main(String[] args) throws Exception {
        var store = new PrivateModels(new File(args[0]));
        var pair = new Direction(Lang.valueOf(args[1]), Lang.valueOf(args[2]));
        try (var asr = new Tiny(store); var lid = new TinyLid(store)) {
            var directions = new ArrayList<Lang>();
            var results = new LinkedHashMap<Key, Lang>();
            var turns = new Turns(1, pair, asr, lid,
                d -> { directions.add(d.getFrom()); return Unit.INSTANCE; },
                (p, backlog) -> {
                    if (p.getFinal() && results.put(p.getKey(), p.getPair().getFrom()) != null)
                        throw new AssertionError("key reused");
                    return Unit.INSTANCE;
                });
            int size = turns.start();
            var pcm = new float[size];
            while (true) {
                byte[] bytes = System.in.readNBytes(4 * size);
                if (bytes.length == 0) break;
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(pcm, 0, bytes.length/4);
                turns.push(pcm, bytes.length/4, 0);
            }
            turns.finish();
            System.out.printf("%s segments=%d%n", directions, results.size());
            if (args.length > 3) {
                var expected = Lang.valueOf(args[3]);
                if (results.isEmpty() || results.values().iterator().next() != expected)
                    throw new AssertionError("incorrect first language");
            } else if (!results.containsValue(pair.getFrom()) || !results.containsValue(pair.getTo()))
                throw new AssertionError("missing direction");
        }
    }
}
