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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import test.com.sun.javafx.iio.JpegBehaviourCases.Case;
import test.com.sun.javafx.iio.JpegBehaviourCases.CaseSet;
import test.com.sun.javafx.iio.JpegBehaviourCases.Observation;
import test.com.sun.javafx.iio.JpegMutationCorpus.Mutant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Every case of {@link JpegBehaviourCases} that {@code jpeg-goldens.txt} and {@code jpeg-mutation-goldens.txt} do
 * not record ends as {@code jpeg-behaviour-goldens.txt} records it: every corpus member through the three
 * whole-stream behaviours, the stream scenarios, the listener and lifecycle scenarios, and every kept mutant at
 * 1/2, 1/4 and 1/8. Each case is decoded with the loader of {@link JpegTestSupport#newLoader} and its
 * {@link Observation#golden() golden value} compared with the file's: the outcome, the SHA-256 of the pixels, and
 * the count and a digest of the listener events and of the stream calls.
 * <p>
 * The golden file was captured from the C decoder of {@code javafx_iio} at commit
 * {@value JpegCorpusGenerator#C_COMMIT}, and a capture now only extends it, as {@code JpegCorpusGenerator} extends
 * its goldens: with {@code -Djfx.iio.jpeg.capture=true -Djfx.iio.jpeg.regenerate=true} this class decodes each case
 * twice with the Java decoder, fails, naming the keys, if a value of the file is not reproduced, and rewrites the
 * file with the values of new cases added (see {@link JpegGoldens#extend}). A value that differs with the width of
 * {@code INT32} is kept once per width; a capture compares and adds this platform's: see
 * {@link #perWidth}.
 */
public class JpegBehaviourGoldenTest {

    static final String GOLDEN_FILE = "jpeg-behaviour-goldens.txt";

    private static final String CAPTURE_PROPERTY = "jfx.iio.jpeg.capture";
    private static final String REGENERATE_PROPERTY = "jfx.iio.jpeg.regenerate";
    private static final String SOURCE_DIR = "src/test/resources/test/com/sun/javafx/iio/jpeg";
    private static final String CLASSES_DIR = "target/test-classes/test/com/sun/javafx/iio/jpeg";

    /** The kinds of case in the order the golden file lists them, each with its key prefix. */
    private static final List<String> KINDS = List.of("fixture.", "whole.", "stream.", "listener.", "mutant.");

    private static final List<String> HEADER = List.of(
            "What the JPEG decoder did in the cases of test.com.sun.javafx.iio.JpegBehaviourCases that",
            "jpeg-goldens.txt and jpeg-mutation-goldens.txt do not record: every corpus member through three",
            "whole-stream behaviours, the stream scenarios, the listener and lifecycle scenarios, and every kept",
            "mutant at 1/2, 1/4 and 1/8. Captured from javafx_iio of commit " + JpegCorpusGenerator.C_COMMIT
                    + " through",
            "JpegTestSupport.newLoader by test.com.sun.javafx.iio.JpegBehaviourGoldenTest:",
            "",
            "  mvn -pl modules/javafx.graphics test -Dtest=JpegBehaviourGoldenTest \\",
            "      -Djfx.iio.jpeg.capture=true -Djfx.iio.jpeg.regenerate=true",
            "",
            "on Windows x64 (javafx_iio built with MSVC 19.44.35207, INT32 of 32 bits) and on Linux amd64",
            "(built with GCC 15.2.0, INT32 of 64 bits): every plain value was the same in both captures. The cases",
            "of an input that JpegCoverageCorpus or JpegMutationCorpus lists as a platform divergence are kept",
            "per width. These values are evidence: if a decoder disagrees with one, it changed observable",
            "behaviour, and regenerating the file would delete that finding.",
            "",
            "Keys",
            "  fixture.<name>.sha256          an input the JDK's JPEG writer makes at run time",
            "  whole.<member>.<behaviour>     oneBytePerRead, seededShortReads or endInEntropyData",
            "  stream.<scenario>              a stream scenario of JpegStreamCallbackTest",
            "  listener.<scenario>            a listener or lifecycle scenario",
            "  mutant.<mutant>.scale1of<d>    a kept mutant at 1/d of the size its frame header declares",
            "  <key>[w32], <key>[w64]         as in jpeg-goldens.txt",
            "  capture.width32|width64        where the values of each width were captured",
            "",
            "Values",
            "  <outcome> | pixels <SHA-256, or - for none> | events <count> <digest> | stream <count> <digest>",
            "  The outcome is ok, the image type, size, stride and length of the pixels, or the exception's",
            "  class and message and its cause's. A digest is the first 16 hex digits of the SHA-256 of the",
            "  listener events, joined as events.<name> of jpeg-goldens.txt joins them, or of the stream",
            "  calls, read(off,len)=r and skip(n)=r in order with a repeat written *n; a count of 0 has none.");

    /** A capture's values by kind, then by the member or scenario they belong to. */
    private static final Map<String, Map<String, Map<String, String>>> CAPTURED = new LinkedHashMap<>();

    private static Map<String, byte[]> corpus;
    private static List<Mutant> mutants;
    private static JpegGoldens golden;

    @BeforeAll
    static void loadCorpus() {
        JpegGoldens goldens = JpegGoldens.load();
        corpus = JpegTestSupport.assembleCorpus(JpegGoldens.splitList(goldens.require("images")),
                JpegTestSupport::requireResource);
        mutants = JpegMutationCorpus.generate(corpus);
        if (capturing() && !Boolean.getBoolean(REGENERATE_PROPERTY)) {
            fail("a capture rewrites " + moduleDirectory().resolve(SOURCE_DIR).resolve(GOLDEN_FILE) + ". It"
                    + " reproduces every value the file holds and adds values only for new cases, so the diff is"
                    + " those cases alone; add -D" + REGENERATE_PROPERTY + "=true and review it.");
        }
        golden = JpegGoldens.load(GOLDEN_FILE);
    }

    /** Every corpus member through one byte per read, seeded short reads and an end inside the entropy data. */
    @Test
    void everyWholeStreamBehaviourEndsAsTheGoldenRecords() {
        check("whole.", JpegBehaviourCases.wholeStreamCases(corpus), List.of());
    }

    /** The stream scenarios of {@code JpegStreamCallbackTest}, on the inputs the golden file pins. */
    @Test
    void everyStreamScenarioEndsAsTheGoldenRecords() {
        checkFixtures();
        check("stream.", JpegBehaviourCases.streamCases(), List.of());
    }

    /** The listener scenarios of {@code JpegWarningOrderTest} and the lifecycle of {@code JpegLifecycleTest}. */
    @Test
    void everyListenerAndLifecycleScenarioEndsAsTheGoldenRecords() {
        checkFixtures();
        check("listener.", JpegBehaviourCases.listenerCases(corpus), List.of());
    }

    /**
     * Every kept mutant at 1/2, 1/4 and 1/8 of its declared size where that has a pixel each way;
     * {@code jpeg-mutation-goldens.txt} records it at its natural size.
     */
    @Test
    void everyMutantAtAReducedScaleDecodesAsTheGoldenRecords() {
        check("mutant.", JpegBehaviourCases.mutantCases(mutants), List.of(JpegBehaviourCases.NATURAL));
    }

    /** Extends the golden file once every kind of case has been captured. */
    @AfterAll
    static void writeCapture() throws IOException {
        if (!capturing()) {
            return;
        }
        if (CAPTURED.size() != KINDS.size()) {
            fail("a capture runs every test of " + JpegBehaviourGoldenTest.class.getSimpleName() + "; only "
                    + CAPTURED.keySet() + " ran");
        }
        Path module = moduleDirectory();
        Path goldenFile = module.resolve(SOURCE_DIR).resolve(GOLDEN_FILE);
        JpegGoldens existing = JpegGoldens.of(JpegGoldens.parse(Files.readString(goldenFile, StandardCharsets.UTF_8)));
        Map<String, Map<String, String>> captured = new LinkedHashMap<>();
        for (String kind : KINDS) {
            for (Map.Entry<String, Map<String, String>> group : CAPTURED.get(kind).entrySet()) {
                captured.computeIfAbsent(group.getKey(), name -> new LinkedHashMap<>()).putAll(group.getValue());
            }
        }
        Map<String, String> merged = existing.extend(captured, Set.of(), Set.of());
        String text = JpegGoldens.format(merged, HEADER);
        Files.writeString(goldenFile, text, StandardCharsets.UTF_8);
        Path classesDir = Files.createDirectories(module.resolve(CLASSES_DIR));
        Files.writeString(classesDir.resolve(GOLDEN_FILE), text, StandardCharsets.UTF_8);
        System.out.println("behaviour golden file: " + goldenFile + ", " + merged.size() + " keys");
    }

    // ---------------------------------------------------------------------------------------------
    // Comparison
    // ---------------------------------------------------------------------------------------------

    /**
     * Runs every case of {@code set} but those of the variants in {@code recordedElsewhere} and compares its golden
     * value with the file's; the keys of the file under {@code prefix} must be exactly those of the cases. In a
     * capture, records the values instead, by group, after a second run of each case that must observe the same.
     */
    private static void check(String prefix, CaseSet set, List<String> recordedElsewhere) {
        System.out.println(set.kind() + ": " + set.breakdown());
        assertNull(set.missing(), set.kind() + ": " + set.missing());
        Map<String, String> values = new LinkedHashMap<>();
        Map<String, Map<String, String>> groups = new LinkedHashMap<>();
        List<String> mismatches = new ArrayList<>();
        List<String> unstable = new ArrayList<>();
        for (Case c : set.cases()) {
            if (recordedElsewhere.contains(c.variant())) {
                continue;
            }
            Observation observation = c.run().run(JpegTestSupport::newLoader);
            String value = observation.golden();
            if (capturing()) {
                Observation again = c.run().run(JpegTestSupport::newLoader);
                if (!again.line().equals(observation.line())) {
                    unstable.add(c.key() + ":\n      " + observation.line() + "\n      " + again.line());
                }
                String key = perWidth(c) ? JpegGoldens.widthKey(c.key(), JpegGoldens.INT32_WIDTH) : c.key();
                values.put(key, value);
                groups.computeIfAbsent(group(c), name -> new LinkedHashMap<>()).put(key, value);
                continue;
            }
            values.put(c.key(), value);
            String expected = golden.get(c.key());
            if (!value.equals(expected)) {
                mismatches.add(c.key() + ":\n      golden " + expected + "\n      now    " + value + "\n      line   "
                        + abbreviate(observation.line()));
            }
        }
        System.out.println(set.kind() + ": " + values.size() + " cases " + (capturing() ? "captured" : "compared")
                + ", " + mismatches.size() + " differ from the golden file");
        assertTrue(values.size() > 0, () -> set.kind() + ": no case was run");
        if (capturing()) {
            assertEquals(List.of(), unstable, "cases whose two decodes in this process disagree");
            CAPTURED.put(prefix, groups);
            return;
        }
        assertKeysAreTheCases(prefix, values.keySet());
        if (!mismatches.isEmpty()) {
            fail(set.kind() + ": " + mismatches.size() + " of " + values.size() + " cases differ from "
                    + GOLDEN_FILE + " (the first 20):\n  " + String.join("\n  ", mismatches.subList(0,
                    Math.min(20, mismatches.size()))));
        }
    }

    /**
     * The inputs of the stream and listener scenarios that the JDK's JPEG writer makes at run time are the ones
     * the golden file was captured with; a different JDK writer is not a decoder change.
     */
    private static void checkFixtures() {
        Map<String, String> values = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> fixture : JpegBehaviourCases.generatedFixtures().entrySet()) {
            values.put("fixture." + fixture.getKey() + ".sha256", JpegTestSupport.sha256Hex(fixture.getValue()));
        }
        if (capturing()) {
            CAPTURED.put("fixture.", Map.of("fixture", values));
            return;
        }
        assertKeysAreTheCases("fixture.", values.keySet());
        for (Map.Entry<String, String> fixture : values.entrySet()) {
            assertEquals(golden.get(fixture.getKey()), fixture.getValue(), () -> fixture.getKey() + ": this JDK's"
                    + " JPEG writer makes a different input than the one the golden file was captured with, so the"
                    + " stream and listener scenarios cannot be compared; that is not a change of the decoder");
        }
    }

    /** The golden file holds a value for every case under {@code prefix} and for nothing else, in both widths. */
    private static void assertKeysAreTheCases(String prefix, Set<String> keys) {
        TreeSet<String> inFile = new TreeSet<>(golden.keysWithPrefix(prefix));
        TreeSet<String> missing = new TreeSet<>(keys);
        missing.removeAll(inFile);
        inFile.removeAll(keys);
        assertEquals(Set.of(), missing, "cases the golden file has no value for");
        assertEquals(Set.of(), inFile, "values of the golden file that no case produces");
        List<String> oneWidth = golden.perWidthKeys().stream().filter(key -> key.startsWith(prefix))
                .filter(key -> JpegGoldens.WIDTHS.stream()
                        .anyMatch(width -> golden.raw(JpegGoldens.widthKey(key, width)) == null))
                .toList();
        assertEquals(List.of(), oneWidth, "values kept per width that the golden file has for one width only");
    }

    /**
     * Whether {@code c} is kept once per {@code INT32} width: its input is a member or a mutant that
     * {@link JpegCoverageCorpus#PLATFORM_DIVERGENCES} or {@link JpegMutationCorpus#PLATFORM_DIVERGENCES} lists. The
     * captures of the two widths differ in no other case.
     */
    static boolean perWidth(Case c) {
        return JpegCoverageCorpus.PLATFORM_DIVERGENCES.contains(c.input())
                || JpegMutationCorpus.PLATFORM_DIVERGENCES.contains(c.input());
    }

    /** The member a case decodes, the member of the mutant it decodes, or else its own input. */
    private static String group(Case c) {
        int mutant = c.input().lastIndexOf('/');
        return mutant < 0 ? c.input() : c.input().substring(0, mutant);
    }

    private static String abbreviate(String line) {
        return line.length() <= 600 ? line : line.substring(0, 600) + "...";
    }

    private static boolean capturing() {
        return Boolean.getBoolean(CAPTURE_PROPERTY);
    }

    /** Surefire's working directory, checked: a capture written anywhere else looks like it worked. */
    private static Path moduleDirectory() {
        Path module = Path.of("").toAbsolutePath();
        if (!Files.isRegularFile(module.resolve("pom.xml")) || !Files.isDirectory(module.resolve(SOURCE_DIR))) {
            fail("expected the working directory to be modules/javafx.graphics but it is " + module
                    + ", so the golden file would be written somewhere unexpected");
        }
        return module;
    }
}
