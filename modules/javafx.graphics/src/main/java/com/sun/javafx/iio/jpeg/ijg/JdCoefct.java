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
 * jdcoefct.c:
 * Copyright (C) 1994-1997, Thomas G. Lane.
 * Modified 2002-2020 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

import java.util.Arrays;

/**
 * Port of {@code jdcoefct.c} of IJG libjpeg 10: the coefficient buffer controller, between entropy decoding
 * and the inverse DCT. A failed {@code decode_mcu} cannot happen ({@link IioDecoder}'s source never suspends),
 * so the resume state of a suspended iMCU row is always zero, and the multi-scan output side never gets
 * {@code JPEG_SUSPENDED} from {@code consume_input}. The whole-image arrays of a multi-scan file are
 * {@link JMemMgr.JVirtBarray}s.
 */
final class JdCoefct {

    static final int DUMMY_CONSUME_DATA = 0;
    static final int CONSUME_DATA = 1;

    static final int DECOMPRESS_ONEPASS = 0;
    static final int DECOMPRESS_DATA = 1;
    static final int DECOMPRESS_SMOOTH_DATA = 2;

    /** The number of coef_bits entries latched per component for block smoothing: 0 to 5. */
    private static final int SAVED_COEFS = 6;
    /** Natural-order positions of the first 5 zigzag-order AC coefficients. */
    private static final int Q01_POS = 1;
    private static final int Q10_POS = 8;
    private static final int Q20_POS = 16;
    private static final int Q11_POS = 9;
    private static final int Q02_POS = 2;

    /** Counts MCUs processed in the current row. */
    int mcuCtr;
    /** Counts MCU rows within the iMCU row. */
    int mcuVertOffset;
    /** Number of such rows needed. */
    int mcuRowsPerIMcuRow;

    /** The {@code MCU_buffer} block pointers: block {@code i} is at {@code mcuOffset[i]} of {@code mcuArray[i]}. */
    final short[][] mcuArray = new short[JConsts.D_MAX_BLOCKS_IN_MCU][];
    final int[] mcuOffset = new int[JConsts.D_MAX_BLOCKS_IN_MCU];

    /** {@code pub.coef_arrays != NULL}: the whole-image buffers of a multi-scan file exist. */
    boolean hasCoefArrays;

    /** The whole-image coefficient array of each component of a multi-scan file. */
    final JMemMgr.JVirtBarray[] wholeImage = new JMemMgr.JVirtBarray[JConsts.MAX_COMPONENTS];
    /** The latched {@code coef_bits[0..5]} of each component, for block smoothing. */
    int[] coefBitsLatch;
    /** The block that {@code decompress_smooth_data} modifies and transforms. */
    private final short[] smoothWorkspace = new short[JConsts.DCTSIZE2];
    /** {@code consume_data}'s {@code buffer[]}: the window and the window row of each component of the scan. */
    private final short[][][] scanBuffer = new short[JConsts.MAX_COMPS_IN_SCAN][][];
    private final int[] scanBufferBase = new int[JConsts.MAX_COMPS_IN_SCAN];

    /** The single-pass workspace of {@code D_MAX_BLOCKS_IN_MCU} blocks. */
    short[] blkBuffer;

    /** The {@code consume_data} and {@code decompress_data} methods, as selectors. */
    int consumeData;
    int decompressData;

    /** Calls the selected {@code consume_data} method. */
    int consumeDataDispatch(JpegDecompress cinfo) {
        if (consumeData == DUMMY_CONSUME_DATA) {
            return dummyConsumeData(cinfo);
        }
        return consumeData(cinfo);
    }

    /** Calls the selected {@code decompress_data} method. */
    int decompressDataDispatch(JpegDecompress cinfo, byte[][][] outputBuf) {
        return switch (decompressData) {
            case DECOMPRESS_ONEPASS -> decompressOnepass(cinfo, outputBuf);
            case DECOMPRESS_DATA -> decompressData(cinfo, outputBuf);
            default -> decompressSmoothData(cinfo, outputBuf);
        };
    }

    /** {@code start_iMCU_row}: resets the counters of the input side for a new iMCU row. */
    private void startIMcuRow(JpegDecompress cinfo) {
        // An interleaved scan has one MCU row per iMCU row, a noninterleaved one v_samp_factor of them; the
        // bottom of the image has only what is left.
        if (cinfo.compsInScan > 1) {
            mcuRowsPerIMcuRow = 1;
        } else {
            if (cinfo.inputIMcuRow < (cinfo.totalIMcuRows - 1)) {
                mcuRowsPerIMcuRow = cinfo.curCompInfo[0].vSampFactor;
            } else {
                mcuRowsPerIMcuRow = cinfo.curCompInfo[0].lastRowHeight;
            }
        }

        mcuCtr = 0;
        mcuVertOffset = 0;
    }

    /** {@code start_input_pass}. */
    void startInputPass(JpegDecompress cinfo) {
        cinfo.inputIMcuRow = 0;
        startIMcuRow(cinfo);
    }

    /** {@code start_output_pass}: a multi-scan file chooses block smoothing here. */
    void startOutputPass(JpegDecompress cinfo) {
        if (hasCoefArrays) {
            if (smoothingOk(cinfo)) {
                decompressData = DECOMPRESS_SMOOTH_DATA;
            } else {
                decompressData = DECOMPRESS_DATA;
            }
        }
        cinfo.outputIMcuRow = 0;
    }

    /**
     * {@code decompress_onepass}: decodes one iMCU row in the single-pass case, input and output in lockstep
     * through the one-MCU buffer. Dummy blocks at the right and bottom edges are decoded but not transformed.
     */
    private int decompressOnepass(JpegDecompress cinfo, byte[][][] outputBuf) {
        int lastMcuCol = cinfo.mcusPerRow - 1;
        int lastIMcuRow = cinfo.totalIMcuRows - 1;
        JdHuff entropy = cinfo.entropy;
        JdDctMgr idct = cinfo.idct;
        short[] blkBuf = blkBuffer;

        for (int yoffset = mcuVertOffset; yoffset < mcuRowsPerIMcuRow; yoffset++) {
            for (int mcuColNum = mcuCtr; mcuColNum <= lastMcuCol; mcuColNum++) {
                int blkp = 0;
                // The entropy decoder expects zeroed blocks. A DC-only scan writes coefficient 0 alone, so the
                // rest stays zero from the allocation.
                if (cinfo.limSe != 0) {
                    Arrays.fill(blkBuf, 0, cinfo.blocksInMcu * JConsts.DCTSIZE2, (short) 0);
                }
                entropy.decodeMcuDispatch(cinfo, mcuArray, mcuOffset);

                for (int ci = 0; ci < cinfo.compsInScan; ci++) {
                    JpegComponentInfo compptr = cinfo.curCompInfo[ci];
                    if (!compptr.componentNeeded) {
                        blkp += compptr.mcuBlocks;
                        continue;
                    }
                    int method = idct.idctMethod[compptr.componentIndex];
                    byte[][] outputPtr = outputBuf[compptr.componentIndex];
                    int outputRow = yoffset * compptr.dctVScaledSize;
                    int usefulWidth = (mcuColNum < lastMcuCol) ? compptr.mcuWidth : compptr.lastColWidth;
                    int startCol = mcuColNum * compptr.mcuSampleWidth;
                    for (int yindex = 0; yindex < compptr.mcuHeight; yindex++) {
                        if (cinfo.inputIMcuRow < lastIMcuRow || yoffset + yindex < compptr.lastRowHeight) {
                            int outputCol = startCol;
                            for (int xindex = 0; xindex < usefulWidth; xindex++) {
                                JIdctInt.inverseDct(method, compptr.dctTable, blkBuf,
                                        (blkp + xindex) * JConsts.DCTSIZE2, outputPtr, outputRow, outputCol,
                                        idct.workspace, idct.workspace32);
                                outputCol += compptr.dctHScaledSize;
                            }
                            outputRow += compptr.dctVScaledSize;
                        }
                        blkp += compptr.mcuWidth;
                    }
                }
            }
            mcuCtr = 0;
        }
        cinfo.outputIMcuRow++;
        if (++(cinfo.inputIMcuRow) <= lastIMcuRow) {
            startIMcuRow(cinfo);
            return JConsts.JPEG_ROW_COMPLETED;
        }
        cinfo.inputctl.finishInputPass(cinfo);
        return JConsts.JPEG_SCAN_COMPLETED;
    }

    /** {@code dummy_consume_data}: single-pass input is consumed by the output side; nothing is done here. */
    private static int dummyConsumeData(JpegDecompress cinfo) {
        return JConsts.JPEG_SUSPENDED;
    }

    /**
     * {@code consume_data}: decodes one iMCU row of the current scan into the whole-image arrays. The entropy
     * decoder expects zeroed blocks; the arrays were requested pre-zeroed.
     */
    private int consumeData(JpegDecompress cinfo) {
        JMemMgr mem = cinfo.mem;
        short[][][] buffer = scanBuffer;
        int[] bufferBase = scanBufferBase;

        for (int ci = 0; ci < cinfo.compsInScan; ci++) {
            JpegComponentInfo compptr = cinfo.curCompInfo[ci];
            JMemMgr.JVirtBarray array = wholeImage[compptr.componentIndex];
            bufferBase[ci] = mem.accessVirtBarray(array, cinfo.inputIMcuRow * compptr.vSampFactor,
                    compptr.vSampFactor, true);
            buffer[ci] = array.window;
        }

        for (int yoffset = mcuVertOffset; yoffset < mcuRowsPerIMcuRow; yoffset++) {
            for (int mcuColNum = mcuCtr; mcuColNum < cinfo.mcusPerRow; mcuColNum++) {
                int blkn = 0;
                for (int ci = 0; ci < cinfo.compsInScan; ci++) {
                    JpegComponentInfo compptr = cinfo.curCompInfo[ci];
                    int startCol = mcuColNum * compptr.mcuWidth;
                    for (int yindex = 0; yindex < compptr.mcuHeight; yindex++) {
                        short[] bufferRow = buffer[ci][bufferBase[ci] + yoffset + yindex];
                        int bufferOff = startCol * JConsts.DCTSIZE2;
                        int xindex = compptr.mcuWidth;
                        do {
                            mcuArray[blkn] = bufferRow;
                            mcuOffset[blkn] = bufferOff;
                            blkn++;
                            bufferOff += JConsts.DCTSIZE2;
                        } while (--xindex != 0);
                    }
                }
                cinfo.entropy.decodeMcuDispatch(cinfo, mcuArray, mcuOffset);
            }
            mcuCtr = 0;
        }
        if (++(cinfo.inputIMcuRow) < cinfo.totalIMcuRows) {
            startIMcuRow(cinfo);
            return JConsts.JPEG_ROW_COMPLETED;
        }
        cinfo.inputctl.finishInputPass(cinfo);
        return JConsts.JPEG_SCAN_COMPLETED;
    }

    /**
     * {@code decompress_data}: transforms one iMCU row of the whole-image arrays, after reading input until the
     * row is complete. Dummy block rows at the bottom are not transformed.
     */
    private int decompressData(JpegDecompress cinfo, byte[][][] outputBuf) {
        int lastIMcuRow = cinfo.totalIMcuRows - 1;
        JdDctMgr idct = cinfo.idct;

        while (cinfo.inputScanNumber < cinfo.outputScanNumber
                || (cinfo.inputScanNumber == cinfo.outputScanNumber
                        && cinfo.inputIMcuRow <= cinfo.outputIMcuRow)) {
            cinfo.inputctl.consumeInput(cinfo);
        }

        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            JpegComponentInfo compptr = cinfo.compInfo[ci];
            if (!compptr.componentNeeded) {
                continue;
            }
            JMemMgr.JVirtBarray array = wholeImage[ci];
            int base = cinfo.mem.accessVirtBarray(array, cinfo.outputIMcuRow * compptr.vSampFactor,
                    compptr.vSampFactor, false);
            short[][] buffer = array.window;
            int blockRows;
            if (cinfo.outputIMcuRow < lastIMcuRow) {
                blockRows = compptr.vSampFactor;
            } else {
                // Not last_row_height, which belongs to the input side.
                blockRows = compptr.heightInBlocks % compptr.vSampFactor;
                if (blockRows == 0) {
                    blockRows = compptr.vSampFactor;
                }
            }
            int method = idct.idctMethod[ci];
            byte[][] outputPtr = outputBuf[ci];
            int outputRow = 0;
            for (int blockRow = 0; blockRow < blockRows; blockRow++) {
                short[] bufferPtr = buffer[base + blockRow];
                int bufferOff = 0;
                int outputCol = 0;
                for (int blockNum = 0; blockNum < compptr.widthInBlocks; blockNum++) {
                    JIdctInt.inverseDct(method, compptr.dctTable, bufferPtr, bufferOff, outputPtr, outputRow,
                            outputCol, idct.workspace, idct.workspace32);
                    bufferOff += JConsts.DCTSIZE2;
                    outputCol += compptr.dctHScaledSize;
                }
                outputRow += compptr.dctVScaledSize;
            }
        }

        if (++(cinfo.outputIMcuRow) <= lastIMcuRow) {
            return JConsts.JPEG_ROW_COMPLETED;
        }
        return JConsts.JPEG_SCAN_COMPLETED;
    }

    /**
     * {@code smoothing_ok}: whether block smoothing (section K.8 of the standard) applies and is safe. Latches the
     * progression status of the first 5 AC coefficients, so that input read later cannot make them look more
     * accurate than the coefficients in the arrays are.
     */
    private boolean smoothingOk(JpegDecompress cinfo) {
        boolean smoothingUseful = false;

        if (!cinfo.progressiveMode || cinfo.coefBits == null) {
            return false;
        }

        if (coefBitsLatch == null) {
            cinfo.mem.checkSmall((long) cinfo.numComponents * (SAVED_COEFS * JMemMgr.SIZEOF_INT));
            coefBitsLatch = new int[cinfo.numComponents * SAVED_COEFS];
        }
        int latch = 0;

        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            JpegComponentInfo compptr = cinfo.compInfo[ci];
            JQuantTbl qtable = compptr.quantTable;
            if (qtable == null) {
                return false;
            }
            // Zero quantizers would divide by zero.
            int[] quantval = qtable.quantval;
            if (quantval[0] == 0 || quantval[Q01_POS] == 0 || quantval[Q10_POS] == 0 || quantval[Q20_POS] == 0
                    || quantval[Q11_POS] == 0 || quantval[Q02_POS] == 0) {
                return false;
            }
            int[] coefBits = cinfo.coefBits[ci];
            if (coefBits[0] < 0) {
                return false;
            }
            for (int coefi = 1; coefi <= 5; coefi++) {
                coefBitsLatch[latch + coefi] = coefBits[coefi];
                if (coefBits[coefi] != 0) {
                    smoothingUseful = true;
                }
            }
            latch += SAVED_COEFS;
        }

        return smoothingUseful;
    }

    /**
     * {@code decompress_smooth_data}: {@code decompress_data} with block smoothing. Each of the first 5 AC
     * coefficients that is still zero and not known to full accuracy is estimated from the DC values of the
     * block and its 8 neighbours. The estimates compute in {@code INT32}, see {@link JInt32}.
     */
    private int decompressSmoothData(JpegDecompress cinfo, byte[][][] outputBuf) {
        int lastIMcuRow = cinfo.totalIMcuRows - 1;
        JdDctMgr idct = cinfo.idct;
        short[] workspace = smoothWorkspace;

        while (cinfo.inputScanNumber <= cinfo.outputScanNumber && !cinfo.inputctl.eoiReached) {
            if (cinfo.inputScanNumber == cinfo.outputScanNumber) {
                // A DC scan should keep one row ahead, so that the next block row's DC values are known.
                int delta = (cinfo.ss == 0) ? 1 : 0;
                if (cinfo.inputIMcuRow > cinfo.outputIMcuRow + delta) {
                    break;
                }
            }
            cinfo.inputctl.consumeInput(cinfo);
        }

        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            JpegComponentInfo compptr = cinfo.compInfo[ci];
            if (!compptr.componentNeeded) {
                continue;
            }
            int blockRows;
            int accessRows;
            boolean lastRow;
            if (cinfo.outputIMcuRow < lastIMcuRow) {
                blockRows = compptr.vSampFactor;
                accessRows = blockRows * 2;
                lastRow = false;
            } else {
                // Not last_row_height, which belongs to the input side.
                blockRows = compptr.heightInBlocks % compptr.vSampFactor;
                if (blockRows == 0) {
                    blockRows = compptr.vSampFactor;
                }
                accessRows = blockRows;
                lastRow = true;
            }
            JMemMgr.JVirtBarray array = wholeImage[ci];
            int base;
            boolean firstRow;
            if (cinfo.outputIMcuRow > 0) {
                accessRows += compptr.vSampFactor;
                base = cinfo.mem.accessVirtBarray(array, (cinfo.outputIMcuRow - 1) * compptr.vSampFactor,
                        accessRows, false);
                base += compptr.vSampFactor;
                firstRow = false;
            } else {
                base = cinfo.mem.accessVirtBarray(array, 0, accessRows, false);
                firstRow = true;
            }
            short[][] buffer = array.window;
            int cb = ci * SAVED_COEFS;
            int[] quantval = compptr.quantTable.quantval;
            long q00 = quantval[0];
            long q01 = quantval[Q01_POS];
            long q10 = quantval[Q10_POS];
            long q20 = quantval[Q20_POS];
            long q11 = quantval[Q11_POS];
            long q02 = quantval[Q02_POS];
            int method = idct.idctMethod[ci];
            byte[][] outputPtr = outputBuf[ci];
            int outputRow = 0;
            for (int blockRow = 0; blockRow < blockRows; blockRow++) {
                short[] bufferPtr = buffer[base + blockRow];
                short[] prevBlockRow;
                short[] nextBlockRow;
                if (firstRow && blockRow == 0) {
                    prevBlockRow = bufferPtr;
                } else {
                    prevBlockRow = buffer[base + blockRow - 1];
                }
                if (lastRow && blockRow == blockRows - 1) {
                    nextBlockRow = bufferPtr;
                } else {
                    nextBlockRow = buffer[base + blockRow + 1];
                }
                // A sliding window of DC values; all nine start equal, which is right for narrow images.
                int dc1 = prevBlockRow[0];
                int dc2 = dc1;
                int dc3 = dc1;
                int dc4 = bufferPtr[0];
                int dc5 = dc4;
                int dc6 = dc4;
                int dc7 = nextBlockRow[0];
                int dc8 = dc7;
                int dc9 = dc7;
                int blockOff = 0;
                int outputCol = 0;
                int lastBlockColumn = compptr.widthInBlocks - 1;
                for (int blockNum = 0; blockNum <= lastBlockColumn; blockNum++) {
                    JUtils.jcopyBlockRow(bufferPtr, blockOff, workspace, 0, 1);
                    if (blockNum < lastBlockColumn) {
                        dc3 = prevBlockRow[blockOff + JConsts.DCTSIZE2];
                        dc6 = bufferPtr[blockOff + JConsts.DCTSIZE2];
                        dc9 = nextBlockRow[blockOff + JConsts.DCTSIZE2];
                    }
                    int al;
                    int pred;
                    long num;
                    if ((al = coefBitsLatch[cb + 1]) != 0 && workspace[1] == 0) {
                        num = 36 * q00 * (dc4 - dc6);
                        if (JInt32.wrap(num) >= 0) {
                            pred = (int) JInt32.div((q01 << 7) + num, q01 << 8);
                            if (al > 0 && pred >= (1 << al)) {
                                pred = (1 << al) - 1;
                            }
                        } else {
                            pred = (int) JInt32.div((q01 << 7) - num, q01 << 8);
                            if (al > 0 && pred >= (1 << al)) {
                                pred = (1 << al) - 1;
                            }
                            pred = -pred;
                        }
                        workspace[1] = (short) pred;
                    }
                    if ((al = coefBitsLatch[cb + 2]) != 0 && workspace[8] == 0) {
                        num = 36 * q00 * (dc2 - dc8);
                        if (JInt32.wrap(num) >= 0) {
                            pred = (int) JInt32.div((q10 << 7) + num, q10 << 8);
                            if (al > 0 && pred >= (1 << al)) {
                                pred = (1 << al) - 1;
                            }
                        } else {
                            pred = (int) JInt32.div((q10 << 7) - num, q10 << 8);
                            if (al > 0 && pred >= (1 << al)) {
                                pred = (1 << al) - 1;
                            }
                            pred = -pred;
                        }
                        workspace[8] = (short) pred;
                    }
                    if ((al = coefBitsLatch[cb + 3]) != 0 && workspace[16] == 0) {
                        num = 9 * q00 * (dc2 + dc8 - 2 * dc5);
                        if (JInt32.wrap(num) >= 0) {
                            pred = (int) JInt32.div((q20 << 7) + num, q20 << 8);
                            if (al > 0 && pred >= (1 << al)) {
                                pred = (1 << al) - 1;
                            }
                        } else {
                            pred = (int) JInt32.div((q20 << 7) - num, q20 << 8);
                            if (al > 0 && pred >= (1 << al)) {
                                pred = (1 << al) - 1;
                            }
                            pred = -pred;
                        }
                        workspace[16] = (short) pred;
                    }
                    if ((al = coefBitsLatch[cb + 4]) != 0 && workspace[9] == 0) {
                        num = 5 * q00 * (dc1 - dc3 - dc7 + dc9);
                        if (JInt32.wrap(num) >= 0) {
                            pred = (int) JInt32.div((q11 << 7) + num, q11 << 8);
                            if (al > 0 && pred >= (1 << al)) {
                                pred = (1 << al) - 1;
                            }
                        } else {
                            pred = (int) JInt32.div((q11 << 7) - num, q11 << 8);
                            if (al > 0 && pred >= (1 << al)) {
                                pred = (1 << al) - 1;
                            }
                            pred = -pred;
                        }
                        workspace[9] = (short) pred;
                    }
                    if ((al = coefBitsLatch[cb + 5]) != 0 && workspace[2] == 0) {
                        num = 9 * q00 * (dc4 + dc6 - 2 * dc5);
                        if (JInt32.wrap(num) >= 0) {
                            pred = (int) JInt32.div((q02 << 7) + num, q02 << 8);
                            if (al > 0 && pred >= (1 << al)) {
                                pred = (1 << al) - 1;
                            }
                        } else {
                            pred = (int) JInt32.div((q02 << 7) - num, q02 << 8);
                            if (al > 0 && pred >= (1 << al)) {
                                pred = (1 << al) - 1;
                            }
                            pred = -pred;
                        }
                        workspace[2] = (short) pred;
                    }
                    JIdctInt.inverseDct(method, compptr.dctTable, workspace, 0, outputPtr, outputRow, outputCol,
                            idct.workspace, idct.workspace32);
                    dc1 = dc2;
                    dc2 = dc3;
                    dc4 = dc5;
                    dc5 = dc6;
                    dc7 = dc8;
                    dc8 = dc9;
                    blockOff += JConsts.DCTSIZE2;
                    outputCol += compptr.dctHScaledSize;
                }
                outputRow += compptr.dctVScaledSize;
            }
        }

        if (++(cinfo.outputIMcuRow) <= lastIMcuRow) {
            return JConsts.JPEG_ROW_COMPLETED;
        }
        return JConsts.JPEG_SCAN_COMPLETED;
    }

    /**
     * {@code jinit_d_coef_controller}. A multi-scan file gets a pre-zeroed whole-image array per component,
     * padded to a multiple of the sampling factors in blocks, three iMCU rows high in the window when progressive
     * because block smoothing reads the rows above and below; a single-scan file gets a one-MCU workspace.
     */
    static void jinitDCoefController(JpegDecompress cinfo, boolean needFullBuffer) {
        JdCoefct coef = new JdCoefct();

        if (needFullBuffer) {
            for (int ci = 0; ci < cinfo.numComponents; ci++) {
                JpegComponentInfo compptr = cinfo.compInfo[ci];
                int accessRows = compptr.vSampFactor;
                if (cinfo.progressiveMode) {
                    accessRows *= 3;
                }
                coef.wholeImage[ci] = cinfo.mem.requestVirtBarray(JConsts.JPOOL_IMAGE, true,
                        (int) JUtils.jroundUp((long) compptr.widthInBlocks, (long) compptr.hSampFactor),
                        (int) JUtils.jroundUp((long) compptr.heightInBlocks, (long) compptr.vSampFactor),
                        accessRows);
            }
            coef.consumeData = CONSUME_DATA;
            coef.decompressData = DECOMPRESS_DATA;
            coef.hasCoefArrays = true;
        } else {
            coef.blkBuffer = new short[JConsts.D_MAX_BLOCKS_IN_MCU * JConsts.DCTSIZE2];
            for (int bi = 0; bi < JConsts.D_MAX_BLOCKS_IN_MCU; bi++) {
                coef.mcuArray[bi] = coef.blkBuffer;
                coef.mcuOffset[bi] = bi * JConsts.DCTSIZE2;
            }
            coef.consumeData = DUMMY_CONSUME_DATA;
            coef.decompressData = DECOMPRESS_ONEPASS;
            coef.hasCoefArrays = false;
        }

        coef.coefBitsLatch = null;
        cinfo.coef = coef;
    }
}
