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
 * jmemmgr.c:
 * Copyright (C) 1991-1997, Thomas G. Lane.
 * Modified 2011-2019 by Guido Vollbeding.
 * jmemnobs.c:
 * Copyright (C) 1992-1996, Thomas G. Lane.
 * Modified 2019 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Arrays;

import static com.sun.javafx.iio.jpeg.ijg.JConsts.DCTSIZE2;

/**
 * Port of {@code jmemmgr.c} and {@code jmemnobs.c} of IJG libjpeg 10. The pools are the Java heap: an object
 * is a plain {@code new} owned by whatever C stores the pointer in, and the garbage collector frees it. What
 * stays are the request-size checks and the out-of-memory codes, so a request C refuses fails here with the
 * same message. The {@code JPEGMEM} variable, and with it the backing store, is left out: the decoder behaves as
 * C does with the variable unset. The whole-image coefficient arrays live off the heap, in the decode's
 * {@link Arena}.
 */
final class JMemMgr {

    static final long MAX_ALLOC_CHUNK = 1_000_000_000L;
    /** Both pool headers are a pointer and two {@code size_t} unioned with a double: 24 bytes on 64-bit. */
    static final long SIZEOF_POOL_HDR = 24;
    static final long ALIGN_TYPE_SIZE = 8;
    /** Upper bound of every struct C allocates per component or per row, for the request-size checks. */
    static final long SIZEOF_STRUCT_BOUND = 128;
    /** {@code SIZEOF(JSAMPROW)}, a pointer. */
    static final long SIZEOF_POINTER = 8;
    static final long SIZEOF_INT = 4;
    /** {@code SIZEOF(JBLOCK)}: 64 coefficients of 2 bytes. */
    static final long SIZEOF_JBLOCK = DCTSIZE2 * 2;

    /**
     * {@code jvirt_barray_control}: a whole-image array of coefficient blocks. The array itself is
     * {@link #backing}, in the arena; {@link #window} holds {@link #rowsInMem} of its rows on the heap, where the
     * decoder reads and writes them. C keeps the whole array in memory and never moves its buffer, so its
     * {@code first_undef_row} also limits what its backing-store transfer copies; the window moves, so
     * {@link #load} and {@link #flush} copy every row of the window that lies in the array. A row nobody has
     * written then comes back as zeros: before the first flush there is no backing and {@link #load} zeroes the
     * window, and the backing arrives zeroed and only a flush writes it.
     * <p>
     * The backing is allocated at the first flush, not when the array is realized: C only reserves the array
     * when it realizes it and touches a row at its first access, so a file that fails or ends before any row
     * leaves the window costs no memory. When the system cannot provide the array, "Insufficient memory
     * (case 4)" therefore comes at that flush, and an error earlier in the stream is reported instead.
     */
    static final class JVirtBarray {
        /** Total virtual array height. */
        int rowsInArray;
        /** Width of the array and of the window. */
        int blocksperrow;
        /** Most rows accessed at once. */
        int maxaccess;
        /** Height of the window. */
        int rowsInMem;
        /** First row of the array in the window. */
        int curStartRow;
        /** First row that has not been written. */
        int firstUndefRow;
        boolean preZero;
        /** Whether the window holds data not yet flushed to the backing. */
        boolean dirty;
        JVirtBarray next;
        /** The decode's arena, set when the array is realized. */
        Arena arena;
        /** The whole array; {@code null} until the window is flushed for the first time. */
        MemorySegment backing;
        /** The C {@code mem_buffer}; {@code null} until the array is realized. */
        short[][] window;

        /** Reads the window from the backing (the read half of {@code do_barray_io}). */
        void load() {
            int count = blocksperrow * DCTSIZE2;
            long rowBytes = (long) blocksperrow * SIZEOF_JBLOCK;
            for (int i = 0; i < rowsInMem && curStartRow + i < rowsInArray; i++) {
                if (backing == null) {
                    Arrays.fill(window[i], (short) 0);
                } else {
                    MemorySegment.copy(backing, ValueLayout.JAVA_SHORT, (curStartRow + i) * rowBytes, window[i],
                            0, count);
                }
            }
        }

        /**
         * Writes the window to the backing (the write half of {@code do_barray_io}), allocating the backing for
         * the whole array first if there is none yet; an {@link OutOfMemoryError} of that allocation is left to
         * the caller.
         */
        void flush() {
            if (backing == null) {
                backing = arena.allocate((long) rowsInArray * blocksperrow * SIZEOF_JBLOCK, 2);
            }
            int count = blocksperrow * DCTSIZE2;
            long rowBytes = (long) blocksperrow * SIZEOF_JBLOCK;
            for (int i = 0; i < rowsInMem && curStartRow + i < rowsInArray; i++) {
                MemorySegment.copy(window[i], 0, backing, ValueLayout.JAVA_SHORT, (curStartRow + i) * rowBytes,
                        count);
            }
        }
    }

    private final JError err;

    /** The virtual arrays of the image pool, the last requested first. */
    private JVirtBarray virtBarrayList;

    /** {@code jinit_memory_mgr}. */
    JMemMgr(JError err) {
        this.err = err;
    }

    /** {@code out_of_memory}: "Insufficient memory (case which)". */
    JpegError outOfMemory(int which) {
        return err.errexit1(JError.JERR_OUT_OF_MEMORY, which);
    }

    /** The request-size check of {@code alloc_small}, for a C request of {@code sizeofobject} bytes. */
    void checkSmall(long sizeofobject) {
        if (sizeofobject > MAX_ALLOC_CHUNK - SIZEOF_POOL_HDR) {
            throw outOfMemory(1);
        }
    }

    /** The request-size check of {@code alloc_large}, for a C request of {@code sizeofobject} bytes. */
    void checkLarge(long sizeofobject) {
        if (sizeofobject > MAX_ALLOC_CHUNK - SIZEOF_POOL_HDR) {
            throw outOfMemory(3);
        }
    }

    /**
     * {@code alloc_large} of a C request of {@code sizeofobject} bytes whose data is a byte array of
     * {@code length} bytes; a failed allocation is case 4, as {@code jpeg_get_large} failing is in C.
     */
    byte[] allocLargeBytes(long sizeofobject, int length) {
        checkLarge(sizeofobject);
        try {
            return new byte[length];
        } catch (OutOfMemoryError e) {
            throw outOfMemory(4);
        }
    }

    /**
     * {@code alloc_sarray}: a 2-D sample array of {@code numrows} rows of {@code samplesperrow} samples. C
     * allocates the rows in chunks; here each row is its own array, and a failed row is case 4 as a failed chunk
     * is in C.
     */
    byte[][] allocSarray(int samplesperrow, int numrows) {
        if (samplesperrow == 0) {
            throw err.errexit(JError.JERR_WIDTH_OVERFLOW);
        }

        long ltemp = (MAX_ALLOC_CHUNK - SIZEOF_POOL_HDR) / Integer.toUnsignedLong(samplesperrow);
        if (ltemp <= 0) {
            throw err.errexit(JError.JERR_WIDTH_OVERFLOW);
        }
        long rowsperchunk;
        if (ltemp < Integer.toUnsignedLong(numrows)) {
            rowsperchunk = ltemp;
        } else {
            rowsperchunk = Integer.toUnsignedLong(numrows);
        }

        checkSmall((long) numrows * SIZEOF_POINTER);
        byte[][] result = new byte[numrows][];

        int currow = 0;
        while (currow < numrows) {
            rowsperchunk = Math.min(rowsperchunk, numrows - currow);
            checkLarge(rowsperchunk * Integer.toUnsignedLong(samplesperrow));
            try {
                for (long i = rowsperchunk; i > 0; i--) {
                    result[currow++] = new byte[samplesperrow];
                }
            } catch (OutOfMemoryError e) {
                throw outOfMemory(4);
            }
        }

        return result;
    }

    /**
     * The checks of {@code alloc_barray} for a 2-D coefficient-block array of {@code numrows} rows of
     * {@code blocksperrow} blocks, in C's order: the width, the row-pointer array and each chunk of rows.
     */
    private void checkBarray(int blocksperrow, int numrows) {
        if (blocksperrow == 0) {
            throw err.errexit(JError.JERR_WIDTH_OVERFLOW);
        }

        long ltemp = (MAX_ALLOC_CHUNK - SIZEOF_POOL_HDR) / (Integer.toUnsignedLong(blocksperrow) * SIZEOF_JBLOCK);
        if (ltemp <= 0) {
            throw err.errexit(JError.JERR_WIDTH_OVERFLOW);
        }
        long rowsperchunk;
        if (ltemp < Integer.toUnsignedLong(numrows)) {
            rowsperchunk = ltemp;
        } else {
            rowsperchunk = Integer.toUnsignedLong(numrows);
        }

        checkSmall((long) numrows * SIZEOF_POINTER);

        long currow = 0;
        while (currow < numrows) {
            rowsperchunk = Math.min(rowsperchunk, numrows - currow);
            checkLarge(rowsperchunk * Integer.toUnsignedLong(blocksperrow) * SIZEOF_JBLOCK);
            currow += rowsperchunk;
        }
    }

    /** {@code request_virt_barray}: a virtual 2-D coefficient-block array, realized later. */
    JVirtBarray requestVirtBarray(int poolId, boolean preZero, int blocksperrow, int numrows, int maxaccess) {
        if (poolId != JConsts.JPOOL_IMAGE) {
            throw err.errexit1(JError.JERR_BAD_POOL_ID, poolId);
        }

        JVirtBarray result = new JVirtBarray();

        result.window = null;
        result.rowsInArray = numrows;
        result.blocksperrow = blocksperrow;
        result.maxaccess = maxaccess;
        result.preZero = preZero;
        result.next = virtBarrayList;
        virtBarrayList = result;

        return result;
    }

    /**
     * {@code realize_virt_arrays}: makes the arrays {@code request_virt_barray} requested ready for access, each
     * at its full height, with its backing in {@code arena} at the first flush. Without {@code JPEGMEM},
     * {@code jpeg_mem_available} grants C the whole space, so C too keeps every array in memory at its full
     * height. A failed window is case 4, as a failed chunk of {@code alloc_barray} is in C.
     */
    void realizeVirtArrays(Arena arena) {
        for (JVirtBarray bptr = virtBarrayList; bptr != null; bptr = bptr.next) {
            if (bptr.window == null) {
                checkBarray(bptr.blocksperrow, bptr.rowsInArray);
                bptr.arena = arena;
                try {
                    bptr.rowsInMem = Math.min(bptr.maxaccess, bptr.rowsInArray);
                    bptr.window = new short[bptr.rowsInMem][bptr.blocksperrow * DCTSIZE2];
                } catch (OutOfMemoryError e) {
                    throw outOfMemory(4);
                }
                bptr.curStartRow = 0;
                bptr.firstUndefRow = 0;
                bptr.dirty = false;
            }
        }
    }

    /**
     * {@code access_virt_barray}: makes rows {@code startRow} to {@code startRow + numRows - 1} of {@code ptr}
     * accessible in its window and returns the window row of {@code startRow}; C's {@code buffer[i]} is
     * {@code ptr.window[base + i]}. The window moves as C's would if its array did not fit in memory.
     */
    int accessVirtBarray(JVirtBarray ptr, int startRow, int numRows, boolean writable) {
        int endRow = startRow + numRows;

        if (endRow > ptr.rowsInArray || numRows > ptr.maxaccess || ptr.window == null) {
            throw err.errexit(JError.JERR_BAD_VIRTUAL_ACCESS);
        }

        if (startRow < ptr.curStartRow || endRow > ptr.curStartRow + ptr.rowsInMem) {
            if (ptr.dirty) {
                try {
                    ptr.flush();
                } catch (OutOfMemoryError e) {
                    // A backing that cannot be allocated is a failed chunk of alloc_barray in C.
                    throw outOfMemory(4);
                }
                ptr.dirty = false;
            }
            // A target past the window is taken as a forward scan and starts the window; one before it as a
            // backward scan and ends it.
            if (startRow > ptr.curStartRow) {
                ptr.curStartRow = startRow;
            } else {
                long ltemp = (long) endRow - (long) ptr.rowsInMem;
                if (ltemp < 0) {
                    ltemp = 0;
                }
                ptr.curStartRow = (int) ltemp;
            }
            ptr.load();
        }

        // Only the rows the caller is about to access are pre-zeroed.
        if (ptr.firstUndefRow < endRow) {
            int undefRow;
            if (ptr.firstUndefRow < startRow) {
                // A writer must not skip rows; a reader may read ahead.
                if (writable) {
                    throw err.errexit(JError.JERR_BAD_VIRTUAL_ACCESS);
                }
                undefRow = startRow;
            } else {
                undefRow = ptr.firstUndefRow;
            }
            if (writable) {
                ptr.firstUndefRow = endRow;
            }
            if (ptr.preZero) {
                undefRow -= ptr.curStartRow;
                endRow -= ptr.curStartRow;
                while (undefRow < endRow) {
                    Arrays.fill(ptr.window[undefRow], (short) 0);
                    undefRow++;
                }
            } else {
                if (!writable) {
                    throw err.errexit(JError.JERR_BAD_VIRTUAL_ACCESS);
                }
            }
        }
        if (writable) {
            ptr.dirty = true;
        }
        return startRow - ptr.curStartRow;
    }

    /** {@code free_pool}: the objects of the pool are left to the garbage collector. */
    void freePool(int poolId) {
        if (poolId < 0 || poolId >= JConsts.JPOOL_NUMPOOLS) {
            throw err.errexit1(JError.JERR_BAD_POOL_ID, poolId);
        }

        if (poolId == JConsts.JPOOL_IMAGE) {
            virtBarrayList = null;
        }
    }

    /** {@code self_destruct}. */
    void selfDestruct() {
        for (int pool = JConsts.JPOOL_NUMPOOLS - 1; pool >= JConsts.JPOOL_PERMANENT; pool--) {
            freePool(pool);
        }
    }
}
