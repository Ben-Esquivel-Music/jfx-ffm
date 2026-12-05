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

import com.sun.javafx.iio.ImageLoader;
import com.sun.javafx.iio.jpeg.ijg.IjgShim;
import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Pins when the Java decoder takes off-heap memory for the whole-image coefficient arrays of a multi-scan
 * file: an array's backing is allocated, whole and once, when its window is flushed for the first time.
 * libjpeg only reserves the arrays when it realizes them and touches a row at its first access, so a file
 * that fails before any coefficient row is used costs the C almost nothing; the Java decoder must not write
 * the whole array there either. The decodes run in an arena of the test's that counts, or refuses, every
 * allocation. It also pins that a warm decode allocates no Huffman scratch arrays per table on the Java heap.
 */
public class JpegCoefficientMemoryTest {

    /** {@code SIZEOF(JBLOCK)}: 64 coefficients of 2 bytes. */
    private static final long BLOCK_BYTES = 128;

    /**
     * What libjpeg's {@code start_pass_huff_decoder} raises for the first scan of the huge frame, a DC scan
     * that claims the AC band; the C loader of commit 696152852542 ended with this text for the same bytes.
     */
    private static final String BAD_SCAN_MESSAGE = "Invalid progressive parameters Ss=0 Se=63 Ah=0 Al=1";

    /** What libjpeg raises for a chunk of {@code alloc_barray} that the system cannot provide. */
    private static final String ARRAY_MEMORY_MESSAGE = "Insufficient memory (case 4)";

    /**
     * A progressive 9x9 file with 1x1 blocks: luma sampled 2x2, chroma 1x1. Luma is 9 x 9 blocks, rounded up
     * to its sampling factors, 10 rows of 10; each chroma array 5 rows of 5. A progressive array keeps three
     * times its vertical sampling factor in the window (6 and 3 rows), so every window moves.
     */
    private static final String MOVING_WINDOW = "ijg-b1-ycc-2x2-prog-9x9.jpg";
    private static final List<Long> MOVING_WINDOW_ARRAYS = List.of(10 * 10 * BLOCK_BYTES, 5 * 5 * BLOCK_BYTES,
            5 * 5 * BLOCK_BYTES);

    /** The JDK writer's 2x2 progressive 48x32: luma 4 rows, chroma 2 rows, both within their windows. */
    private static final String STILL_WINDOW = JpegTestSupport.PROGRESSIVE;

    /** A progressive 64x50 file with 10 DHT segments, whose scans build a Huffman decoding table 11 times. */
    private static final String MANY_TABLES = "sof2-pseudo-sos-2h2v-b16-64x50.jpg";

    private static final int WARM_UP_DECODES = 3;

    /**
     * The bytes one warm decode of {@link #MANY_TABLES} through the loader may allocate on the test thread:
     * 48,208 measured on Windows and Linux with JDK 27 (the decoder's tables and work arrays, the 9,600-byte
     * output and the loader's objects) plus 5,000 of headroom. Scratch arrays allocated per table build
     * (2 x 1,040 bytes, 11 builds) or per DHT segment (80 + 1,040 bytes, 10 segments) exceed it.
     */
    private static final long WARM_DECODE_BYTES_BOUND = 48_208 + 5_000;

    private static JpegGoldens goldens;

    @BeforeAll
    static void loadGoldens() {
        goldens = JpegGoldens.load();
    }

    /**
     * A 16384x16384 one-component progressive frame whose first scan header is invalid ends with libjpeg's
     * message before any coefficient row is used, and its 512 MiB array takes no memory.
     */
    @Test
    void aFileThatFailsBeforeAnyRowIsUsedTakesNoArrayMemory() {
        byte[] jpeg = JpegCoverageCorpus.hugeFrameWithBadFirstScan();
        System.out.println("huge frame with a bad first scan: " + jpeg.length + " bytes, sha256 "
                + JpegTestSupport.sha256Hex(jpeg));

        try (CountingArena arena = new CountingArena()) {
            IjgShim.Decoded decoded = IjgShim.decode(jpeg, arena);

            assertEquals(List.of(), arena.allocations(), "bytes of each allocation in the decode's arena");
            assertNull(decoded.pixels(), "pixels of a decode that must fail");
            assertNotNull(decoded.failure(), "the exception the decode ended with");
            assertEquals(IOException.class, decoded.failure().getClass());
            assertEquals(BAD_SCAN_MESSAGE, decoded.failure().getMessage());
            assertEquals(List.of(), decoded.warnings());
        }
    }

    /** Every array whose window moves is allocated once, at its full size, and the pixels are the golden's. */
    @Test
    void eachArrayWhoseWindowMovesIsAllocatedOnceWhole() {
        try (CountingArena arena = new CountingArena()) {
            IjgShim.Decoded decoded = IjgShim.decode(JpegTestSupport.requireResource(MOVING_WINDOW), arena);

            assertMatchesGolden(MOVING_WINDOW, decoded);
            assertEquals(sorted(MOVING_WINDOW_ARRAYS), sorted(arena.allocations()),
                    "bytes of each allocation in the decode's arena");
        }
    }

    /** An array that fits its window is never flushed and takes no memory; the pixels are the golden's. */
    @Test
    void anArrayWhoseWindowNeverMovesTakesNoArrayMemory() {
        try (CountingArena arena = new CountingArena()) {
            IjgShim.Decoded decoded = IjgShim.decode(JpegTestSupport.requireResource(STILL_WINDOW), arena);

            assertMatchesGolden(STILL_WINDOW, decoded);
            assertEquals(List.of(), arena.allocations(), "bytes of each allocation in the decode's arena");
        }
    }

    /**
     * A backing the system cannot provide at the first flush of a moving window ends the decode with libjpeg's
     * message for a failed array chunk, an {@code IOException} rather than the {@code OutOfMemoryError} of the
     * allocation.
     */
    @Test
    void aBackingThatCannotBeAllocatedEndsTheDecodeAsAFailedArrayChunk() {
        try (RefusingArena arena = new RefusingArena()) {
            IjgShim.Decoded decoded = IjgShim.decode(JpegTestSupport.requireResource(MOVING_WINDOW), arena);

            assertEquals(1, arena.refused(), "allocations the arena refused");
            assertNull(decoded.pixels(), "pixels of a decode that must fail");
            assertNotNull(decoded.failure(), "the exception the decode ended with");
            assertEquals(IOException.class, decoded.failure().getClass());
            assertEquals(ARRAY_MEMORY_MESSAGE, decoded.failure().getMessage());
        }
    }

    /**
     * A warm decode allocates no scratch arrays per DHT segment or per Huffman table build: the decoder keeps
     * them, so the bytes the test thread allocates for one decode stay below the bound.
     */
    @Test
    void aWarmDecodeAllocatesNoHuffmanScratchPerTable() throws IOException {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(threads.isThreadAllocatedMemorySupported(), "no per-thread allocation counter in this JVM");
        threads.setThreadAllocatedMemoryEnabled(true);
        byte[] jpeg = JpegTestSupport.requireResource(MANY_TABLES);
        for (int i = 0; i < WARM_UP_DECODES; i++) {
            decodeThroughLoader(jpeg);
        }

        long before = threads.getCurrentThreadAllocatedBytes();
        decodeThroughLoader(jpeg);
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        System.out.println(MANY_TABLES + ": " + allocated + " bytes allocated by a warm decode");
        assertTrue(allocated <= WARM_DECODE_BYTES_BOUND, allocated + " bytes allocated by a warm decode of "
                + MANY_TABLES + ", more than " + WARM_DECODE_BYTES_BOUND);
    }

    private static void assertMatchesGolden(String member, IjgShim.Decoded decoded) {
        String prefix = "decode." + member + ".full.";
        assertNull(decoded.failure(), member + ": the decode failed");
        assertEquals("ok", goldens.require(prefix + "outcome"), member);
        assertEquals(goldens.require(prefix + "width"), Integer.toString(decoded.width()), member + " width");
        assertEquals(goldens.require(prefix + "height"), Integer.toString(decoded.height()), member + " height");
        assertEquals(goldens.require(prefix + "stride"), Integer.toString(decoded.width() * decoded.components()),
                member + " stride");
        assertEquals(goldens.require(prefix + "length"), Integer.toString(decoded.pixels().length),
                member + " length");
        assertEquals(goldens.require(prefix + "sha256"), JpegTestSupport.sha256Hex(decoded.pixels()),
                member + " pixels");

        List<String> goldenWarnings = new ArrayList<>();
        for (String event : JpegGoldens.splitList(goldens.require("events." + member))) {
            if (event.startsWith("W:")) {
                goldenWarnings.add(event);
            }
        }
        List<String> warnings = new ArrayList<>();
        for (String warning : decoded.warnings()) {
            warnings.add("W:" + (warning == null ? JpegGoldens.NULL : warning));
        }
        assertEquals(goldenWarnings, warnings, member + " warnings");
    }

    private static void decodeThroughLoader(byte[] jpeg) throws IOException {
        ImageLoader loader = JpegTestSupport.newLoader(jpeg);
        try {
            assertNotNull(loader.load(0, 0, 0, true, true, 1, 1), "frame of a valid file");
        } finally {
            loader.dispose();
        }
    }

    private static List<Long> sorted(List<Long> sizes) {
        List<Long> copy = new ArrayList<>(sizes);
        copy.sort(null);
        return copy;
    }

    /** A confined arena that records the size of every allocation made from it. */
    private static final class CountingArena implements Arena {
        private final Arena delegate = Arena.ofConfined();
        private final List<Long> allocations = new ArrayList<>();

        @Override
        public MemorySegment allocate(long byteSize, long byteAlignment) {
            allocations.add(byteSize);
            return delegate.allocate(byteSize, byteAlignment);
        }

        @Override
        public MemorySegment.Scope scope() {
            return delegate.scope();
        }

        @Override
        public void close() {
            delegate.close();
        }

        List<Long> allocations() {
            return List.copyOf(allocations);
        }
    }

    /** A confined arena whose every allocation fails as the system's would when it has no memory left. */
    private static final class RefusingArena implements Arena {
        private final Arena delegate = Arena.ofConfined();
        private int refused;

        @Override
        public MemorySegment allocate(long byteSize, long byteAlignment) {
            refused++;
            throw new OutOfMemoryError("refused " + byteSize + " bytes");
        }

        @Override
        public MemorySegment.Scope scope() {
            return delegate.scope();
        }

        @Override
        public void close() {
            delegate.close();
        }

        int refused() {
            return refused;
        }
    }
}
