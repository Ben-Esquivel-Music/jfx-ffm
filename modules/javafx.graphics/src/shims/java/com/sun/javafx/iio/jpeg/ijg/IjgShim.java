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

package com.sun.javafx.iio.jpeg.ijg;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Test access to the package-private message catalogue and formatter of {@link JError}, to the two IDCT
 * dispatchers of {@link JIdctInt}, and to a decode in an arena of the test's choosing. The tests reach it
 * through the {@code --add-exports javafx.graphics/com.sun.javafx.iio.jpeg.ijg=ALL-UNNAMED} line of
 * {@code src/test/addExports}; the module itself exports nothing of this package.
 */
public final class IjgShim {

    private IjgShim() {
    }

    /**
     * What {@link #decode} produced: the pixels, {@code width} x {@code height} x {@code components} bytes, or
     * {@code null} and the {@link IOException} the decode ended with; and the warnings in arrival order.
     */
    public record Decoded(byte[] pixels, int width, int height, int components, IOException failure,
            List<String> warnings) {
    }

    /**
     * Decodes {@code jpeg} at its natural size to the colour space the header suggests, with the coefficient
     * arrays in {@code arena}, with the calls and size checks of the loader's {@code load} in their order. The
     * arena stays open.
     */
    public static Decoded decode(byte[] jpeg, Arena arena) {
        ByteArrayInputStream input = new ByteArrayInputStream(jpeg);
        List<String> warnings = new ArrayList<>();
        IioCallbacks callbacks = new IioCallbacks() {
            @Override
            public int read(byte[] buffer, int offset, int length) {
                return input.read(buffer, offset, length);
            }

            @Override
            public long skip(long count) {
                return input.skip(count);
            }

            @Override
            public void emitWarning(String message) {
                warnings.add(message);
            }

            @Override
            public void updateProgress(int scanline) {
            }
        };

        IioDecoder decoder = null;
        try {
            decoder = IioDecoder.create(callbacks);
            IioDecoder.Geometry geometry = decoder.startDecompression(arena, decoder.outColorSpace(),
                    decoder.imageWidth(), decoder.imageHeight());
            int width = geometry.width();
            int height = geometry.height();
            int components = geometry.components();
            if (width < 0 || height < 0 || components < 0) {
                throw new IOException("negative dimension.");
            }
            if (width > (Integer.MAX_VALUE / components)) {
                throw new IOException("bad width.");
            }
            int stride = width * components;
            if (stride > (Integer.MAX_VALUE / height)) {
                throw new IOException("bad height.");
            }
            byte[] pixels = new byte[stride * height];
            decoder.decompress(false, pixels);
            return new Decoded(pixels, width, height, components, null, new ArrayList<>(warnings));
        } catch (IOException e) {
            return new Decoded(null, 0, 0, 0, e, new ArrayList<>(warnings));
        } finally {
            if (decoder != null) {
                decoder.dispose();
            }
        }
    }

    /** The {@code IDCT_*} selectors of {@link JIdctInt}, by name, in declaration order. */
    public static Map<String, Integer> idctMethods() {
        Map<String, Integer> methods = new LinkedHashMap<>();
        for (Field field : JIdctInt.class.getDeclaredFields()) {
            if (field.getName().startsWith("IDCT_") && field.getType() == int.class
                    && Modifier.isStatic(field.getModifiers())) {
                try {
                    methods.put(field.getName(), field.getInt(null));
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException("JIdctInt." + field.getName() + " is not readable", e);
                }
            }
        }
        return methods;
    }

    /** {@code JInt32.IS_32}: whether this platform's C {@code long}, and so {@code INT32}, has 32 bits. */
    public static boolean int32Is32Bits() {
        return JInt32.IS_32;
    }

    /**
     * The kernel {@code method} selects, from the kernels whose C {@code INT32} arithmetic is done in
     * {@code long} and narrowed through {@code JInt32}, as the decoder runs them where C's {@code long} has 64
     * bits. Where it has 32 ({@link #int32Is32Bits()}), the narrowing makes them compute what the {@code int}
     * twins compute.
     */
    public static void inverseDctLong(int method, int[] quant, short[] coef, byte[][] out, int outRow, int outCol,
            int[] ws, long[] ws32) {
        try {
            Dispatchers.LONG.invokeExact(method, quant, coef, 0, out, outRow, outCol, ws, ws32);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("inverseDctLong failed", e);
        }
    }

    /**
     * The kernel {@code method} selects, from the twins whose C {@code INT32} arithmetic is done in {@code int},
     * as the decoder runs them where C's {@code long} has 32 bits; the same on every platform.
     */
    public static void inverseDctInt32(int method, int[] quant, short[] coef, byte[][] out, int outRow, int outCol,
            int[] ws) {
        try {
            Dispatchers.INT32.invokeExact(method, quant, coef, 0, out, outRow, outCol, ws);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("inverseDctInt32 failed", e);
        }
    }

    /** The private dispatchers behind {@code JIdctInt.inverseDct}, looked up when a kernel test first needs them. */
    private static final class Dispatchers {
        static final MethodHandle LONG = find("inverseDctLong", MethodType.methodType(void.class, int.class,
                int[].class, short[].class, int.class, byte[][].class, int.class, int.class, int[].class,
                long[].class));
        static final MethodHandle INT32 = find("inverseDctInt32", MethodType.methodType(void.class, int.class,
                int[].class, short[].class, int.class, byte[][].class, int.class, int.class, int[].class));

        private static MethodHandle find(String name, MethodType type) {
            try {
                return MethodHandles.privateLookupIn(JIdctInt.class, MethodHandles.lookup())
                        .findStatic(JIdctInt.class, name, type);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("JIdctInt." + name + type + " is not reachable", e);
            }
        }
    }

    /** A copy of {@code JError.MESSAGES}, indexed by message code. */
    public static String[] messageCatalogue() {
        return JError.MESSAGES.clone();
    }

    /**
     * The message codes {@link JError} declares ({@code JMSG_*}, {@code JERR_*}, {@code JTRC_*},
     * {@code JWRN_*}), by name, in declaration order.
     */
    public static Map<String, Integer> messageCodes() {
        Map<String, Integer> codes = new LinkedHashMap<>();
        for (Field field : JError.class.getDeclaredFields()) {
            String name = field.getName();
            boolean code = name.startsWith("JMSG_") || name.startsWith("JERR_") || name.startsWith("JTRC_")
                    || name.startsWith("JWRN_");
            if (code && field.getType() == int.class && Modifier.isStatic(field.getModifiers())
                    && !name.equals("JMSG_STR_PARM_MAX")) {
                try {
                    codes.put(name, field.getInt(null));
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException("JError." + name + " is not readable", e);
                }
            }
        }
        return codes;
    }

    /**
     * {@code format_message} of a fresh error manager whose {@code msg_code} is {@code code}, whose integer
     * parameters are {@code parms} (at most eight, the rest 0) and whose string parameter is {@code string}.
     */
    public static String formatMessage(int code, int[] parms, String string) {
        JError err = new JError(null);
        err.msgCode = code;
        int[] values = Arrays.copyOf(parms, err.msgParmI.length);
        System.arraycopy(values, 0, err.msgParmI, 0, values.length);
        err.msgParmS = string;
        return err.formatMessage();
    }
}
