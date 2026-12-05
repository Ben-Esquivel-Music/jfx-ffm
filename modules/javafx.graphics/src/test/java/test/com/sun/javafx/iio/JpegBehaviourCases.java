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

import com.sun.javafx.iio.ImageFrame;
import com.sun.javafx.iio.ImageLoadListener;
import com.sun.javafx.iio.ImageLoader;
import com.sun.javafx.iio.ImageMetadata;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import test.com.sun.javafx.iio.JpegMutationCorpus.Mutant;
import test.com.sun.javafx.iio.JpegTestSupport.Decoded;
import test.com.sun.javafx.iio.JpegTestSupport.LoaderFactory;
import test.com.sun.javafx.iio.JpegTestSupport.RecordingListener;
import test.com.sun.javafx.iio.JpegTestSupport.Variant;

/**
 * The decode cases beyond the corpus goldens, and the one piece of code that runs a case and reduces it to what is
 * compared. {@code JpegBehaviourGoldenTest} runs the cases that neither {@code jpeg-goldens.txt} nor
 * {@code jpeg-mutation-goldens.txt} records with the loader of {@link JpegTestSupport#newLoader} and compares the
 * {@link Observation#golden() golden value} with the one captured from the C decoder. The golden value is a
 * function of the {@link Observation#line() line}, everything the case observed, which a capture compares between
 * two runs of the case and a mismatch prints in full.
 * <p>
 * Every case reads through a {@link TracingStream}, which records each call the decoder makes on it.
 */
final class JpegBehaviourCases {

    /** One {@code STREAMBUF_SIZE} fill of the decoder. */
    private static final int ONE_BUFFER = 4096;

    /** The largest count a seeded short read serves; below one {@code STREAMBUF_SIZE} fill. */
    private static final int SHORT_READ_LIMIT = 600;
    private static final long SHORT_READ_SEED = 0x5348525452454144L;

    /** Hex digits of the SHA-256 that a golden value keeps of the events and of the stream calls. */
    private static final int DIGEST_DIGITS = 16;

    /** The variant name of a decode at the natural size. */
    static final String NATURAL = JpegTestSupport.FULL.name();

    private JpegBehaviourCases() {
    }

    // ---------------------------------------------------------------------------------------------
    // Cases
    // ---------------------------------------------------------------------------------------------

    /**
     * What one case did with one loader: how it ended (a decode's image type and geometry, or the exception), the
     * SHA-256 of the pixels ({@code -} when there are none), the listener events in order and the stream calls,
     * collapsed as {@link TracingStream#trace()} writes them, with their count.
     */
    record Observation(String outcome, String pixels, List<String> events, String calls, int callCount) {

        /** Everything observed; a capture compares two runs of a case by this. */
        String line() {
            return outcome + " | pixels " + pixels + " | events " + events + " | " + calls;
        }

        /**
         * The value a golden keeps: the outcome and the pixels as they are, the events and the stream calls as
         * their count and the first 16 hex digits of their SHA-256.
         */
        String golden() {
            return outcome + " | pixels " + pixels + " | events " + digest(events.size(), JpegGoldens.joinList(events))
                    + " | stream " + digest(callCount, calls);
        }

        private static String digest(int count, String text) {
            return count == 0 ? "0" : count + " "
                    + JpegTestSupport.sha256Hex(text.getBytes(StandardCharsets.UTF_8)).substring(0, DIGEST_DIGITS);
        }
    }

    /** One scenario run with one loader. */
    @FunctionalInterface
    interface Run {
        Observation run(LoaderFactory factory);
    }

    /** One case: its golden key, the input, the variant and the scenario it names, and how to run it. */
    record Case(String key, String input, String variant, String scenario, Run run) {
    }

    /**
     * The cases of one kind, with what they cover ({@code what}), how they break down ({@code breakdown}) and,
     * when a part of them compared nothing, what that part is ({@code missing}); {@code null} otherwise.
     */
    record CaseSet(String kind, List<Case> cases, String what, String breakdown, String missing) {
    }

    /**
     * Every corpus member at its natural size through three whole-stream behaviours: one byte per read, seeded
     * short reads of 1 to 600 bytes, and the end of the stream halfway into the entropy-coded data of its first
     * scan. A member with no scan has no entropy-coded data to cut, and takes the first two behaviours only.
     */
    static CaseSet wholeStreamCases(Map<String, byte[]> corpus) {
        List<Case> cases = new ArrayList<>();
        int oneByte = 0;
        int seeded = 0;
        int cut = 0;
        int noScan = 0;
        for (Map.Entry<String, byte[]> member : corpus.entrySet()) {
            byte[] jpeg = member.getValue();
            Behaviour single = Behaviour.whole("oneBytePerRead").withReadLimit(1);
            cases.add(wholeStream(member.getKey(), jpeg, single));
            oneByte++;
            Behaviour shortReads = Behaviour.whole("seededShortReads")
                    .withSeededReads(SHORT_READ_LIMIT, SHORT_READ_SEED ^ member.getKey().hashCode());
            cases.add(wholeStream(member.getKey(), jpeg, shortReads));
            seeded++;
            int entropy;
            try {
                entropy = JpegTestSupport.startOfScan(jpeg);
            } catch (IllegalArgumentException noEntropyData) {
                noScan++;
                continue;
            }
            if (entropy >= jpeg.length) {
                noScan++;
                continue;
            }
            cases.add(wholeStream(member.getKey(), jpeg, Behaviour.whole("endInEntropyData")
                    .withCutAt(entropy + (jpeg.length - entropy) / 2, -1, false)));
            cut++;
        }
        String breakdown = oneByte + " one byte per read, " + seeded + " seeded short reads, " + cut
                + " ends inside the entropy-coded data, " + noScan + " members without entropy-coded data to cut";
        String missing = oneByte > 0 && seeded > 0 && cut > 0 ? null : "a whole-stream behaviour compared nothing";
        return new CaseSet("whole-stream behaviours", cases, corpus.size() + " members under 3 stream behaviours",
                breakdown, missing);
    }

    private static Case wholeStream(String member, byte[] jpeg, Behaviour behaviour) {
        return new Case("whole." + member + "." + behaviour.name(), member, NATURAL, behaviour.name(),
                factory -> decode(jpeg, behaviour, JpegTestSupport.FULL, factory));
    }

    /**
     * Every mutant the mutation corpus keeps, with a listener: at its natural size, and at 1/2, 1/4 and 1/8 of the
     * size its own frame header declares wherever that size has at least as many pixels each way as the
     * denominator, requested as {@link JpegTestSupport#variantsFor} requests the corpus members' scales. A mutant
     * whose frame header the marker reader never reaches has no declared size to scale, and is decoded at its
     * natural size only.
     */
    static CaseSet mutantCases(List<Mutant> mutants) {
        List<Case> cases = new ArrayList<>();
        int kept = 0;
        int scaled = 0;
        int unscalable = 0;
        int tooSmall = 0;
        for (Mutant mutant : mutants) {
            if (JpegMutationCorpus.dropReason(mutant) != null) {
                continue;
            }
            kept++;
            byte[] jpeg = mutant.bytes();
            cases.add(new Case("mutant." + mutant.id() + "." + NATURAL, mutant.id(), NATURAL, "plain",
                    factory -> decode(jpeg, Behaviour.whole("plain"), JpegTestSupport.FULL, factory)));
            int[] size = frameSize(jpeg);
            if (size == null) {
                unscalable++;
                continue;
            }
            for (int denominator : JpegSmartScaleCorpus.DENOMINATORS) {
                if (size[0] < denominator || size[1] < denominator) {
                    tooSmall++;
                    continue;
                }
                Variant variant = new Variant("scale1of" + denominator, size[0] / denominator,
                        size[1] / denominator, false, true);
                scaled++;
                cases.add(new Case("mutant." + mutant.id() + "." + variant.name(), mutant.id(), variant.name(),
                        "plain", factory -> decode(jpeg, Behaviour.whole("plain"), variant, factory)));
            }
        }
        String breakdown = kept + " kept at natural size, " + scaled + " scaled decodes, " + unscalable
                + " mutants without a frame header to scale, " + tooSmall + " scales below one pixel skipped";
        return new CaseSet("mutants", cases, kept + " mutants at natural size and " + scaled + " at 1/2, 1/4 or 1/8",
                breakdown, scaled > 0 ? null : "no mutant was decoded at a reduced scale");
    }

    /**
     * The streams of {@code JpegStreamCallbackTest}: short, empty, ending, throwing and overstating reads, short,
     * empty and throwing skips, each at the point that test puts it, the two progressive cuts included.
     */
    static CaseSet streamCases() {
        Map<String, byte[]> fixtures = generatedFixtures();
        byte[] fixture = fixtures.get("stream-fixture");
        byte[] withComment = fixtures.get("stream-fixture-with-comment");
        byte[] betweenScans = fixtures.get("stream-progressive-comment-between-scans");
        byte[] progressive = fixtures.get("stream-progressive");
        int progressiveCut = JpegTestSupport.startOfScan(progressive) + ONE_BUFFER;

        Map<String, StreamCase> scenarios = new LinkedHashMap<>();
        scenarios.put("wellBehaved", new StreamCase(fixture, Behaviour.whole("wellBehaved")));
        scenarios.put("shortReads", new StreamCase(fixture, Behaviour.whole("shortReads").withReadLimit(7)));
        scenarios.put("zeroReadAfterOneBuffer", new StreamCase(fixture,
                Behaviour.whole("zeroReadAfterOneBuffer").withCutAt(ONE_BUFFER, 0, false)));
        scenarios.put("endOfStreamAfterOneBuffer", new StreamCase(fixture,
                Behaviour.whole("endOfStreamAfterOneBuffer").withCutAt(ONE_BUFFER, -1, false)));
        scenarios.put("throwingReadAfterOneBuffer", new StreamCase(fixture,
                Behaviour.whole("throwingReadAfterOneBuffer").withCutAt(ONE_BUFFER, 0, true)));
        scenarios.put("throwingFirstRead", new StreamCase(fixture,
                Behaviour.whole("throwingFirstRead").withCutAt(0, 0, true)));
        scenarios.put("progressiveReference", new StreamCase(progressive, Behaviour.whole("progressiveReference")));
        scenarios.put("throwingReadInStartDecompression", new StreamCase(progressive,
                Behaviour.whole("throwingReadInStartDecompression").withCutAt(progressiveCut, 0, true)));
        scenarios.put("commentReference", new StreamCase(withComment, Behaviour.whole("commentReference")));
        scenarios.put("shortSkip", new StreamCase(withComment, Behaviour.whole("shortSkip").withSkipLimit(100)));
        scenarios.put("zeroSkipInTheHeader", new StreamCase(withComment,
                Behaviour.whole("zeroSkipInTheHeader").withZeroSkip()));
        scenarios.put("throwingSkip", new StreamCase(withComment, Behaviour.whole("throwingSkip").withThrowingSkip()));
        scenarios.put("skipBetweenScans", new StreamCase(betweenScans, Behaviour.whole("skipBetweenScans")));
        scenarios.put("zeroSkipBetweenScans", new StreamCase(betweenScans,
                Behaviour.whole("zeroSkipBetweenScans").withZeroSkip()));
        scenarios.put("overstatedCount", new StreamCase(fixture,
                Behaviour.whole("overstatedCount").withOverstatedCount()));

        List<Case> cases = new ArrayList<>();
        for (Map.Entry<String, StreamCase> scenario : scenarios.entrySet()) {
            StreamCase c = scenario.getValue();
            cases.add(new Case("stream." + scenario.getKey(), scenario.getKey(), NATURAL, scenario.getKey(),
                    factory -> decode(c.jpeg(), c.behaviour(), JpegTestSupport.FULL, factory)));
        }
        String what = cases.size() + " stream scenarios";
        return new CaseSet("streams", cases, what, what, cases.isEmpty() ? "no stream scenario" : null);
    }

    /**
     * The listener scenarios of {@code JpegWarningOrderTest} (a listener that throws on the missing-EOI warning
     * aborts, one that throws on a libjpeg warning is ignored) and the lifecycle of {@code JpegLifecycleTest}
     * (dispose without and after a load, a second load, a load after dispose, another image index, and a
     * recursive load from the metadata and from the progress callback).
     */
    static CaseSet listenerCases(Map<String, byte[]> corpus) {
        byte[] truncated = corpus.get(JpegTestSupport.TRUNCATED);
        byte[] fixture = generatedFixtures().get("lifecycle-fixture");

        Map<String, Run> scenarios = new LinkedHashMap<>();
        scenarios.put("aListenerThrowingOnTheNullWarningAbortsTheDecode", factory -> throwingListener(truncated,
                true, factory));
        scenarios.put("aListenerThrowingOnALibjpegWarningIsIgnored", factory -> throwingListener(truncated, false,
                factory));
        scenarios.put("disposeWithoutLoad", factory -> lifecycle(fixture, factory, (loader, log) -> {
            log.add(attempt(loader::dispose));
            log.add(attempt(loader::dispose));
        }));
        scenarios.put("disposeAfterALoad", factory -> lifecycle(fixture, factory, (loader, log) -> {
            log.add(load(loader, 0, null));
            log.add(attempt(loader::dispose));
        }));
        scenarios.put("aSecondLoad", factory -> lifecycle(fixture, factory, (loader, log) -> {
            log.add(load(loader, 0, null));
            log.add(load(loader, 0, null));
            log.add(attempt(loader::dispose));
        }));
        scenarios.put("aLoadAfterDispose", factory -> lifecycle(fixture, factory, (loader, log) -> {
            log.add(attempt(loader::dispose));
            log.add(load(loader, 0, null));
            log.add(attempt(loader::dispose));
        }));
        scenarios.put("aSecondImageIndex", factory -> lifecycle(fixture, factory, (loader, log) -> {
            log.add(load(loader, 1, null));
            log.add(load(loader, 0, null));
            log.add(attempt(loader::dispose));
        }));
        scenarios.put("aRecursiveLoadFromTheMetadataCallback", factory -> lifecycle(fixture, factory,
                (loader, log) -> log.add(load(loader, 0, new ReentrantListener(true)))));
        scenarios.put("aRecursiveLoadFromTheProgressCallback", factory -> lifecycle(fixture, factory,
                (loader, log) -> {
                    log.add(load(loader, 0, new ReentrantListener(false)));
                    log.add(attempt(loader::dispose));
                }));

        List<Case> cases = new ArrayList<>();
        for (Map.Entry<String, Run> scenario : scenarios.entrySet()) {
            String input = scenario.getKey().startsWith("aListener") ? JpegTestSupport.TRUNCATED : "lifecycle";
            cases.add(new Case("listener." + scenario.getKey(), input, NATURAL, scenario.getKey(),
                    scenario.getValue()));
        }
        String what = cases.size() + " listener and lifecycle scenarios";
        return new CaseSet("listeners", cases, what, what, cases.isEmpty() ? "no listener scenario" : null);
    }

    // ---------------------------------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------------------------------

    /**
     * The fixtures of {@code JpegStreamCallbackTest}: a sequential and a progressive image of high-entropy noise
     * that span several buffer fills, the first with an 8 KB comment before its frame header and the second
     * with one between its first two scans.
     */
    private static Map<String, byte[]> streamFixtures() {
        byte[] fixture = JpegTestSupport.writeJpeg(JpegTestSupport.noisePattern(160, 120, 20260101L), 0.95f, false);
        byte[] progressive = JpegTestSupport.writeJpeg(JpegTestSupport.noisePattern(160, 120, 20260103L), 0.95f,
                true);
        Map<String, byte[]> fixtures = new LinkedHashMap<>();
        fixtures.put("stream-fixture", fixture);
        fixtures.put("stream-fixture-with-comment", JpegTestSupport.insertAfterFirstSegment(fixture,
                JpegTestSupport.commentSegment(2 * ONE_BUFFER)));
        fixtures.put("stream-progressive-comment-between-scans", insertBeforeSecondScan(progressive,
                JpegTestSupport.commentSegment(2 * ONE_BUFFER)));
        return fixtures;
    }

    /**
     * Every input the cases make with the JDK's JPEG writer at run time rather than read from the corpus: the
     * {@link #streamFixtures()}, the progressive image the stream scenarios cut, and the image of the lifecycle
     * scenarios.
     */
    static Map<String, byte[]> generatedFixtures() {
        Map<String, byte[]> fixtures = new LinkedHashMap<>(streamFixtures());
        fixtures.put("stream-progressive", JpegTestSupport.writeJpeg(
                JpegTestSupport.noisePattern(160, 120, 20260102L), 0.95f, true));
        fixtures.put("lifecycle-fixture", JpegTestSupport.writeJpeg(JpegTestSupport.rgbPattern(64, 48),
                JpegTestSupport.QUALITY, false));
        return fixtures;
    }

    /**
     * Inserts {@code segment} at the first marker after the first scan's entropy-coded data, as
     * {@code JpegStreamCallbackTest} does: {@code FF 00} is a stuffed byte, {@code FF D0..D7} a restart marker,
     * {@code FF FF} fill.
     */
    private static byte[] insertBeforeSecondScan(byte[] jpeg, byte[] segment) {
        int at = JpegTestSupport.startOfScan(jpeg);
        while (at + 1 < jpeg.length) {
            int next = jpeg[at + 1] & 0xFF;
            if ((jpeg[at] & 0xFF) == 0xFF && next != 0x00 && next != 0xFF && !(next >= 0xD0 && next <= 0xD7)) {
                break;
            }
            at++;
        }
        if (at + 1 >= jpeg.length || (jpeg[at + 1] & 0xFF) == 0xD9) {
            throw new IllegalArgumentException("the progressive fixture has no second scan");
        }
        byte[] out = new byte[jpeg.length + segment.length];
        System.arraycopy(jpeg, 0, out, 0, at);
        System.arraycopy(segment, 0, out, at, segment.length);
        System.arraycopy(jpeg, at, out, at + segment.length, jpeg.length - at);
        return out;
    }

    /**
     * The width and height of the first frame header the marker reader of {@code jdmarker.c} meets, or
     * {@code null} where it meets none: {@code first_marker} wants {@code FF D8} at the start, {@code next_marker}
     * skips any bytes up to an {@code FF} that is followed, after fill bytes, by a byte other than {@code 00},
     * a standalone marker has no length and every other segment is skipped by its own, and an SOS, EOI or second
     * SOI before the frame header ends the header with an error.
     */
    private static int[] frameSize(byte[] jpeg) {
        if (jpeg.length < 2 || (jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) {
            return null;
        }
        int at = 2;
        while (true) {
            int marker;
            while (true) {
                while (at < jpeg.length && (jpeg[at] & 0xFF) != 0xFF) {
                    at++;
                }
                while (at < jpeg.length && (jpeg[at] & 0xFF) == 0xFF) {
                    at++;
                }
                if (at >= jpeg.length) {
                    return null;
                }
                marker = jpeg[at++] & 0xFF;
                if (marker != 0) {
                    break;
                }
            }
            boolean frame = marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
            if (frame) {
                if (at + 7 > jpeg.length) {
                    return null;
                }
                int height = ((jpeg[at + 3] & 0xFF) << 8) | (jpeg[at + 4] & 0xFF);
                int width = ((jpeg[at + 5] & 0xFF) << 8) | (jpeg[at + 6] & 0xFF);
                return new int[] {width, height};
            }
            if (marker == 0xD8 || marker == 0xD9 || marker == 0xDA) {
                return null;
            }
            if ((marker >= 0xD0 && marker <= 0xD7) || marker == 0x01) {
                continue;
            }
            if (at + 2 > jpeg.length) {
                return null;
            }
            at += ((jpeg[at] & 0xFF) << 8) | (jpeg[at + 1] & 0xFF);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Running a case
    // ---------------------------------------------------------------------------------------------

    /** One decode of {@code jpeg} through a fresh stream. */
    private static Observation decode(byte[] jpeg, Behaviour behaviour, Variant variant, LoaderFactory factory) {
        TracingStream stream = new TracingStream(jpeg, behaviour);
        RecordingListener listener = new RecordingListener();
        String outcome;
        String pixels = "-";
        try {
            Decoded decoded = JpegTestSupport.decode(stream, variant, listener, factory);
            outcome = ok(decoded);
            pixels = JpegTestSupport.sha256Hex(decoded.pixels());
        } catch (Throwable failure) {
            outcome = describe(failure, stream);
        }
        return new Observation(outcome, pixels, listener.events(), stream.trace(), stream.callCount());
    }

    private static String ok(Decoded decoded) {
        return "ok " + decoded.type() + " " + decoded.width() + "x" + decoded.height() + " stride " + decoded.stride()
                + " length " + decoded.pixels().length;
    }

    /** The truncated member with a listener that throws on the {@code null} warning or on a libjpeg one. */
    private static Observation throwingListener(byte[] jpeg, boolean onNull, LoaderFactory factory) {
        TracingStream stream = new TracingStream(jpeg, Behaviour.whole("throwingListener"));
        ThrowingListener listener = new ThrowingListener(onNull);
        String outcome;
        String pixels = "-";
        try {
            Decoded decoded = JpegTestSupport.decode(stream, JpegTestSupport.FULL, listener, factory);
            outcome = ok(decoded);
            pixels = JpegTestSupport.sha256Hex(decoded.pixels());
        } catch (Throwable failure) {
            outcome = failure.getCause() == listener.failure
                    ? failure.getClass().getName() + " caused by the listener's own exception"
                    : describe(failure, stream);
        }
        outcome += listener.threw ? ", the listener threw" : ", the listener did not throw";
        return new Observation(outcome, pixels, listener.events, stream.trace(), stream.callCount());
    }

    /** A loader on a clean stream over {@code jpeg}, driven by {@code steps}; each step's result is logged. */
    private static Observation lifecycle(byte[] jpeg, LoaderFactory factory, Steps steps) {
        TracingStream stream = new TracingStream(jpeg, Behaviour.whole("lifecycle"));
        List<String> log = new ArrayList<>();
        try {
            ImageLoader loader = factory.create(stream);
            steps.run(loader, log);
        } catch (Throwable failure) {
            log.add("construction or step failed: " + describe(failure, stream));
        }
        return new Observation(String.join("; ", log), "-", List.of(), stream.trace(), stream.callCount());
    }

    private static String load(ImageLoader loader, int index, ImageLoadListener listener) {
        if (listener != null) {
            loader.addListener(listener);
        }
        try {
            ImageFrame frame = loader.load(index, 0, 0, true, true, 1, 1);
            return frame == null ? "load " + index + " null" : "load " + index + " ok " + frame.getWidth() + "x"
                    + frame.getHeight() + " " + JpegTestSupport.sha256Hex(JpegTestSupport.pixels(frame));
        } catch (Throwable failure) {
            return "load " + index + " " + describe(failure, null);
        }
    }

    private static String attempt(Runnable step) {
        try {
            step.run();
            return "dispose ok";
        } catch (Throwable failure) {
            return "dispose " + describe(failure, null);
        }
    }

    /** A throwable as class, message and cause; a failing stream's own exception is named as such. */
    private static String describe(Throwable failure, TracingStream stream) {
        if (stream != null && failure == stream.failure) {
            return "the stream's own exception";
        }
        StringBuilder text = new StringBuilder(failure.getClass().getName()).append(": ").append(failure.getMessage());
        Throwable cause = failure.getCause();
        if (cause != null) {
            text.append(" caused by ");
            text.append(stream != null && cause == stream.failure ? "the stream's own exception"
                    : cause.getClass().getName() + ": " + cause.getMessage());
        }
        return text.toString();
    }

    private record StreamCase(byte[] jpeg, Behaviour behaviour) {
    }

    @FunctionalInterface
    private interface Steps {
        void run(ImageLoader loader, List<String> log) throws IOException;
    }

    // ---------------------------------------------------------------------------------------------
    // Streams
    // ---------------------------------------------------------------------------------------------

    /**
     * How a {@link TracingStream} misbehaves. {@code cut} is where it stops serving bytes ({@code -1}: never),
     * after which a read returns {@code ending} or, with {@code throwOnRead}, throws the stream's own
     * {@code IOException}. With a non-zero {@code readSeed} each read serves a seeded random count of 1 to
     * {@code readLimit} bytes, the same sequence for every stream made with that behaviour.
     */
    record Behaviour(String name, int readLimit, int cut, int ending, boolean throwOnRead, long skipLimit,
            boolean zeroSkip, boolean throwOnSkip, boolean overstate, long readSeed) {

        static Behaviour whole(String name) {
            return new Behaviour(name, Integer.MAX_VALUE, -1, 0, false, Long.MAX_VALUE, false, false, false, 0);
        }

        Behaviour withReadLimit(int limit) {
            return new Behaviour(name, limit, cut, ending, throwOnRead, skipLimit, zeroSkip,
                    throwOnSkip, overstate, readSeed);
        }

        Behaviour withSeededReads(int limit, long seed) {
            return new Behaviour(name, limit, cut, ending, throwOnRead, skipLimit, zeroSkip,
                    throwOnSkip, overstate, seed);
        }

        Behaviour withCutAt(int offset, int value, boolean fail) {
            return new Behaviour(name, readLimit, offset, value, fail, skipLimit, zeroSkip, throwOnSkip,
                    overstate, readSeed);
        }

        Behaviour withSkipLimit(long limit) {
            return new Behaviour(name, readLimit, cut, ending, throwOnRead, limit, zeroSkip,
                    throwOnSkip, overstate, readSeed);
        }

        Behaviour withZeroSkip() {
            return new Behaviour(name, readLimit, cut, ending, throwOnRead, skipLimit, true,
                    throwOnSkip, overstate, readSeed);
        }

        Behaviour withThrowingSkip() {
            return new Behaviour(name, readLimit, cut, ending, throwOnRead, skipLimit, zeroSkip, true,
                    overstate, readSeed);
        }

        Behaviour withOverstatedCount() {
            return new Behaviour(name, readLimit, cut, ending, throwOnRead, skipLimit, zeroSkip,
                    throwOnSkip, true, readSeed);
        }
    }

    /**
     * A stream over a byte array that behaves as its {@link Behaviour} says and records every call made on it,
     * with the arguments and the result: {@code read(off,len)=r}, {@code skip(n)=r}, a thrown exception as
     * {@code !}, and the calls the decoder must never make ({@code read()}, {@code available()},
     * {@code close()}). Consecutive identical entries are counted, not repeated.
     */
    static final class TracingStream extends InputStream {

        private final byte[] data;
        private final Behaviour behaviour;
        private final int cut;
        private final List<String> calls = new ArrayList<>();
        private final List<Integer> repeats = new ArrayList<>();
        private int position;
        private long readState;
        private int callCount;

        /** The exception this stream throws, its own object; a loader must rethrow this very one. */
        final IOException failure;

        TracingStream(byte[] data, Behaviour behaviour) {
            this.data = data;
            this.behaviour = behaviour;
            this.readState = behaviour.readSeed();
            this.cut = behaviour.cut();
            this.failure = new IOException("the stream failed (" + behaviour.name() + ")");
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            String call = "read(" + offset + "," + length + ")";
            if (cut >= 0 && position >= cut) {
                if (behaviour.throwOnRead()) {
                    record(call + "!");
                    throw failure;
                }
                record(call + "=" + behaviour.ending());
                return behaviour.ending();
            }
            int limit = Math.min(length, behaviour.readLimit());
            if (behaviour.readSeed() != 0) {
                limit = Math.min(limit, 1 + (int) Long.remainderUnsigned(nextReadDraw(), behaviour.readLimit()));
            }
            if (cut >= 0) {
                limit = Math.min(limit, cut - position);
            }
            int result;
            if (position >= data.length) {
                result = -1;
            } else {
                int count = Math.min(limit, data.length - position);
                System.arraycopy(data, position, buffer, offset, count);
                position += count;
                result = behaviour.overstate() && count == length ? count + 1000 : count;
            }
            record(call + "=" + result);
            return result;
        }

        @Override
        public long skip(long count) throws IOException {
            String call = "skip(" + count + ")";
            if (behaviour.throwOnSkip()) {
                record(call + "!");
                throw failure;
            }
            if (behaviour.zeroSkip()) {
                record(call + "=0");
                return 0;
            }
            long skipped = Math.max(0, Math.min(Math.min(count, behaviour.skipLimit()), data.length - position));
            position += (int) skipped;
            record(call + "=" + skipped);
            return skipped;
        }

        @Override
        public int read() {
            record("read()");
            return position < data.length ? data[position++] & 0xFF : -1;
        }

        @Override
        public int available() {
            record("available()");
            return data.length - position;
        }

        @Override
        public void close() {
            record("close()");
        }

        /** SplitMix64 (Steele, Lea and Flood, 2014) seeded with {@code readSeed}: one draw per served read. */
        private long nextReadDraw() {
            long z = (readState += 0x9E3779B97F4A7C15L);
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        private void record(String call) {
            callCount++;
            int last = calls.size() - 1;
            if (last >= 0 && calls.get(last).equals(call)) {
                repeats.set(last, repeats.get(last) + 1);
            } else {
                calls.add(call);
                repeats.add(1);
            }
        }

        /** The recorded calls, in order. */
        String trace() {
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < calls.size(); i++) {
                text.append(i == 0 ? "" : " ").append(calls.get(i));
                if (repeats.get(i) > 1) {
                    text.append('*').append(repeats.get(i));
                }
            }
            return text.toString();
        }

        /** How many calls were made, each repeat counted. */
        int callCount() {
            return callCount;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Listeners
    // ---------------------------------------------------------------------------------------------

    /**
     * Throws {@link #failure} from the first warning whose message is {@code null} ({@code onNull}) or is not,
     * and records every callback.
     */
    private static final class ThrowingListener implements ImageLoadListener {

        private final boolean onNull;
        final RuntimeException failure = new IllegalStateException("listener refused the warning");
        final List<String> events = new ArrayList<>();
        boolean threw;

        ThrowingListener(boolean onNull) {
            this.onNull = onNull;
        }

        @Override
        public void imageLoadProgress(ImageLoader loader, float percentageComplete) {
            events.add("P:" + percentageComplete);
        }

        @Override
        public void imageLoadWarning(ImageLoader loader, String message) {
            events.add("W:" + message);
            if ((message == null) == onNull) {
                threw = true;
                throw failure;
            }
        }

        @Override
        public void imageLoadMetaData(ImageLoader loader, ImageMetadata metadata) {
            events.add("META");
        }
    }

    /** Calls {@code load} on the same loader once from the metadata or from the progress callback. */
    private static final class ReentrantListener implements ImageLoadListener {

        private final boolean fromMetadata;
        private boolean reentered;

        ReentrantListener(boolean fromMetadata) {
            this.fromMetadata = fromMetadata;
        }

        @Override
        public void imageLoadProgress(ImageLoader loader, float percentageComplete) {
            if (!fromMetadata) {
                reenter(loader);
            }
        }

        @Override
        public void imageLoadWarning(ImageLoader loader, String message) {
        }

        @Override
        public void imageLoadMetaData(ImageLoader loader, ImageMetadata metadata) {
            if (fromMetadata) {
                reenter(loader);
            }
        }

        private void reenter(ImageLoader loader) {
            if (reentered) {
                return;
            }
            reentered = true;
            try {
                loader.load(0, 0, 0, true, true, 1, 1);
            } catch (IOException e) {
                throw new IllegalStateException("the recursive load failed with an IOException", e);
            }
        }
    }
}
