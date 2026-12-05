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

import java.io.IOException;

/**
 * What the decoder needs from its caller: the stream and the listener. Every method is called synchronously
 * on the thread inside {@link IioDecoder}'s entry points.
 */
public interface IioCallbacks {

    /** {@code InputStream.read} semantics: the bytes read, or 0 or a negative value at end of stream. */
    int read(byte[] buffer, int offset, int length) throws IOException;

    /** {@code InputStream.skip} semantics: the bytes skipped; 0 or less is treated as end of stream. */
    long skip(long count) throws IOException;

    /**
     * A libjpeg warning, whose exceptions are swallowed, or {@code null} for the missing EOI, whose exceptions
     * abort the decode.
     */
    void emitWarning(String message);

    /** Called before each scanline with its index and once more with the output height. */
    void updateProgress(int scanline);
}
