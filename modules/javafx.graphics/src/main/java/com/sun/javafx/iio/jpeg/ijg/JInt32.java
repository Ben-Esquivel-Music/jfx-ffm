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

/*
 * This file is available under and governed by the GNU General Public
 * License version 2 only, as published by the Free Software Foundation.
 * However, the following notice accompanied the original version of this
 * file:
 *
 * jmorecfg.h:
 * Copyright (C) 1991-1997, Thomas G. Lane.
 * Modified 1997-2025 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

import com.sun.javafx.PlatformUtil;

/**
 * The C {@code long} of {@code jmorecfg.h}'s {@code INT32}: 32 bits on Windows (LLP64), 64 bits elsewhere
 * (LP64). Values are kept in a Java {@code long}; add, subtract and multiply commute with truncation, so
 * only the operations below need the platform's width to give the C result.
 */
final class JInt32 {

    /** True where C's long, and so INT32, is 32 bits (Windows, LLP64); false on LP64 (Linux, macOS). */
    static final boolean IS_32 = PlatformUtil.isWindows();

    private JInt32() {
    }

    /** The value a C long variable holds after this value was stored into it. */
    static long wrap(long v) {
        return IS_32 ? (int) v : v;
    }

    /** RIGHT_SHIFT / DESCALE's shift on an INT32 value. */
    static long shr(long v, int n) {
        return IS_32 ? ((int) v) >> n : v >> n;
    }

    /** Division of two INT32 values. */
    static long div(long a, long b) {
        return IS_32 ? (int) a / (int) b : a / b;
    }
}
