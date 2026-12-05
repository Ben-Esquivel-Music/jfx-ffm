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

import com.sun.javafx.iio.jpeg.ijg.IjgShim;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The message catalogue and the message formatter of the Java port of the IJG decoder.
 * <p>
 * The texts of {@code IOException}s and listener warnings are those of {@code jerror.h}, formatted by
 * {@code format_message}. The catalogue is compared with {@code jpeg-message-catalogue.txt}, the message table of
 * {@code jerror.h} of IJG libjpeg 10 as its header records it, the formatter with what C's
 * {@code sprintf} prints for the conversions the catalogue uses, and the parameter count of every message the port
 * raises with the number of conversions in its text: the port drops libjpeg's trace messages, which is only safe
 * while no raised message reads a parameter that only an earlier message set.
 */
public class JErrorCatalogueTest {

    private static final Path PORT = Path.of("src/main/java/com/sun/javafx/iio/jpeg/ijg");

    /** The message table of {@code jerror.h}, kept as a test resource next to the JPEG goldens. */
    static final String MESSAGE_RESOURCE = "jpeg-message-catalogue.txt";

    private static final Pattern SITE = Pattern.compile(
            "\\.(errexit[0-9s]?|warnms[0-9]?)\\(\\s*(?:JError\\.)?(J[A-Z0-9_]+)");

    /**
     * The messages the port raises ({@code ERREXIT*} and {@code WARNMS*} sites of the ported {@code .c} files),
     * with the number of parameters each site passes. The number of conversions in each text must equal it.
     */
    private static final Map<String, Integer> ARITY = arity();

    private static Map<String, Integer> arity() {
        Map<String, Integer> arity = new LinkedHashMap<>();
        arity.put("JERR_ARITH_NOTIMPL", 0);
        arity.put("JERR_BAD_BUFFER_MODE", 0);
        arity.put("JERR_BAD_COMPONENT_ID", 1);
        arity.put("JERR_BAD_DCTSIZE", 2);
        arity.put("JERR_BAD_HUFF_TABLE", 0);
        arity.put("JERR_BAD_J_COLORSPACE", 0);
        arity.put("JERR_BAD_LENGTH", 0);
        arity.put("JERR_BAD_MCU_SIZE", 0);
        arity.put("JERR_BAD_POOL_ID", 1);
        arity.put("JERR_BAD_PRECISION", 1);
        arity.put("JERR_BAD_PROGRESSION", 4);
        arity.put("JERR_BAD_SAMPLING", 0);
        arity.put("JERR_BAD_STATE", 1);
        arity.put("JERR_BAD_VIRTUAL_ACCESS", 0);
        arity.put("JERR_CCIR601_NOTIMPL", 0);
        arity.put("JERR_COMPONENT_COUNT", 2);
        arity.put("JERR_CONVERSION_NOTIMPL", 0);
        arity.put("JERR_DHT_INDEX", 1);
        arity.put("JERR_DQT_INDEX", 1);
        arity.put("JERR_EMPTY_IMAGE", 0);
        arity.put("JERR_EOI_EXPECTED", 0);
        arity.put("JERR_FRACT_SAMPLE_NOTIMPL", 0);
        arity.put("JERR_IMAGE_TOO_BIG", 1);
        arity.put("JERR_NO_HUFF_TABLE", 1);
        arity.put("JERR_NO_IMAGE", 0);
        arity.put("JERR_NO_QUANT_TABLE", 1);
        arity.put("JERR_NO_SOI", 2);
        arity.put("JERR_OUT_OF_MEMORY", 1);
        arity.put("JERR_SOF_BEFORE", 1);
        arity.put("JERR_SOF_DUPLICATE", 0);
        arity.put("JERR_SOF_NO_SOS", 0);
        arity.put("JERR_SOF_UNSUPPORTED", 1);
        arity.put("JERR_SOI_DUPLICATE", 0);
        arity.put("JERR_TOO_LITTLE_DATA", 0);
        arity.put("JERR_UNKNOWN_MARKER", 1);
        arity.put("JERR_WIDTH_OVERFLOW", 0);
        arity.put("JWRN_ADOBE_XFORM", 1);
        arity.put("JWRN_BOGUS_PROGRESSION", 2);
        arity.put("JWRN_EXTRANEOUS_DATA", 2);
        arity.put("JWRN_HIT_MARKER", 0);
        arity.put("JWRN_HUFF_BAD_CODE", 0);
        arity.put("JWRN_JFIF_MAJOR", 2);
        arity.put("JWRN_MUST_RESYNC", 2);
        arity.put("JWRN_NOT_SEQUENTIAL", 0);
        arity.put("JWRN_TOO_MUCH_DATA", 0);
        return Map.copyOf(arity);
    }

    /** The catalogue holds the texts of {@code jpeg-message-catalogue.txt}, byte for byte, in code order. */
    @Test
    void theCatalogueIsTheOneOfTheMessageResource() {
        List<Message> resource = messageResource();
        String[] catalogue = IjgShim.messageCatalogue();
        assertEquals(resource.stream().map(Message::text).toList(), List.of(catalogue),
                "JError.MESSAGES is not the message table of " + MESSAGE_RESOURCE);
        System.out.println("compared " + catalogue.length + " catalogue texts with " + MESSAGE_RESOURCE);
        assertTrue(catalogue.length > 0, "the catalogue compared nothing");
    }

    /** Every message code the port declares has the number {@code jpeg-message-catalogue.txt} gives it. */
    @Test
    void theMessageCodesAreThoseOfTheMessageResource() {
        List<Message> resource = messageResource();
        Map<String, Integer> numbers = new LinkedHashMap<>();
        for (Message message : resource) {
            numbers.put(message.name(), message.code());
        }
        Map<String, Integer> codes = IjgShim.messageCodes();
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, Integer> code : codes.entrySet()) {
            int expected = code.getKey().equals("JMSG_LASTMSGCODE") ? resource.size()
                    : numbers.getOrDefault(code.getKey(), -1);
            if (expected != code.getValue()) {
                wrong.add(code.getKey() + " is " + code.getValue() + ", " + MESSAGE_RESOURCE + " makes it " + expected);
            }
        }
        System.out.println("compared " + codes.size() + " message codes with " + MESSAGE_RESOURCE);
        assertTrue(codes.size() > resource.size() / 2, () -> "the port declares only " + codes.size() + " codes");
        assertEquals(List.of(), wrong, "message codes that differ from " + MESSAGE_RESOURCE);
    }

    /**
     * {@code format_message} prints each conversion as C's {@code sprintf} does: these are the strings a
     * GCC/glibc build of the same calls printed. {@code java.util.Formatter} differs from all of them for a
     * negative value or a zero-padded one.
     */
    @Test
    void theFormatterPrintsAsSprintfDoes() {
        Map<String, Integer> codes = IjgShim.messageCodes();
        List<Object[]> cases = List.of(
                new Object[] {"JWRN_JFIF_MAJOR", new int[] {1, -5}, null, "Warning: unknown JFIF revision number 1.-5"},
                new Object[] {"JWRN_JFIF_MAJOR", new int[] {1, 5}, null, "Warning: unknown JFIF revision number 1.05"},
                new Object[] {"JERR_DAC_VALUE", new int[] {-1}, null, "Bogus DAC value 0xffffffff"},
                new Object[] {"JERR_IMAGE_TOO_BIG", new int[] {-1}, null,
                    "Maximum supported image dimension is 4294967295 pixels"},
                new Object[] {"JERR_NO_HUFF_TABLE", new int[] {0x1ff}, null, "Huffman table 0x1ff was not defined"},
                new Object[] {"JERR_NO_HUFF_TABLE", new int[] {7}, null, "Huffman table 0x07 was not defined"},
                new Object[] {"JWRN_EXTRANEOUS_DATA", new int[] {-3, 0xd9}, null,
                    "Corrupt JPEG data: 4294967293 extraneous bytes before marker 0xd9"},
                new Object[] {"JTRC_HUFFBITS", new int[] {1, -22, 333, 4444, 0, 5, -1, 7}, null,
                    "          1 -22 333 4444   0   5  -1   7"},
                new Object[] {"JTRC_QUANTVALS", new int[] {1, -1, 333, 4444, 0, 5, 99999, 7}, null,
                    "           1 4294967295  333 4444    0    5 99999    7"},
                new Object[] {"JERR_BAD_DROP_SAMPLING", new int[] {2, 1, 2, 3, 4, 65}, null,
                    "Component index 2: mismatching sampling ratio 1:2, 3:4, A"},
                new Object[] {"JTRC_ADOBE", new int[] {100, 0x8000, -2, 1}, null,
                    "Adobe APP14 marker: version 100, flags 0x8000 0xfffffffe, transform 1"},
                new Object[] {"JERR_SOF_BEFORE", new int[0], "SOS", "Invalid JPEG file structure: SOS before SOF"},
                new Object[] {"JERR_NO_SOI", new int[] {0x47, 0x49}, null, "Not a JPEG file: starts with 0x47 0x49"});
        List<String> wrong = new ArrayList<>();
        for (Object[] c : cases) {
            String actual = IjgShim.formatMessage(codes.get((String) c[0]), (int[]) c[1], (String) c[2]);
            if (!c[3].equals(actual)) {
                wrong.add(c[0] + ": sprintf printed \"" + c[3] + "\", the port prints \"" + actual + "\"");
            }
        }
        String bogus = IjgShim.formatMessage(200, new int[0], null);
        if (!"Bogus message code 200".equals(bogus)) {
            wrong.add("code 200: sprintf printed \"Bogus message code 200\", the port prints \"" + bogus + "\"");
        }
        System.out.println("compared " + (cases.size() + 1) + " formatted messages");
        assertEquals(List.of(), wrong, "format_message differs from sprintf");
    }

    /** Every message the port raises has exactly as many conversions as the parameters its sites pass. */
    @Test
    void everyRaisedMessageReadsExactlyTheParametersItsSitesSet() {
        Map<String, Integer> codes = IjgShim.messageCodes();
        String[] catalogue = IjgShim.messageCatalogue();
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : ARITY.entrySet()) {
            Integer code = codes.get(entry.getKey());
            if (code == null) {
                wrong.add(entry.getKey() + " is not a message code of the port");
                continue;
            }
            int conversions = conversions(catalogue[code]);
            if (conversions != entry.getValue()) {
                wrong.add(entry.getKey() + " \"" + catalogue[code] + "\" has " + conversions
                        + " conversions, its sites pass " + entry.getValue() + " parameters");
            }
        }
        System.out.println("compared the conversions of " + ARITY.size() + " raised messages");
        assertTrue(ARITY.size() > 0, "the arity table is empty");
        assertEquals(List.of(), wrong, "messages whose text and parameter count disagree");
    }

    /**
     * Every {@code errexit*} and {@code warnms*} call in the port raises a message of the arity table with the
     * number of parameters the table gives it, and every message of the table is raised by at least one call, so
     * the table above is exactly the port's and not a copy of the design.
     */
    @Test
    void everyRaiseSiteOfThePortIsInTheArityTable() throws IOException {
        List<String> wrong = new ArrayList<>();
        TreeSet<String> raised = new TreeSet<>();
        int sites = 0;
        List<Path> sources;
        try (Stream<Path> files = Files.list(PORT)) {
            sources = files.filter(file -> file.toString().endsWith(".java")).sorted().toList();
        }
        for (Path source : sources) {
            String text = Files.readString(source, StandardCharsets.UTF_8);
            Matcher site = SITE.matcher(text);
            while (site.find()) {
                sites++;
                String code = site.group(2);
                raised.add(code);
                int passed = parameters(site.group(1));
                Integer expected = ARITY.get(code);
                if (expected == null) {
                    wrong.add(source.getFileName() + ": " + site.group(1) + "(" + code + ") raises a message the"
                            + " arity table does not list");
                } else if (expected != passed) {
                    wrong.add(source.getFileName() + ": " + site.group(1) + "(" + code + ") passes " + passed
                            + " parameters, the table says " + expected);
                }
            }
        }
        TreeSet<String> unraised = new TreeSet<>(ARITY.keySet());
        unraised.removeAll(raised);
        System.out.println("compared " + sites + " raise sites in " + sources.size() + " files; " + raised.size()
                + " codes raised; codes of the table that no site raises: " + unraised);
        assertTrue(sites > 0, () -> "no errexit or warnms call found under " + PORT.toAbsolutePath());
        assertEquals(List.of(), wrong, "raise sites that disagree with the arity table");
        assertEquals(List.of(), List.copyOf(unraised), "messages of the arity table that the port never raises");
    }

    /** One line of {@code jpeg-message-catalogue.txt}: a message's name, code and text. */
    record Message(String name, int code, String text) {
    }

    /** {@code jpeg-message-catalogue.txt}, every line checked to hold the next code. */
    private static List<Message> messageResource() {
        byte[] raw = JpegTestSupport.resourceBytes(MESSAGE_RESOURCE);
        if (raw == null) {
            throw new AssertionError(JpegTestSupport.RESOURCE_PREFIX + MESSAGE_RESOURCE + " is not on the classpath");
        }
        List<Message> messages = new ArrayList<>();
        for (String line : new String(raw, StandardCharsets.US_ASCII).split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] fields = line.split(" ", 3);
            if (fields.length != 3 || !fields[1].equals(Integer.toString(messages.size()))) {
                fail(MESSAGE_RESOURCE + " has a line that is not \"<name> " + messages.size() + " <text>\": " + line);
            }
            messages.add(new Message(fields[0], messages.size(), fields[2]));
        }
        return messages;
    }

    private static int conversions(String format) {
        int count = 0;
        for (int i = 0; i < format.length() - 1; i++) {
            if (format.charAt(i) == '%') {
                count++;
            }
        }
        return count;
    }

    private static int parameters(String method) {
        if (method.equals("errexits")) {
            return 1;
        }
        char last = method.charAt(method.length() - 1);
        return Character.isDigit(last) ? last - '0' : 0;
    }
}
