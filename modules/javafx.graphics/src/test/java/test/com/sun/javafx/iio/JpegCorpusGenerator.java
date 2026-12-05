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

import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import test.com.sun.javafx.iio.JpegTestSupport.RecordingListener;
import test.com.sun.javafx.iio.JpegTestSupport.Variant;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Writes the JPEG corpus and extends the goldens the parity tests compare against.
 * <p>
 * The goldens were captured from the C decoder of the tree (commit {@value #C_COMMIT}) while it still
 * existed, and they are now the only evidence of what it did: the Java decoder that replaced it is
 * checked against them, and nothing can capture them again. A capture therefore only extends them:
 * <pre>
 *   mvn -pl modules/javafx.graphics test -Dtest=JpegCorpusGenerator -Djfx.iio.jpeg.capture=true \
 *       -Djfx.iio.jpeg.regenerate=true
 * </pre>
 * regenerates the corpus files, decodes every member and mutant with the Java decoder, and fails, naming
 * the keys, if any value of the files is not reproduced. It leaves every existing key, the {@code capture.*}
 * keys of the C included, as it is, and writes the values of members that are new after a
 * {@code capture.java<width>.<member>} key that names the Java decoder. With the corpus as it is a capture
 * rewrites both files byte for byte. Without {@code -Djfx.iio.jpeg.capture=true} it aborts, so an ordinary
 * build neither regenerates the corpus nor rewrites the evidence. If a value moves, the decoder changed
 * behaviour, and that is the finding, never a reason to rewrite the value.
 * <p>
 * Everything here is synthesised from code - no hand-authored binary blobs - so any reviewer can
 * reproduce the corpus byte for byte. There are two exceptions. {@code corrupt.jpg} is copied from
 * {@code tests/system/src/test/resources/test/com/sun/javafx/iio/}, where it has been the sole JPEG
 * fixture in the repository. The IJG fixtures of {@link JpegCoverageCorpus#FIXTURES} need an encoder
 * the tree no longer has, so they are committed in the corpus directory and read from there; that list
 * gives the encoder arguments and SHA-256 of each.
 * <p>
 * A second file, {@code jpeg-mutation-goldens.txt}, records the seeded mutation corpus of
 * {@link JpegMutationCorpus}. A value that differs with the width of {@code INT32} is kept
 * once per width: a capture compares and writes this platform's and keeps the other platform's as the
 * file holds it, so a new member's pair is complete after a capture on Windows and one on Linux.
 */
public class JpegCorpusGenerator {

    private static final String CAPTURE_PROPERTY = "jfx.iio.jpeg.capture";
    private static final String REGENERATE_PROPERTY = "jfx.iio.jpeg.regenerate";

    /** Where the corpus is committed, relative to the module directory. */
    private static final String SOURCE_DIR = "src/test/resources/test/com/sun/javafx/iio/jpeg";

    /**
     * The copy on the test classpath. Written as well as the source copy so that a capture run and
     * the parity tests in the same surefire fork see the same corpus; without it the goldens would
     * only take effect on the next build.
     */
    private static final String CLASSES_DIR = "target/test-classes/test/com/sun/javafx/iio/jpeg";

    /** The commit whose C decoder, the {@code javafx_iio} library, the goldens were captured from. */
    static final String C_COMMIT = "696152852542";

    /**
     * The one run of a library instrumented to print which decodes take the merged upsampler, which confirmed
     * the prediction of {@code JpegMergedPathPredictionTest} for the corpus of that capture.
     */
    static final String MERGED_PATH_KEY = "capture.mergedPathConfirmation";

    /**
     * The one run of a library instrumented to print the IDCT size of every component of every decode, which
     * confirmed the prediction of {@code JpegKernelPredictionTest} for the corpus of that capture.
     */
    static final String KERNEL_KEY = "capture.kernelConfirmation";

    /** The corpus members in order; a capture may only add members after the file's. */
    private static final String IMAGES_KEY = "images";

    /** The keys that describe the mutation corpus as a whole and grow with it. */
    private static final Set<String> MUTATION_SUMMARY_KEYS = Set.of("mutation.digest", "mutation.generated",
            "mutation.droppedForSize", "mutation.droppedAsUnstable", "mutation.kept");

    /** The repository's only pre-existing JPEG fixture. */
    private static final String CORRUPT_SOURCE =
            "../../tests/system/src/test/resources/test/com/sun/javafx/iio/corrupt.jpg";

    @Test
    void captureCorpusAndGoldens() throws IOException {
        assumeTrue(Boolean.getBoolean(CAPTURE_PROPERTY), "corpus capture is deliberate: run \"mvn -pl"
                + " modules/javafx.graphics test -Dtest=JpegCorpusGenerator"
                + " -Djfx.iio.jpeg.capture=true -Djfx.iio.jpeg.regenerate=true\" and commit the corpus and"
                + " the golden files");

        Path module = moduleDirectory();
        Path sourceDir = module.resolve(SOURCE_DIR);
        Path classesDir = module.resolve(CLASSES_DIR);
        Path goldenFile = sourceDir.resolve(JpegTestSupport.GOLDEN_FILE);
        Path mutationFile = sourceDir.resolve(JpegMutationCorpus.GOLDEN_FILE);
        if (!Boolean.getBoolean(REGENERATE_PROPERTY)) {
            fail("a capture rewrites " + goldenFile + " and " + mutationFile + ". It reproduces every value"
                    + " they hold and adds values only for new members, so the diff is the new members alone;"
                    + " add -Djfx.iio.jpeg.regenerate=true and review it as a corpus change.");
        }
        JpegGoldens existing = existing(goldenFile);
        JpegGoldens existingMutations = existing(mutationFile);

        Map<String, byte[]> files = synthesiseCorpus(module, sourceDir);
        Map<String, String> golden = existing.extend(capture(files), Set.of(IMAGES_KEY), Set.of());
        assertImagesExtend(existing.raw(IMAGES_KEY), golden.get(IMAGES_KEY));
        Map<String, byte[]> corpus = JpegTestSupport.assembleCorpus(List.copyOf(files.keySet()), files::get);
        Map<String, String> mutationGolden = existingMutations.extend(captureMutations(corpus),
                MUTATION_SUMMARY_KEYS, Set.of());

        Files.createDirectories(sourceDir);
        Files.createDirectories(classesDir);
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            Files.write(sourceDir.resolve(file.getKey()), file.getValue());
            Files.write(classesDir.resolve(file.getKey()), file.getValue());
            System.out.println("corpus: " + file.getKey() + " (" + file.getValue().length + " bytes)");
        }

        String text = JpegGoldens.format(golden, header());
        Files.writeString(goldenFile, text, StandardCharsets.UTF_8);
        Files.writeString(classesDir.resolve(JpegTestSupport.GOLDEN_FILE), text,
                StandardCharsets.UTF_8);
        System.out.println();
        System.out.println("golden file: " + goldenFile);

        String mutations = JpegGoldens.format(mutationGolden, mutationHeader());
        Files.writeString(mutationFile, mutations, StandardCharsets.UTF_8);
        Files.writeString(classesDir.resolve(JpegMutationCorpus.GOLDEN_FILE), mutations, StandardCharsets.UTF_8);
        System.out.println("mutation golden file: " + mutationFile);
    }

    /**
     * The golden file as it was before this capture. It has to exist: its values were captured from the C
     * decoder, and a capture from the Java decoder can only extend them.
     */
    private static JpegGoldens existing(Path file) throws IOException {
        if (!Files.exists(file)) {
            fail("no golden file at " + file + ". Its values were captured from the C decoder of commit " + C_COMMIT
                    + ", which this tree no longer has; a capture can only extend that file, never write it anew.");
        }
        return JpegGoldens.of(JpegGoldens.parse(Files.readString(file, StandardCharsets.UTF_8)));
    }

    /** The {@code images=} list of a capture keeps every member of the file's in its place. */
    private static void assertImagesExtend(String before, String after) {
        List<String> old = JpegGoldens.splitList(before);
        List<String> now = JpegGoldens.splitList(after);
        if (now.size() < old.size() || !now.subList(0, old.size()).equals(old)) {
            fail("the corpus no longer begins with the members of the golden file, in their order:\n  golden "
                    + old + "\n  now    " + now);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Corpus
    // ---------------------------------------------------------------------------------------------

    /**
     * Builds every corpus file. Each entry documents how it is produced and which native path it is
     * there to exercise.
     */
    private Map<String, byte[]> synthesiseCorpus(Path module, Path sourceDir) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();

        // Baseline sequential, 4:2:0, JFIF. The reference case: everything else is a deviation
        // from this one. 64x48 is a whole number of 16x16 MCUs, so no partial-MCU padding.
        byte[] baseline = JpegTestSupport.writeJpeg(JpegTestSupport.rgbPattern(64, 48),
                JpegTestSupport.QUALITY, false);
        files.put(JpegTestSupport.BASELINE, baseline);

        // Single-component JCS_GRAYSCALE: out_color_space stays JCS_GRAYSCALE, one output
        // component, ImageType.GRAY, stride == width.
        files.put(JpegTestSupport.GRAY, JpegTestSupport.writeJpeg(JpegTestSupport.grayPattern(32, 32),
                JpegTestSupport.QUALITY, false));

        // Progressive: multiple scans, so jpeg_start_decompress reads the entire stream before the
        // first scanline comes out. The progress callbacks therefore arrive on a different schedule
        // from the baseline case, which is exactly what makes it worth pinning.
        files.put(JpegTestSupport.PROGRESSIVE, JpegTestSupport.writeJpeg(
                JpegTestSupport.rgbPattern(48, 32), JpegTestSupport.QUALITY, true));

        // 17x13 with 4:2:0 subsampling: two partial MCUs in each direction. The decoder produces
        // full MCU rows internally and has to drop the padding; an off-by-one in that trim changes
        // the last rows and columns and nothing else, which a whole-buffer hash catches.
        files.put(JpegTestSupport.ODD, JpegTestSupport.writeJpeg(JpegTestSupport.rgbPattern(17, 13),
                JpegTestSupport.QUALITY, false));

        // One APP2 ICC chunk, sequence 1 of 1, carrying the JDK's sRGB profile: the success path of
        // read_icc_profile, which assembles the chunks and hands the bytes to setInputAttributes.
        // JPEGImageLoader stores them in its iccData field and never reads it, so the only thing
        // observable from Java is that decoding is unaffected - which is what the golden records.
        byte[] iccBase = JpegTestSupport.writeJpeg(JpegTestSupport.rgbPattern(32, 24),
                JpegTestSupport.QUALITY, false);
        byte[] profile = ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData();
        files.put(JpegTestSupport.ICC,
                JpegTestSupport.insertAfterFirstSegment(iccBase, JpegTestSupport.iccSegment(1, 1,
                        profile)));

        // Two APP2 chunks that both claim to be sequence 1 of 2: read_icc_profile's duplicate
        // detection. A small synthetic payload, because the profile bytes are never reached.
        byte[] chunk = new byte[64];
        for (int i = 0; i < chunk.length; i++) {
            chunk[i] = (byte) i;
        }
        files.put(JpegTestSupport.ICC_INVALID, JpegTestSupport.insertAfterFirstSegment(iccBase,
                concat(JpegTestSupport.iccSegment(1, 2, chunk), JpegTestSupport.iccSegment(1, 2,
                        chunk))));

        // The baseline file plus an Adobe APP14 with transform 0. libjpeg still calls the stream
        // YCbCr because of the JFIF marker, and initDecompressor then overrides both
        // jpeg_color_space and out_color_space to JCS_UNKNOWN because the Adobe transform is not 1.
        // jdcolor falls through to null_convert, so three raw components come out untouched and
        // setInputAttributes maps JCS_UNKNOWN with three components to ImageType.RGB. A second
        // out_color_space, reached deterministically, from a 16-byte edit of a file already in the
        // corpus.
        files.put(JpegTestSupport.ADOBE_UNKNOWN,
                JpegTestSupport.insertAfterFirstSegment(baseline, JpegTestSupport.adobeSegment(0)));

        // Four-component CMYK, if this JDK's writer will emit it. Whether it does is a property of
        // the JDK, not of the decoder, so the corpus records what was captured rather than
        // pretending: the images= line in the golden file lists exactly the members that exist, and
        // the parity test tests exactly those.
        try {
            files.put(JpegTestSupport.CMYK,
                    JpegTestSupport.writeJpeg(JpegTestSupport.cmykRaster(32, 24),
                            JpegTestSupport.QUALITY));
        } catch (Throwable e) {
            System.out.println("no CMYK corpus member: this JDK's JPEG writer refused a 4-band"
                    + " raster (" + e + "). The CMYK and YCCK branches of initDecompressor stay"
                    + " uncovered; say so in the migration's coverage notes rather than assuming"
                    + " they are exercised.");
        }

        // The repository's existing corrupt fixture, copied so this module's tests do not reach into
        // tests/system at run time. LoadCorruptJPEGTest only asserts that loading it does not crash;
        // whatever it actually does is recorded here.
        Path corrupt = module.resolve(CORRUPT_SOURCE).normalize();
        if (!Files.isRegularFile(corrupt)) {
            fail("cannot find the existing corrupt JPEG fixture at " + corrupt + ", so the corpus"
                    + " would silently lose the one case the repository already had");
        }
        files.put(JpegTestSupport.CORRUPT, Files.readAllBytes(corrupt));

        // The members that reach libjpeg's merged upsampler (jdmerge.c): JPEGs of this writer with
        // their headers edited to a block size of 9 to 16. JpegSmartScaleCorpus says how and why.
        Map<String, byte[]> mergedPath = JpegSmartScaleCorpus.build();
        List<JpegSmartScaleCorpus.Member> members = JpegSmartScaleCorpus.MEMBERS;
        for (JpegSmartScaleCorpus.Member member : members.subList(0, JpegSmartScaleCorpus.APPENDED)) {
            files.put(member.name(), mergedPath.get(member.name()));
        }

        // Every other gap of the corpus: samplings, restart intervals, ICC, Adobe colour spaces,
        // corruption, rejected inputs and limits, the remaining block sizes and 16-bit quantisation.
        // JpegCoverageCorpus says how and why; its IJG fixtures are read from the corpus directory.
        Map<String, byte[]> coverage = JpegCoverageCorpus.build(files, sourceDir);
        List<String> coverageNames = List.copyOf(coverage.keySet());
        for (String name : coverageNames.subList(0, JpegCoverageCorpus.APPENDED)) {
            files.put(name, coverage.get(name));
        }

        // Members added after the coverage members come last, in the order they were added, so that every
        // member captured before keeps its place in the images= list.
        for (JpegSmartScaleCorpus.Member member : members.subList(JpegSmartScaleCorpus.APPENDED, members.size())) {
            files.put(member.name(), mergedPath.get(member.name()));
        }
        for (String name : coverageNames.subList(JpegCoverageCorpus.APPENDED, coverageNames.size())) {
            files.put(name, coverage.get(name));
        }

        return files;
    }

    // ---------------------------------------------------------------------------------------------
    // Capture
    // ---------------------------------------------------------------------------------------------

    /**
     * The values of every member, grouped by member, and the {@code images=} list: what the decoder in this
     * tree, the Java one, gives for them. A value kept per width is under this platform's width.
     */
    private Map<String, Map<String, String>> capture(Map<String, byte[]> files) {
        Map<String, Map<String, String>> golden = new LinkedHashMap<>();
        golden.put("", Map.of(IMAGES_KEY, JpegGoldens.joinList(new ArrayList<>(files.keySet()))));

        Map<String, byte[]> corpus = JpegTestSupport.assembleCorpus(List.copyOf(files.keySet()),
                files::get);
        for (Map.Entry<String, byte[]> member : corpus.entrySet()) {
            String name = member.getKey();
            byte[] jpeg = member.getValue();
            boolean divergent = JpegCoverageCorpus.PLATFORM_DIVERGENCES.contains(name);
            Map<String, String> values = new LinkedHashMap<>();
            values.put("image." + name + ".length", Integer.toString(jpeg.length));
            values.put("image." + name + ".sha256", JpegTestSupport.sha256Hex(jpeg));
            for (Variant variant : JpegTestSupport.variantsFor(name)) {
                String prefix = "decode." + name + "." + variant.name() + ".";
                for (Map.Entry<String, String> entry
                        : JpegTestSupport.captureVariant(jpeg, variant).entrySet()) {
                    boolean pixels = "sha256".equals(entry.getKey());
                    put(values, prefix + entry.getKey(), entry.getValue(), divergent && pixels);
                }
            }
            for (Variant variant : JpegTestSupport.eventVariantsFor(name)) {
                values.put(JpegTestSupport.eventsKey(name, variant),
                        JpegGoldens.joinList(recordEvents(jpeg, variant)));
            }
            golden.put(name, values);
        }
        return golden;
    }

    /**
     * Every mutant {@link JpegMutationCorpus} keeps, decoded twice and grouped by its member, and the
     * {@code mutation.*} summary. A mutant whose two decodes disagree fails the capture: it belongs in
     * {@link JpegMutationCorpus#UNSTABLE}, and a second capture run is what finds the mutants that disagree
     * only between processes.
     */
    private static Map<String, Map<String, String>> captureMutations(Map<String, byte[]> corpus) {
        List<JpegMutationCorpus.Mutant> mutants = JpegMutationCorpus.generate(corpus);
        Map<String, Map<String, String>> lines = new LinkedHashMap<>();
        int tooLarge = 0;
        int unstable = 0;
        List<String> disagreeing = new ArrayList<>();
        for (JpegMutationCorpus.Mutant mutant : mutants) {
            String reason = JpegMutationCorpus.dropReason(mutant);
            if (reason != null) {
                System.out.println("mutant dropped (" + reason + "): " + mutant.id());
                tooLarge += "size".equals(reason) ? 1 : 0;
                unstable += "unstable".equals(reason) ? 1 : 0;
                continue;
            }
            String first = JpegMutationCorpus.capture(mutant.bytes());
            String second = JpegMutationCorpus.capture(mutant.bytes());
            if (!first.equals(second)) {
                disagreeing.add(mutant.id() + ": " + first + " then " + second);
            }
            put(lines.computeIfAbsent(mutant.member(), member -> new LinkedHashMap<>()), mutant.id(), first,
                    JpegMutationCorpus.PLATFORM_DIVERGENCES.contains(mutant.id()));
        }
        if (!disagreeing.isEmpty()) {
            fail("mutants whose two decodes in this process disagree; add them to JpegMutationCorpus.UNSTABLE:\n  "
                    + String.join("\n  ", disagreeing));
        }
        Map<String, String> summary = new LinkedHashMap<>();
        summary.put("mutation.seed", Long.toHexString(JpegMutationCorpus.SEED));
        summary.put("mutation.digest", JpegMutationCorpus.digest(mutants));
        summary.put("mutation.generated", Integer.toString(mutants.size()));
        summary.put("mutation.droppedForSize", Integer.toString(tooLarge));
        summary.put("mutation.droppedAsUnstable", Integer.toString(unstable));
        summary.put("mutation.kept", Integer.toString(mutants.size() - tooLarge - unstable));
        Map<String, Map<String, String>> golden = new LinkedHashMap<>();
        golden.put("", summary);
        golden.putAll(lines);
        return golden;
    }

    /**
     * Puts {@code value} under {@code key}, or, for a value that depends on the {@code INT32} width, under
     * this platform's {@code key[w32]} or {@code key[w64]}; the other platform's stays as the file holds it.
     */
    private static void put(Map<String, String> golden, String key, String value, boolean perWidth) {
        golden.put(perWidth ? JpegGoldens.widthKey(key, JpegGoldens.INT32_WIDTH) : key, value);
    }

    /**
     * Every listener callback of one decode, in arrival order. Failures are swallowed here and only
     * here: what the decode returned is captured by {@link JpegTestSupport#captureVariant}, and this
     * pass exists to record the callbacks that arrived before it ended, however it ended.
     */
    private static List<String> recordEvents(byte[] jpeg, Variant variant) {
        RecordingListener listener = new RecordingListener();
        try {
            JpegTestSupport.decode(new ByteArrayInputStream(jpeg), variant, listener);
        } catch (Throwable expected) {
            // Recorded as the decode outcome; see captureVariant.
        }
        return listener.events();
    }

    private static List<String> header() {
        return List.of(
                "JPEG decoder goldens, captured from the JNI implementation before any of it was",
                "rewritten. Generated by test.com.sun.javafx.iio.JpegCorpusGenerator:",
                "",
                "  mvn -pl modules/javafx.graphics test -Dtest=JpegCorpusGenerator \\",
                "      -Djfx.iio.jpeg.capture=true",
                "",
                "These values are evidence, not expectations that may be adjusted. If a rewritten",
                "decoder disagrees with one of them, the rewrite changed observable behaviour: that",
                "is the finding, and regenerating the file would delete it. Regeneration needs",
                "-Djfx.iio.jpeg.regenerate=true as well and must be reviewed as a corpus change.",
                "",
                "Keys",
                "  images                          corpus members that exist as files, in order",
                "  image.<name>.length|sha256      the file itself, so a changed corpus is visible",
                "  decode.<name>.<variant>.*       outcome=ok with type/width/height/stride/length/",
                "                                  sha256 of the decoded bytes, or outcome=<throwable",
                "                                  class> with its message",
                "  events.<name>                   listener callbacks in arrival order:",
                "                                  META, W:<warning>, P:<percent>; " + JpegGoldens.NULL,
                "                                  is a null warning, which the JNI build really does",
                "                                  deliver - see JpegWarningOrderTest",
                "  events.<name>.<variant>         the same for every other variant; scale1of<d> asks",
                "                                  for 1/d of the declared size",
                "  <key>[w32], <key>[w64]          a value that differs with the width of the C",
                "                                  build's INT32 (32 on Windows, 64 on Linux and",
                "                                  macOS), kept once per width",
                "  capture.width32|width64         where the values of each width were captured",
                "  " + MERGED_PATH_KEY + "  the instrumented run that confirmed which",
                "                                  decodes take libjpeg's merged upsampler",
                "  " + KERNEL_KEY + "      the instrumented run that confirmed the IDCT",
                "                                  size of every component of every decode");
    }

    private static List<String> mutationHeader() {
        return List.of(
                "JPEG decoder goldens of the seeded mutation corpus, captured from the JNI",
                "implementation with test.com.sun.javafx.iio.JpegCorpusGenerator together with",
                "jpeg-goldens.txt. JpegMutationCorpus makes the mutants and says which it drops.",
                "",
                "Keys",
                "  mutation.*                      the seed, a digest of every mutant, and the",
                "                                  counts generated, dropped by each rule and kept",
                "  <member>/<kind><n>              one kept mutant: the first 16 hex digits of its",
                "                                  SHA-256; ok, image type, size and pixel SHA-256,",
                "                                  or the throwable class and message; then its",
                "                                  listener events, as events.<name> of",
                "                                  jpeg-goldens.txt writes them",
                "  <key>[w32], <key>[w64]          as in jpeg-goldens.txt");
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    /**
     * Surefire runs with the module directory as its working directory. Checked rather than assumed:
     * a capture that writes the corpus somewhere else looks like it worked and commits nothing.
     */
    private static Path moduleDirectory() {
        Path directory = Path.of("").toAbsolutePath();
        if (!Files.isRegularFile(directory.resolve("pom.xml"))
                || !Files.isDirectory(directory.resolve("src/test/resources"))) {
            fail("expected the working directory to be modules/javafx.graphics but it is " + directory
                    + ", so the corpus would be written somewhere unexpected");
        }
        return directory;
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] joined = new byte[first.length + second.length];
        System.arraycopy(first, 0, joined, 0, first.length);
        System.arraycopy(second, 0, joined, first.length, second.length);
        return joined;
    }
}
