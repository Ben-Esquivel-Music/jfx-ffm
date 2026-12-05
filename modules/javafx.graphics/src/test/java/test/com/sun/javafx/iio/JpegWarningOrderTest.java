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

import com.sun.javafx.iio.ImageLoadListener;
import com.sun.javafx.iio.ImageLoader;
import com.sun.javafx.iio.ImageMetadata;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import test.com.sun.javafx.iio.JpegTestSupport.RecordingListener;
import test.com.sun.javafx.iio.JpegTestSupport.Variant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins the order and content of the {@code ImageLoadListener} callbacks - metadata, warnings and
 * progress - that the decoder delivers, as the JNI decoder delivered them.
 * <p>
 * Warnings reach the listener from two unrelated places in the decoder, and only one of them is
 * libjpeg's: {@code IioDecoder.outputMessage} formats a real libjpeg message and passes it as a
 * string, while the source manager calls {@code emitWarning} directly when a read or a skip comes
 * back empty. A rewrite that keeps one route and loses the other still decodes every image in the
 * corpus correctly and still fails here, which is the point.
 * <p>
 * Note which warnings can be observed at all: {@code ImageStorage} - and this test - construct the
 * loader, which parses the header, and only then attach a listener. Any warning libjpeg emits while
 * reading the header is delivered to a loader with no listeners and is dropped. That is the shipped
 * behaviour of the API, so the recorded sequences start at {@code load}.
 */
public class JpegWarningOrderTest {

    private static JpegGoldens goldens;
    private static Map<String, byte[]> corpus;

    @BeforeAll
    static void loadCorpusAndGoldens() {
        goldens = JpegGoldens.load();
        corpus = JpegTestSupport.assembleCorpus(JpegGoldens.splitList(goldens.require("images")),
                JpegTestSupport::requireResource);
    }

    /**
     * The golden assertion: for every corpus member, the exact callback sequence the JNI build
     * delivered, in order, including the truncated file whose decode is the interesting one, and for
     * the merged-path members the sequence of every scaled decode as well.
     */
    @Test
    void everyCorpusMemberReportsTheCallbackSequenceTheJniBuildDid() {
        List<String> mismatches = new ArrayList<>();
        for (Map.Entry<String, byte[]> member : corpus.entrySet()) {
            for (Variant variant : JpegTestSupport.eventVariantsFor(member.getKey())) {
                String key = JpegTestSupport.eventsKey(member.getKey(), variant);
                List<String> expected = JpegGoldens.splitList(goldens.require(key));
                List<String> actual = record(member.getValue(), variant).events();
                if (!expected.equals(actual)) {
                    mismatches.add(key + ":\n      golden " + expected + "\n      now    " + actual);
                }
            }
        }
        if (!mismatches.isEmpty()) {
            fail("the listener callbacks no longer match the JNI build:\n  "
                    + String.join("\n  ", mismatches));
        }
    }

    /**
     * Only a member that is cut short or corrupt on purpose may warn. A member whose header surgery left
     * a size that does not match its entropy data decodes with "Corrupt JPEG data: N extraneous bytes
     * before marker" or a missing-EOI warning; this fails it here instead of letting the capture pin the
     * damage as a golden. Every variant is checked, because the scaled decodes run other code.
     * <p>
     * Warnings libjpeg raises while the loader reads the header reach no listener (see the class
     * comment), so they cannot be checked here.
     */
    @Test
    void noMemberWarnsExceptTheCutAndTruncatedOnes() {
        List<String> warned = new ArrayList<>();
        int checked = 0;
        for (Map.Entry<String, byte[]> member : corpus.entrySet()) {
            if (JpegTestSupport.mayWarn(member.getKey())) {
                continue;
            }
            for (Variant variant : JpegTestSupport.variantsFor(member.getKey())) {
                List<String> warnings = record(member.getValue(), variant).warnings();
                checked++;
                if (!warnings.isEmpty()) {
                    warned.add(member.getKey() + " at " + variant.name() + ": " + warnings);
                }
            }
        }
        assertTrue(checked > 0, "no corpus member was checked for warnings");
        if (!warned.isEmpty()) {
            fail("corpus members that are not cut short warned, so their headers do not describe their"
                    + " entropy data:\n  " + String.join("\n  ", warned));
        }
    }

    /**
     * The negative control of {@link #noMemberWarnsExceptTheCutAndTruncatedOnes}: the members that are
     * cut short or corrupt warn, with exactly these warnings at natural size.
     * <ul>
     * <li>Cut inside the entropy data, sequential or progressive: the source manager finds no more data
     *     and sends the missing-EOI warning ({@code null}, see
     *     {@link #truncatedStreamDeliversTheNullWarningTheCBuildSends}), then the Huffman decoder meets
     *     the EOI it supplied and warns of the premature end.</li>
     * <li>Cut right after {@code Ss}: {@code jdhuff.c:1429} rejects the {@code Se}, {@code Ah} and
     *     {@code Al} the decoder read from the supplied EOI when the decompression starts. The
     *     missing-EOI warning of that first read arrives while the header is read, before any listener
     *     is attached, and is dropped; the one recorded here comes from the entropy decoder's read.</li>
     * <li>All-one bits in the entropy data, a renumbered RSTn marker and bytes before the EOI: one
     *     warning each, from the Huffman decoder, the restart check and the marker reader. libjpeg passes
     *     on only the first warning of a decode, so the later ones a resynchronisation raises are not
     *     delivered.</li>
     * <li>An RSTn marker replaced by another code, an FF 00 among the bytes before the EOI, an AC refinement
     *     scan repeated and one with a Huffman value of the wrong size: again the first warning only, from
     *     the restart check, the marker reader and the progressive Huffman decoder.</li>
     * </ul>
     */
    @Test
    void theCutAndTruncatedMembersWarnExactlyAsExpected() {
        List<String> premature = Arrays.asList(null, "Corrupt JPEG data: premature end of data segment");
        Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put(JpegTestSupport.TRUNCATED, premature);
        for (JpegSmartScaleCorpus.Member member : JpegSmartScaleCorpus.MEMBERS) {
            switch (member.shape()) {
                case CUT_SOF1 -> expected.put(member.name(),
                        Arrays.asList("Invalid SOS parameters for sequential JPEG", null));
                case TRUNCATED_2H2V, TRUNCATED_2H1V -> expected.put(member.name(), premature);
                default -> {
                }
            }
        }
        expected.put("truncated-progressive-48x32.jpg", premature);
        expected.put("corrupt-huffman-64x48.jpg", List.of("Corrupt JPEG data: bad Huffman code"));
        expected.put("corrupt-rst-ycc-2h2v-dri2-50x34.jpg",
                List.of("Corrupt JPEG data: found marker 0xd5 instead of RST1"));
        expected.put("corrupt-extraneous-64x48.jpg",
                List.of("Corrupt JPEG data: 3 extraneous bytes before marker 0xd9"));
        expected.put("restart-next-ycc-2h2v-dri2-50x34.jpg",
                List.of("Corrupt JPEG data: found marker 0xd2 instead of RST1"));
        expected.put("restart-prior-ycc-2h2v-dri2-50x34.jpg",
                List.of("Corrupt JPEG data: found marker 0xd0 instead of RST1"));
        expected.put("restart-eoi-ycc-2h2v-dri2-50x34.jpg",
                List.of("Corrupt JPEG data: found marker 0xd9 instead of RST1"));
        expected.put("restart-code80-ycc-2h2v-dri2-50x34.jpg",
                List.of("Corrupt JPEG data: found marker 0x80 instead of RST1"));
        expected.put("corrupt-extraneous-ff00-64x48.jpg",
                List.of("Corrupt JPEG data: 5 extraneous bytes before marker 0xd9"));
        expected.put("progressive-refine-repeated-48x32.jpg",
                List.of("Inconsistent progression sequence for component 0 coefficient 1"));
        expected.put("progressive-refine-bad-code-48x32.jpg", List.of("Corrupt JPEG data: bad Huffman code"));
        Set<String> mayWarn = new TreeSet<>();
        for (String name : corpus.keySet()) {
            if (JpegTestSupport.mayWarn(name)) {
                mayWarn.add(name);
            }
        }
        assertEquals(new TreeSet<>(expected.keySet()), mayWarn,
                "the members allowed to warn are not those whose warnings are expected here");
        for (Map.Entry<String, List<String>> member : expected.entrySet()) {
            byte[] jpeg = corpus.get(member.getKey());
            assertNotNull(jpeg, () -> member.getKey() + " is not in the corpus");
            assertEquals(member.getValue(), record(jpeg, JpegTestSupport.FULL).warnings(),
                    () -> member.getKey() + " must warn exactly so");
        }
    }

    /**
     * A truncated JPEG - cut inside its entropy-coded data, before EOI - delivers at least one
     * warning whose message is {@code null}.
     * <p>
     * <b>This is a known bug, and it is pinned here on purpose rather than fixed.</b> When a read
     * came back empty, the JNI decoder's {@code imageio_fill_input_buffer} reported the missing EOI with
     * <pre>
     *     (*env)-&gt;CallVoidMethod(env, reader, JPEGImageLoader_emitWarningID, READ_NO_EOI);
     * </pre>
     * where {@code READ_NO_EOI} was {@code #define READ_NO_EOI 0} - an {@code int} pushed into a
     * varargs slot that {@code emitWarning(String)} reads as a reference. On x86-64 that argument
     * register is zero, so the listener was handed a null {@code String}; {@code imageio_skip_input_data}
     * did the same thing on an empty skip. Every JavaFX application that has ever listened for JPEG
     * warnings has received these nulls, and the source manager of the Java decoder
     * ({@code IioDecoder.fillInputBuffer} and {@code skipInputData}) sends the same null.
     * <p>
     * The goldens prove the decoder behaves as the JNI decoder did, so it has to reproduce this, null
     * and all. Fixing it here would mean the parity tests could no longer tell "the decoder is
     * faithful" apart from "the decoder is faithful and also changed this". The fix - passing a real
     * message such as the JDK's "Premature end of JPEG file" - is a one-line change to
     * {@code IioDecoder.warnNoEoi} and belongs in its own commit, with this assertion updated in the
     * same commit and the behaviour change called out in its message.
     */
    @Test
    void truncatedStreamDeliversTheNullWarningTheCBuildSends() {
        RecordingListener listener = new RecordingListener();
        Throwable failure = null;
        try {
            JpegTestSupport.decode(new ByteArrayInputStream(corpus.get(JpegTestSupport.TRUNCATED)),
                    JpegTestSupport.FULL, listener);
        } catch (Throwable thrown) {
            failure = thrown;
        }

        List<String> warnings = listener.warnings();
        assertFalse(warnings.isEmpty(),
                "a JPEG cut short before EOI must produce at least one warning; got none");
        assertTrue(warnings.contains(null), () -> "expected the null warning that"
                + " the source manager sends when a read comes back empty - see this test's"
                + " documentation for why the null is pinned rather than fixed - but the warnings"
                + " were " + warnings);

        // Whether the truncation also fails the load is captured, not assumed: the source manager
        // fabricates an EOI marker after the null warning, so the decode is expected to finish.
        String outcome = failure == null ? "ok" : failure.getClass().getName();
        assertEquals(goldens.require("decode." + JpegTestSupport.TRUNCATED + ".full.outcome"), outcome,
                () -> "the truncated decode ends differently than it did in the JNI build");
    }

    /**
     * The two warning routes differ in what a throwing listener can do, and the difference is the
     * JNI glue's, preserved on purpose. The missing-EOI warning - the {@code null} one - was raised by
     * the JNI source manager with a plain {@code ExceptionCheck} afterwards, so a listener that throws
     * on it aborts the decode: the source manager carries the exception out of libjpeg, and
     * {@code load} surfaces it as the cause of an {@code IOException} (it is unchecked, so {@code load}
     * wraps it). The decode never reaches the end of the image.
     */
    @Test
    void aListenerThrowingOnTheNullWarningAbortsTheDecode() {
        byte[] truncated = corpus.get(JpegTestSupport.TRUNCATED);
        ThrowingListener listener = new ThrowingListener(true);

        IOException thrown = assertThrows(IOException.class,
                () -> JpegTestSupport.decode(new ByteArrayInputStream(truncated), JpegTestSupport.FULL,
                        listener),
                "a listener throwing on the missing-EOI warning must abort the decode");
        assertSame(listener.failure, thrown.getCause(), () -> "load must carry the listener's own"
                + " exception as the cause, but the cause was " + thrown.getCause());
        assertTrue(listener.threw, "the listener must have been handed the null warning");
        assertFalse(listener.progress.contains(100.0f), () -> "an aborted decode must not report"
                + " 100%, but progress was " + listener.progress);
    }

    /**
     * A libjpeg-formatted warning - "Corrupt JPEG data: premature end of data segment", which follows
     * the {@code null} one on the truncated file - went through the JNI glue's
     * {@code checkAndClearException}, which cleared and dropped whatever the listener threw.
     * {@code IioDecoder.outputMessage} swallows the same way, so the decode carries on to 100% as if
     * the listener had returned normally. The asymmetry is the shipped behaviour:
     * pinned, not fixed.
     */
    @Test
    void aListenerThrowingOnALibjpegWarningIsIgnored() {
        byte[] truncated = corpus.get(JpegTestSupport.TRUNCATED);
        ThrowingListener listener = new ThrowingListener(false);

        assertDoesNotThrow(() -> JpegTestSupport.decode(new ByteArrayInputStream(truncated),
                JpegTestSupport.FULL, listener),
                "a listener throwing on a libjpeg warning must not abort the decode");
        assertTrue(listener.threw, "the listener must have been handed a libjpeg warning and thrown");
        assertEquals(100.0f, listener.progress.get(listener.progress.size() - 1).floatValue(),
                () -> "the decode must run to completion regardless, but progress was "
                        + listener.progress);
    }

    /**
     * Derived invariant, independent of any golden: progress is reported as whole multiples of five,
     * strictly increasing, starting at 0 and finishing at exactly 100.
     * <p>
     * The shape comes from {@code ImageLoaderImpl.updateImageProgress}, which drops every value that
     * is not a multiple of {@code ImageTools.PROGRESS_INTERVAL} or that repeats the last one, and
     * from {@code decompressIndirect}, which reports the scanline count before each row and then
     * reports the full height once the loop ends. A rewrite that reports raw percentages, reports
     * from a different thread, or forgets the final call would still decode correct pixels and would
     * still be visible to every application with a progress bar.
     */
    @Test
    void progressIsAscendingMultiplesOfFiveEndingAtOneHundred() {
        for (Map.Entry<String, byte[]> member : corpus.entrySet()) {
            if (!"ok".equals(goldens.get("decode." + member.getKey() + ".full.outcome"))) {
                continue; // Captured as a failure; the failure is asserted by JpegDecodeParityTest.
            }
            List<Float> progress = record(member.getValue(), JpegTestSupport.FULL).progress();
            assertFalse(progress.isEmpty(),
                    () -> member.getKey() + ": a successful decode reported no progress at all");
            assertEquals(0.0f, progress.get(0).floatValue(),
                    () -> member.getKey() + ": progress must start at 0, was " + progress);
            assertEquals(100.0f, progress.get(progress.size() - 1).floatValue(),
                    () -> member.getKey() + ": progress must finish at 100, was " + progress);
            for (int i = 0; i < progress.size(); i++) {
                float value = progress.get(i);
                assertEquals(0.0f, value % 5.0f,
                        () -> member.getKey() + ": " + value + " is not a multiple of 5, was "
                                + progress);
                if (i > 0) {
                    assertTrue(value > progress.get(i - 1),
                            () -> member.getKey() + ": progress went backwards or repeated: "
                                    + progress);
                }
            }
        }
    }

    /**
     * Derived invariant: metadata arrives exactly once, before anything else. {@code load} publishes
     * it before it touches the decoder, so a listener can size a buffer from it; a
     * rewrite that moves the call after {@code startDecompression} would break that without changing
     * a pixel.
     */
    @Test
    void metadataArrivesExactlyOnceAndFirst() {
        for (Map.Entry<String, byte[]> member : corpus.entrySet()) {
            if (!"ok".equals(goldens.get("decode." + member.getKey() + ".full.outcome"))) {
                continue;
            }
            RecordingListener listener = record(member.getValue(), JpegTestSupport.FULL);
            List<String> events = listener.events();
            assertEquals(1, listener.metadata().size(),
                    () -> member.getKey() + ": metadata must be delivered exactly once, events were "
                            + events);
            assertEquals("META", events.get(0),
                    () -> member.getKey() + ": metadata must be the first callback, events were "
                            + events);
        }
    }

    /** One decode with a listener attached; failures are the caller's business. */
    private static RecordingListener record(byte[] jpeg, Variant variant) {
        RecordingListener listener = new RecordingListener();
        try {
            JpegTestSupport.decode(new ByteArrayInputStream(jpeg), variant, listener);
        } catch (Throwable expected) {
            // Some corpus members are captured as failures; this method records what arrived first.
        }
        return listener;
    }

    /**
     * Throws {@link #failure} from the first warning whose message is {@code null} ({@code onNull}) or
     * is not ({@code !onNull}), and records progress so a test can tell how far the decode got.
     */
    private static final class ThrowingListener implements ImageLoadListener {

        private final boolean onNull;
        final RuntimeException failure = new IllegalStateException("listener refused the warning");
        final List<Float> progress = new ArrayList<>();
        boolean threw;

        ThrowingListener(boolean onNull) {
            this.onNull = onNull;
        }

        @Override
        public void imageLoadProgress(ImageLoader loader, float percentageComplete) {
            progress.add(percentageComplete);
        }

        @Override
        public void imageLoadWarning(ImageLoader loader, String message) {
            if ((message == null) == onNull) {
                threw = true;
                throw failure;
            }
        }

        @Override
        public void imageLoadMetaData(ImageLoader loader, ImageMetadata metadata) {
        }
    }
}
