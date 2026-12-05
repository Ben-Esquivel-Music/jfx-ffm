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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import test.com.sun.javafx.iio.JpegMutationCorpus.Mutant;
import test.com.sun.javafx.test.ParityGate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Decodes the seeded mutation corpus ({@link JpegMutationCorpus}) and compares what every kept mutant
 * does - pixels, exception and listener events - with what the JNI build did, as
 * {@code jpeg-mutation-goldens.txt} records it.
 * <p>
 * The corpus members are images a decoder is meant to handle; the mutants are the damaged input a web
 * page or a remote URL can supply as well, where a rewritten decoder is most likely to part from the C:
 * an error raised one marker later, a warning dropped, a row decoded from a different coefficient.
 */
public class JpegMutationParityTest {

    private static final ParityGate.Ledger LEDGER = ParityGate.ledger(JpegMutationParityTest.class);

    private static JpegGoldens goldens;
    private static List<Mutant> mutants;

    @BeforeAll
    static void loadCorpusAndGoldens() {
        JpegGoldens corpusGoldens = JpegGoldens.load();
        goldens = JpegGoldens.load(JpegMutationCorpus.GOLDEN_FILE);
        Map<String, byte[]> corpus = JpegTestSupport.assembleCorpus(
                JpegGoldens.splitList(corpusGoldens.require("images")), JpegTestSupport::requireResource);
        mutants = JpegMutationCorpus.generate(corpus);
    }

    /** A class that compared nothing against the golden must not be reported green. */
    @AfterAll
    static void theOracleRan() {
        LEDGER.assertOracleRan();
    }

    /** The parity assertion: every kept mutant decodes to exactly the line the golden holds. */
    @Test
    void everyMutantDecodesExactlyAsTheJniBuildDid() {
        LEDGER.oracleAvailable();
        List<String> mismatches = new ArrayList<>();
        for (Mutant mutant : mutants) {
            if (JpegMutationCorpus.dropReason(mutant) != null) {
                continue;
            }
            LEDGER.compared();
            String expected = goldens.get(mutant.id());
            String actual = JpegMutationCorpus.capture(mutant.bytes());
            if (!actual.equals(expected)) {
                String mismatch = mutant.id() + ":\n      golden " + expected + "\n      now    " + actual;
                List<String> goldenEvents = expected == null ? null : JpegMutationCorpus.events(expected);
                List<String> events = JpegMutationCorpus.events(actual);
                if (goldenEvents != null && !goldenEvents.equals(events)) {
                    mismatch += "\n      events golden " + goldenEvents + "\n      events now    " + events;
                }
                mismatches.add(mismatch);
            }
        }
        if (!mismatches.isEmpty()) {
            fail(mismatches.size() + " mutants no longer decode as in the JNI build:\n  "
                    + String.join("\n  ", mismatches));
        }
    }

    /**
     * The golden holds exactly the mutants the generator makes and the two drop rules keep, and its
     * counts and digest are those of this generator: a changed generator, a changed rule or a deleted
     * golden line fails here instead of shrinking what the parity assertion compares.
     */
    @Test
    void theGoldenHoldsExactlyTheMutantsTheRulesKeep() {
        Set<String> kept = new TreeSet<>();
        int tooLarge = 0;
        int unstable = 0;
        for (Mutant mutant : mutants) {
            String reason = JpegMutationCorpus.dropReason(mutant);
            if ("size".equals(reason)) {
                tooLarge++;
            } else if ("unstable".equals(reason)) {
                unstable++;
            } else {
                kept.add(mutant.id());
            }
        }
        Set<String> recorded = new TreeSet<>();
        for (String key : goldens.keysWithPrefix("")) {
            if (key.contains("/")) {
                recorded.add(key);
            }
        }
        assertEquals(kept, recorded, "the golden does not hold exactly the kept mutants");
        assertEquals(goldens.require("mutation.seed"), Long.toHexString(JpegMutationCorpus.SEED));
        assertEquals(goldens.require("mutation.digest"), JpegMutationCorpus.digest(mutants),
                "the generator no longer makes the mutants the golden was captured from");
        assertEquals(goldens.require("mutation.generated"), Integer.toString(mutants.size()));
        assertEquals(goldens.require("mutation.droppedForSize"), Integer.toString(tooLarge));
        assertEquals(goldens.require("mutation.droppedAsUnstable"), Integer.toString(unstable));
        assertEquals(goldens.require("mutation.kept"), Integer.toString(kept.size()));
    }

    /**
     * The mutants listed as known platform divergences are exactly those the golden keeps once per
     * {@code INT32} width, and the golden holds both widths of each.
     */
    @Test
    void theKnownPlatformDivergencesAreExactlyTheMutantsKeptPerWidth() {
        assertEquals(new TreeSet<>(JpegMutationCorpus.PLATFORM_DIVERGENCES), new TreeSet<>(goldens.perWidthKeys()),
                "the mutants whose golden is kept per INT32 width are not the listed platform divergences");
        for (String id : goldens.perWidthKeys()) {
            for (int width : JpegGoldens.WIDTHS) {
                if (goldens.raw(JpegGoldens.widthKey(id, width)) == null) {
                    fail(id + " is a known platform divergence without a golden for a " + width + "-bit INT32");
                }
            }
        }
    }
}
