/*
 * Copyright (c) 2026, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */

package test.com.sun.javafx.iio;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import test.com.sun.javafx.iio.JpegTestSupport.Decoded;
import test.com.sun.javafx.iio.JpegTestSupport.RecordingListener;

/**
 * The seeded mutation corpus: damaged copies of every corpus member, made deterministically from the
 * member's bytes, and the one-line summary of what decoding each of them does.
 * <p>
 * Each member gets, from its own generator state, two single-bit flips, two overwrites of one to four
 * bytes, one truncation and two marker splices (a marker segment duplicated, deleted or copied in from
 * another member not in {@link #NO_SPLICE_SOURCE}, or a standalone marker inserted). Half of the
 * positions are drawn from the marker segments before the first entropy-coded data, where a change
 * reaches the most code, and half from the whole file. The generator is {@link SplitMix64}, written out
 * here, seeded with {@link #SEED} mixed with the FNV-1a hash of the member's name, so no library change
 * can move a mutant.
 * <p>
 * Two rules drop a mutant, and both are counted in the golden file:
 * <ul>
 * <li><b>size</b>: the first frame header the decoder would read declares more than {@link #MAX_PIXELS}
 *     pixels, or its size lies past the end of the file, where the decoder reads the {@code FF D9} pairs
 *     {@code IioDecoder.fillInputBuffer} supplies (65497 by 65497). Such a header makes the decode allocate an
 *     output of that size, and libjpeg whole-image buffers for a progressive file.</li>
 * <li><b>unstable</b>: the mutant is in {@link #UNSTABLE}, because two captures of the C on one platform
 *     disagreed about it. Its outcome then depended on memory the C decoder read before writing, so it
 *     cannot be evidence.</li>
 * </ul>
 */
final class JpegMutationCorpus {

    /** Next to {@code jpeg-goldens.txt}: one line per kept mutant. */
    static final String GOLDEN_FILE = "jpeg-mutation-goldens.txt";

    static final long SEED = 0x4A5045474D555401L;

    /** Larger frames are dropped by the size rule: an RGB output of at most 1.5 MB. */
    static final int MAX_PIXELS = 1 << 19;

    /** Mutants whose C outcome differed between two captures on one platform. */
    static final Set<String> UNSTABLE = Set.of();

    /**
     * Mutants whose outcome differs between a 32-bit and a 64-bit {@code INT32} C build; their golden line
     * is kept once per width. Found by capturing on Windows and decoding in WSL; in each only the pixel
     * SHA-256 differs.
     */
    static final Set<String> PLATFORM_DIVERGENCES = Set.of(
            "bgycc-2h1v-b13-49x23.jpg/splice0",
            "ycc-3h1v-41x23.jpg/byte0",
            "ijg-b5-ycc-2x2-seq-33x21.jpg/byte1",
            "ijg-b7-ycc-2x2-seq-45x29.jpg/byte0",
            "quant16-sof1-noise-32x24.jpg/flip0",
            "quant16-sof1-noise-32x24.jpg/flip1",
            "quant16-sof1-noise-32x24.jpg/byte0",
            "quant16-sof1-noise-32x24.jpg/byte1",
            "quant16-sof1-noise-32x24.jpg/splice0",
            "quant16-sof1-noise-32x24.jpg/splice1",
            "sw-q65535-dc-64x48.jpg/flip0",
            "sw-q65535-dc-64x48.jpg/flip1",
            "sw-q65535-dc-64x48.jpg/byte1",
            "sw-q65535-dc-64x48.jpg/splice0",
            "sw-q65535-dc-64x48.jpg/splice1",
            "sw-q30000-dc-64x48.jpg/flip0",
            "sw-q30000-dc-64x48.jpg/byte0",
            "sw-q30000-dc-64x48.jpg/byte1");

    /**
     * Members added to the corpus after its mutants were first captured: two by name, then every member
     * {@link JpegCoverageCorpus} appends from {@link JpegCoverageCorpus#APPENDED} on. A splice never copies a
     * segment from one of them, so that adding a member moves no mutant of another; their own mutants are
     * made by the same rules as every other member's.
     */
    static final List<String> NO_SPLICE_SOURCE = noSpliceSource();

    /** The number of mutants of each kind per member, in the order they are made. */
    private static final int FLIPS = 2;
    private static final int OVERWRITES = 2;
    private static final int CUTS = 1;
    private static final int SPLICES = 2;

    private static final int SOS = 0xDA;
    private static final int EOI = 0xD9;

    private JpegMutationCorpus() {
    }

    record Mutant(String id, String member, byte[] bytes) {
    }

    private static List<String> noSpliceSource() {
        List<String> names = new ArrayList<>(List.of("cmyk-ids-cmyk-adobe0-32x24.jpg",
                "trailing-adobe0-sof1-2h2v-b12-46x47.jpg"));
        List<JpegCoverageCorpus.Member> members = JpegCoverageCorpus.MEMBERS;
        for (JpegCoverageCorpus.Member member : members.subList(JpegCoverageCorpus.APPENDED, members.size())) {
            names.add(member.name());
        }
        return List.copyOf(names);
    }

    /** Every mutant of every member of {@code corpus}, in corpus order; dropped ones included. */
    static List<Mutant> generate(Map<String, byte[]> corpus) {
        List<String> names = new ArrayList<>(corpus.keySet());
        names.removeAll(NO_SPLICE_SOURCE);
        List<Mutant> mutants = new ArrayList<>();
        for (String name : corpus.keySet()) {
            byte[] jpeg = corpus.get(name);
            SplitMix64 random = new SplitMix64(SEED ^ fnv1a(name));
            Structure structure = structure(jpeg);
            for (int i = 0; i < FLIPS; i++) {
                byte[] out = jpeg.clone();
                int at = position(random, jpeg.length, structure.headerEnd());
                out[at] ^= (byte) (1 << random.below(8));
                mutants.add(new Mutant(name + "/flip" + i, name, out));
            }
            for (int i = 0; i < OVERWRITES; i++) {
                byte[] out = jpeg.clone();
                int at = position(random, jpeg.length, structure.headerEnd());
                int count = 1 + random.below(4);
                for (int j = 0; j < count && at + j < out.length; j++) {
                    out[at + j] = (byte) random.next();
                }
                mutants.add(new Mutant(name + "/byte" + i, name, out));
            }
            for (int i = 0; i < CUTS; i++) {
                int keep = Math.max(2, position(random, jpeg.length, structure.headerEnd()));
                mutants.add(new Mutant(name + "/cut" + i, name, JpegTestSupport.truncate(jpeg, keep)));
            }
            for (int i = 0; i < SPLICES; i++) {
                mutants.add(new Mutant(name + "/splice" + i, name, splice(random, jpeg, structure, corpus, names)));
            }
        }
        return mutants;
    }

    /** Why a mutant is not part of the golden: {@code "size"}, {@code "unstable"}, or {@code null}. */
    static String dropReason(Mutant mutant) {
        if (!frameFits(mutant.bytes())) {
            return "size";
        }
        return UNSTABLE.contains(mutant.id()) ? "unstable" : null;
    }

    /**
     * What decoding {@code jpeg} at its natural size with a listener does, as one golden value: the first
     * 16 hex digits of the mutant's own SHA-256 (so a changed generator shows as such), then {@code ok},
     * the image type, the size and the SHA-256 of the pixels, or the throwable's class and message, and
     * finally every listener event, each one element of the list, as {@code events.*} of
     * {@code jpeg-goldens.txt} has them.
     */
    static String capture(byte[] jpeg) {
        List<String> parts = new ArrayList<>();
        parts.add(JpegTestSupport.sha256Hex(jpeg).substring(0, 16));
        RecordingListener listener = new RecordingListener();
        try {
            Decoded decoded = JpegTestSupport.decode(new ByteArrayInputStream(jpeg), JpegTestSupport.FULL, listener);
            parts.add("ok");
            parts.add(decoded.type() == null ? JpegGoldens.NULL : decoded.type().name());
            parts.add(decoded.width() + "x" + decoded.height());
            parts.add(JpegTestSupport.sha256Hex(decoded.pixels()));
        } catch (Throwable failure) {
            parts.add(failure.getClass().getName());
            parts.add(failure.getMessage() == null ? JpegGoldens.NULL : failure.getMessage());
        }
        parts.addAll(listener.events());
        return JpegGoldens.joinList(parts);
    }

    /** The listener events of a value {@link #capture} made: what follows the outcome. */
    static List<String> events(String captured) {
        List<String> parts = JpegGoldens.splitList(captured);
        int start = parts.size() > 1 && "ok".equals(parts.get(1)) ? 5 : 3;
        return parts.subList(Math.min(start, parts.size()), parts.size());
    }

    /** SHA-256 over every mutant's id and bytes, so that the golden pins the generator as a whole. */
    static String digest(List<Mutant> mutants) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (Mutant mutant : mutants) {
                digest.update(mutant.id().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(mutant.bytes());
            }
            return JpegTestSupport.hex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required of every JDK", e);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Mutations
    // ---------------------------------------------------------------------------------------------

    /** An offset below {@code headerEnd} for half of the draws, anywhere in the file for the other half. */
    private static int position(SplitMix64 random, int length, int headerEnd) {
        boolean inHeader = random.below(2) == 0;
        return random.below(inHeader ? headerEnd : length);
    }

    private static byte[] splice(SplitMix64 random, byte[] jpeg, Structure structure, Map<String, byte[]> corpus,
            List<String> names) {
        List<int[]> segments = structure.segments();
        int operation = random.below(4);
        if (segments.isEmpty() || operation == 2) {
            int[] markers = {0xD0, 0xD1, 0xD2, 0xD3, 0xD4, 0xD5, 0xD6, 0xD7, 0xD8, 0xD9, 0x01};
            int marker = markers[random.below(markers.length)];
            return insert(jpeg, position(random, jpeg.length, structure.headerEnd()),
                    new byte[] {(byte) 0xFF, (byte) marker});
        }
        if (operation == 1) {
            int[] segment = segments.get(random.below(segments.size()));
            byte[] out = new byte[jpeg.length - segment[1]];
            System.arraycopy(jpeg, 0, out, 0, segment[0]);
            System.arraycopy(jpeg, segment[0] + segment[1], out, segment[0], jpeg.length - segment[0] - segment[1]);
            return out;
        }
        byte[] source = jpeg;
        List<int[]> sourceSegments = segments;
        if (operation == 3) {
            source = corpus.get(names.get(random.below(names.size())));
            sourceSegments = structure(source).segments();
            if (sourceSegments.isEmpty()) {
                source = jpeg;
                sourceSegments = segments;
            }
        }
        int[] segment = sourceSegments.get(random.below(sourceSegments.size()));
        byte[] copy = new byte[segment[1]];
        System.arraycopy(source, segment[0], copy, 0, segment[1]);
        int[] at = segments.get(random.below(segments.size()));
        return insert(jpeg, at[0], copy);
    }

    private static byte[] insert(byte[] jpeg, int at, byte[] bytes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(jpeg.length + bytes.length);
        out.write(jpeg, 0, at);
        out.writeBytes(bytes);
        out.write(jpeg, at, jpeg.length - at);
        return out.toByteArray();
    }

    // ---------------------------------------------------------------------------------------------
    // Structure
    // ---------------------------------------------------------------------------------------------

    /**
     * The marker segments of a member, each as its offset and its length including the marker, found by
     * following the chain from the first marker after SOI and skipping each scan's entropy-coded data, and
     * the offset of the first entropy-coded byte. A chain that breaks ends the list.
     */
    private record Structure(List<int[]> segments, int headerEnd) {
    }

    private static Structure structure(byte[] jpeg) {
        List<int[]> segments = new ArrayList<>();
        int headerEnd = -1;
        int i = 2;
        while (i + 1 < jpeg.length && (jpeg[i] & 0xFF) == 0xFF) {
            int marker = jpeg[i + 1] & 0xFF;
            if (marker == 0xFF) {
                i++;
                continue;
            }
            if (marker == 0x01 || marker == 0xD8 || marker == EOI || (marker & 0xF8) == 0xD0) {
                segments.add(new int[] {i, 2});
                if (marker == EOI) {
                    break;
                }
                i += 2;
                continue;
            }
            if (i + 3 >= jpeg.length) {
                break;
            }
            int length = ((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF);
            if (length < 2 || i + 2 + length > jpeg.length) {
                break;
            }
            segments.add(new int[] {i, 2 + length});
            i += 2 + length;
            if (marker == SOS) {
                if (headerEnd < 0) {
                    headerEnd = i;
                }
                i = entropyEnd(jpeg, i);
            }
        }
        return new Structure(List.copyOf(segments), headerEnd > 0 ? headerEnd : jpeg.length);
    }

    /** The first marker after entropy-coded data starting at {@code at}: neither stuffing nor RSTn. */
    private static int entropyEnd(byte[] jpeg, int at) {
        int i = at;
        while (i + 1 < jpeg.length) {
            if ((jpeg[i] & 0xFF) == 0xFF) {
                int next = jpeg[i + 1] & 0xFF;
                if (next != 0x00 && next != 0xFF && (next & 0xF8) != 0xD0) {
                    return i;
                }
            }
            i++;
        }
        return jpeg.length;
    }

    /**
     * Whether every byte pair the decoder could read as a frame marker ({@code FF C0} to {@code FF CF},
     * except DHT, JPG and DAC) has its height and width inside the file and declares at most
     * {@link #MAX_PIXELS} pixels. Only the first frame header the marker reader meets counts in libjpeg,
     * but finding that one means reproducing its resynchronisation over damaged data; every candidate is
     * checked instead, which can only drop more.
     */
    static boolean frameFits(byte[] jpeg) {
        for (int i = 0; i + 1 < jpeg.length; i++) {
            int marker = jpeg[i + 1] & 0xFF;
            if ((jpeg[i] & 0xFF) != 0xFF || marker < 0xC0 || marker > 0xCF
                    || marker == 0xC4 || marker == 0xC8 || marker == 0xCC) {
                continue;
            }
            if (i + 8 >= jpeg.length) {
                return false;
            }
            long height = ((jpeg[i + 5] & 0xFF) << 8) | (jpeg[i + 6] & 0xFF);
            long width = ((jpeg[i + 7] & 0xFF) << 8) | (jpeg[i + 8] & 0xFF);
            if (width * height > MAX_PIXELS) {
                return false;
            }
        }
        return true;
    }

    /** FNV-1a, 64 bits, over the UTF-8 bytes of {@code text}. */
    private static long fnv1a(String text) {
        long hash = 0xCBF29CE484222325L;
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            hash ^= b & 0xFF;
            hash *= 0x100000001B3L;
        }
        return hash;
    }

    /** SplitMix64 (Steele, Lea and Flood, 2014), so the sequence is fixed by this code alone. */
    private static final class SplitMix64 {

        private long state;

        SplitMix64(long seed) {
            this.state = seed;
        }

        long next() {
            long z = (state += 0x9E3779B97F4A7C15L);
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        /** A value in {@code [0, bound)}; {@code bound} is positive. */
        int below(int bound) {
            return (int) Long.remainderUnsigned(next(), bound);
        }
    }
}
