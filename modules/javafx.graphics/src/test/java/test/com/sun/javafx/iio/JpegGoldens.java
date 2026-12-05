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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The golden file: the record of what the JNI JPEG decoder did, captured before any of it was
 * rewritten.
 * <p>
 * Deliberately not {@link java.util.Properties}. Properties applies its own backslash unescaping on
 * read and its own escaping on write, which would fight the escaping this format needs for the
 * recorded callback sequences, and it writes a timestamp comment that makes every regeneration look
 * like a change. This format is one {@code key=value} per line, {@code #} comments, values escaped
 * for backslash, newline, carriage return and the {@code ;} that separates list elements.
 * <p>
 * A golden is evidence, not a fixture. A capture only extends one ({@link #extend}): it has to
 * reproduce every value the file holds and adds values only for cases the file does not have yet, and
 * no test writes unless a capture is asked for. If the Java decoder disagrees with a golden, the
 * disagreement is the finding.
 */
final class JpegGoldens {

    /** Stands in for a null value, which the flat format cannot otherwise distinguish from "". */
    static final String NULL = "#null";

    /** Separates the elements of a recorded callback sequence. */
    private static final char SEPARATOR = ';';

    /**
     * The width of {@code INT32}, which the C build declared {@code long} ({@code jmorecfg.h:252}): 32 bits on
     * Windows (LLP64), 64 bits on Linux and macOS (LP64). The IDCT computes in {@code INT32}, so input that
     * drives it out of 32-bit range decodes differently on the two, and its golden is kept once per width.
     */
    static final int INT32_WIDTH = System.getProperty("os.name", "").startsWith("Windows") ? 32 : 64;

    /** The widths a golden can be kept for, in the order the file lists them. */
    static final List<Integer> WIDTHS = List.of(32, 64);

    private static final Pattern PER_WIDTH_KEY = Pattern.compile("(.+)\\[w(32|64)]");

    /** The keys that say where the values were captured; no capture changes them. */
    private static final String CAPTURE_PREFIX = "capture.";

    private final Map<String, String> values;
    private final Map<String, String> raw;
    private final Set<String> perWidthKeys;

    private JpegGoldens(Map<String, String> raw) {
        this.raw = raw;
        this.values = new LinkedHashMap<>();
        this.perWidthKeys = new TreeSet<>();
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            Matcher perWidth = PER_WIDTH_KEY.matcher(entry.getKey());
            if (!perWidth.matches()) {
                values.put(entry.getKey(), entry.getValue());
                continue;
            }
            String key = perWidth.group(1);
            if (raw.containsKey(key)) {
                throw new IllegalArgumentException("the golden file has " + key + " both once and per width");
            }
            perWidthKeys.add(key);
            if (Integer.parseInt(perWidth.group(2)) == INT32_WIDTH) {
                values.put(key, entry.getValue());
            }
        }
    }

    /** {@code key} as it is written for the values of one {@code INT32} width. */
    static String widthKey(String key, int width) {
        return key + "[w" + width + "]";
    }

    /**
     * Reads the golden file from the classpath.
     *
     * @throws AssertionError if it is absent; the message says to restore the file, because no capture
     *         can write a golden anew, and an absent golden is never a reason to skip
     */
    static JpegGoldens load() {
        return load(JpegTestSupport.GOLDEN_FILE);
    }

    /** Reads the golden file {@code file} of the corpus directory from the classpath. */
    static JpegGoldens load(String file) {
        byte[] raw = JpegTestSupport.resourceBytes(file);
        if (raw == null) {
            throw new AssertionError("no JPEG golden file on the classpath ("
                    + JpegTestSupport.RESOURCE_PREFIX + file + ")."
                    + " These tests compare the decoder against values the C decoder of commit "
                    + JpegCorpusGenerator.C_COMMIT + " produced, and with no golden passing would mean nothing."
                    + " A capture only extends a golden file and never writes one anew: restore"
                    + " modules/javafx.graphics/src/test/resources/test/com/sun/javafx/iio/jpeg/" + file
                    + " from version control.");
        }
        return new JpegGoldens(parse(new String(raw, StandardCharsets.UTF_8)));
    }

    static JpegGoldens of(Map<String, String> values) {
        return new JpegGoldens(new LinkedHashMap<>(values));
    }

    /**
     * The keys whose value is kept once per {@code INT32} width. {@link #get} and {@link #require} answer
     * them with the value of this platform's width.
     */
    Set<String> perWidthKeys() {
        return Set.copyOf(perWidthKeys);
    }

    /** The value of {@code key} as the file holds it, per-width keys included; {@code null} if absent. */
    String raw(String key) {
        return raw.get(key);
    }

    /** Every key as the file holds it, in file order. */
    List<String> rawKeys() {
        return List.copyOf(raw.keySet());
    }

    /**
     * This golden file extended by a capture from the Java decoder, which can add values but never change one: the
     * file's values were captured from the C decoder, and nothing else can stand in for them now.
     * <p>
     * Every captured value whose key the file holds must equal the file's, and every key of the file must be
     * captured again, except the {@code capture.*} keys, the values of the other {@code INT32} width and the keys
     * in {@code notProducedHere}; all of those stay as they are. A key in {@code summaryKeys} describes the
     * corpus as a whole and takes the captured value, which may differ from the file's only when the capture adds
     * values. The added values follow the file's, by group, each group after
     * {@code capture.java<width>.<group>}, which names the Java decoder that captured them.
     *
     * @param captured this capture's values by group (a corpus member, say), in order; a value kept per width
     *        under this platform's {@link #widthKey}
     * @throws AssertionError naming every value of the file that the capture does not reproduce
     */
    Map<String, String> extend(Map<String, Map<String, String>> captured, Set<String> summaryKeys,
            Set<String> notProducedHere) {
        Set<String> produced = new HashSet<>();
        Map<String, Map<String, String>> added = new LinkedHashMap<>();
        Map<String, String> summaries = new LinkedHashMap<>();
        List<String> notReproduced = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> group : captured.entrySet()) {
            for (Map.Entry<String, String> entry : group.getValue().entrySet()) {
                String key = entry.getKey();
                String stored = raw.get(key);
                produced.add(key);
                if (summaryKeys.contains(key)) {
                    summaries.put(key, entry.getValue());
                } else if (stored == null) {
                    added.computeIfAbsent(group.getKey(), name -> new LinkedHashMap<>()).put(key, entry.getValue());
                } else if (!stored.equals(entry.getValue())) {
                    notReproduced.add(key + ": golden " + stored + ", now " + entry.getValue());
                }
            }
        }
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            String key = entry.getKey();
            if (!produced.contains(key) && !key.startsWith(CAPTURE_PREFIX) && !otherWidth(key)
                    && !notProducedHere.contains(key)) {
                notReproduced.add(key + ": golden " + entry.getValue() + ", no longer produced");
            }
        }
        for (Map.Entry<String, String> summary : summaries.entrySet()) {
            String stored = raw.get(summary.getKey());
            if (stored == null || (added.isEmpty() && !stored.equals(summary.getValue()))) {
                notReproduced.add(summary.getKey() + ": golden " + stored + ", now " + summary.getValue());
            }
        }
        if (!notReproduced.isEmpty()) {
            throw new AssertionError(notReproduced.size() + " values of the golden file, captured from the C"
                    + " decoder, are not reproduced; a capture can add values but never change one:\n  "
                    + String.join("\n  ", notReproduced));
        }
        Map<String, String> extended = new LinkedHashMap<>(raw);
        extended.putAll(summaries);
        for (Map.Entry<String, Map<String, String>> group : added.entrySet()) {
            extended.put(CAPTURE_PREFIX + "java" + INT32_WIDTH + "." + group.getKey(), javaProvenance());
            extended.putAll(group.getValue());
        }
        return extended;
    }

    /** What a capture from the Java decoder records about itself. */
    static String javaProvenance() {
        return "the Java decoder of com.sun.javafx.iio.jpeg.ijg, " + System.getProperty("java.vm.name") + " "
                + System.getProperty("java.version") + " on " + System.getProperty("os.name") + " "
                + System.getProperty("os.arch");
    }

    /** Whether {@code key} holds a value of the other platform's {@code INT32} width. */
    private static boolean otherWidth(String key) {
        Matcher perWidth = PER_WIDTH_KEY.matcher(key);
        return perWidth.matches() && Integer.parseInt(perWidth.group(2)) != INT32_WIDTH;
    }

    /**
     * @throws AssertionError if {@code key} was never captured, naming the keys that were - a golden
     *         that does not cover a case cannot be made to cover it by relaxing the test
     */
    String require(String key) {
        String value = values.get(key);
        if (value == null) {
            throw new AssertionError("the golden file has no entry for \"" + key + "\". It was"
                    + " captured from a build that did not produce this case, so there is nothing to"
                    + " compare against. Keys present with the same prefix: " + near(key));
        }
        return value;
    }

    boolean has(String key) {
        return values.containsKey(key);
    }

    /** The value, or {@code null} if absent. */
    String get(String key) {
        return values.get(key);
    }

    /** Keys starting with {@code prefix}, sorted, for exhaustiveness checks. */
    List<String> keysWithPrefix(String prefix) {
        List<String> matching = new ArrayList<>();
        for (String key : new TreeSet<>(values.keySet())) {
            if (key.startsWith(prefix)) {
                matching.add(key);
            }
        }
        return matching;
    }

    private String near(String key) {
        int dot = key.indexOf('.');
        String prefix = dot < 0 ? key : key.substring(0, dot + 1);
        List<String> matching = keysWithPrefix(prefix);
        return matching.isEmpty() ? new TreeSet<>(values.keySet()).toString() : matching.toString();
    }

    // ---------------------------------------------------------------------------------------------
    // Format
    // ---------------------------------------------------------------------------------------------

    static Map<String, String> parse(String text) {
        Map<String, String> parsed = new LinkedHashMap<>();
        int line = 0;
        for (String raw : text.split("\n", -1)) {
            line++;
            String entry = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            if (entry.isBlank() || entry.startsWith("#")) {
                continue;
            }
            int equals = entry.indexOf('=');
            if (equals < 1) {
                throw new IllegalArgumentException("golden file line " + line + " is not key=value: "
                        + entry);
            }
            String key = entry.substring(0, equals);
            if (parsed.put(key, unescape(entry.substring(equals + 1))) != null) {
                throw new IllegalArgumentException("golden file line " + line + " repeats key " + key);
            }
        }
        return parsed;
    }

    static String format(Map<String, String> values, List<String> header) {
        StringBuilder text = new StringBuilder(4096);
        for (String comment : header) {
            text.append('#');
            if (!comment.isEmpty()) {
                text.append(' ').append(comment);
            }
            text.append('\n');
        }
        for (Map.Entry<String, String> entry : values.entrySet()) {
            text.append(entry.getKey()).append('=').append(escape(entry.getValue())).append('\n');
        }
        return text.toString();
    }

    /** Joins recorded events; elements are escaped, so a message containing {@code ;} survives. */
    static String joinList(List<String> elements) {
        StringBuilder joined = new StringBuilder();
        for (String element : elements) {
            if (joined.length() > 0) {
                joined.append(SEPARATOR);
            }
            joined.append(escapeElement(element == null ? NULL : element));
        }
        return joined.toString();
    }

    static List<String> splitList(String value) {
        List<String> elements = new ArrayList<>();
        if (value.isEmpty()) {
            return elements;
        }
        StringBuilder element = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (escaped) {
                element.append(c == 's' ? SEPARATOR : c);
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == SEPARATOR) {
                elements.add(element.toString());
                element.setLength(0);
            } else {
                element.append(c);
            }
        }
        elements.add(element.toString());
        return elements;
    }

    private static String escapeElement(String element) {
        return element.replace("\\", "\\\\").replace(String.valueOf(SEPARATOR), "\\s");
    }

    private static String escape(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> escaped.append("\\\\");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                default -> escaped.append(c);
            }
        }
        return escaped.toString();
    }

    private static String unescape(String value) {
        StringBuilder plain = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '\\' || i + 1 >= value.length()) {
                plain.append(c);
                continue;
            }
            char next = value.charAt(++i);
            switch (next) {
                case 'n' -> plain.append('\n');
                case 'r' -> plain.append('\r');
                case '\\' -> plain.append('\\');
                default -> plain.append('\\').append(next);
            }
        }
        return plain.toString();
    }
}
