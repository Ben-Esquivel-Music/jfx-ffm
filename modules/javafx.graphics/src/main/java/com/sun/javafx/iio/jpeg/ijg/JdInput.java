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
 * jdinput.c:
 * Copyright (C) 1991-1997, Thomas G. Lane.
 * Modified 2002-2020 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

/**
 * Port of {@code jdinput.c} of IJG libjpeg 10: input control of the decompressor (marker reading and
 * coefficient decoding). {@code consume_markers} never suspends here: {@link IioDecoder}'s source never does.
 */
final class JdInput {

    /** The {@code consume_input} pointer: {@code coef->consume_data} when true, else {@code consume_markers}. */
    boolean consumeInputIsCoef;
    boolean hasMultipleScans;
    boolean eoiReached;
    /** Nonzero until the first SOS is reached. */
    int inheaders;

    /** Calls what the {@code consume_input} pointer points to. */
    int consumeInput(JpegDecompress cinfo) {
        if (consumeInputIsCoef) {
            return cinfo.coef.consumeDataDispatch(cinfo);
        }
        return consumeMarkers(cinfo);
    }

    /**
     * {@code jpeg_core_output_dimensions}: the output size and the smallest DCT scaling. C tests the scalings
     * k/block_size for k = 1 to 15 in turn and takes the first that is at least scale_num/scale_denom, else 16.
     */
    static void jpegCoreOutputDimensions(JpegDecompress cinfo) {
        int k = 1;
        while (k < 16 && cinfo.scaleNum * cinfo.blockSize > cinfo.scaleDenom * k) {
            k++;
        }
        cinfo.outputWidth = (int) JUtils.jdivRoundUp((long) cinfo.imageWidth * (long) k, (long) cinfo.blockSize);
        cinfo.outputHeight = (int) JUtils.jdivRoundUp((long) cinfo.imageHeight * (long) k,
                (long) cinfo.blockSize);
        cinfo.minDctHScaledSize = k;
        cinfo.minDctVScaledSize = k;

        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            JpegComponentInfo compptr = cinfo.compInfo[ci];
            compptr.dctHScaledSize = cinfo.minDctHScaledSize;
            compptr.dctVScaledSize = cinfo.minDctVScaledSize;
        }
    }

    /** {@code initial_setup}: called once, when the first SOS marker is reached. */
    private static void initialSetup(JpegDecompress cinfo) {
        if ((long) cinfo.imageHeight > JConsts.JPEG_MAX_DIMENSION
                || (long) cinfo.imageWidth > JConsts.JPEG_MAX_DIMENSION) {
            throw cinfo.err.errexit1(JError.JERR_IMAGE_TOO_BIG, (int) JConsts.JPEG_MAX_DIMENSION);
        }

        if (cinfo.dataPrecision < 8 || cinfo.dataPrecision > 12) {
            throw cinfo.err.errexit1(JError.JERR_BAD_PRECISION, cinfo.dataPrecision);
        }

        if (cinfo.numComponents > JConsts.MAX_COMPONENTS) {
            throw cinfo.err.errexit2(JError.JERR_COMPONENT_COUNT, cinfo.numComponents, JConsts.MAX_COMPONENTS);
        }

        cinfo.maxHSampFactor = 1;
        cinfo.maxVSampFactor = 1;
        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            JpegComponentInfo compptr = cinfo.compInfo[ci];
            if (compptr.hSampFactor <= 0 || compptr.hSampFactor > JConsts.MAX_SAMP_FACTOR
                    || compptr.vSampFactor <= 0 || compptr.vSampFactor > JConsts.MAX_SAMP_FACTOR) {
                throw cinfo.err.errexit(JError.JERR_BAD_SAMPLING);
            }
            cinfo.maxHSampFactor = Math.max(cinfo.maxHSampFactor, compptr.hSampFactor);
            cinfo.maxVSampFactor = Math.max(cinfo.maxVSampFactor, compptr.vSampFactor);
        }

        if (cinfo.isBaseline || (cinfo.progressiveMode && cinfo.compsInScan != 0)) {
            cinfo.blockSize = JConsts.DCTSIZE;
            cinfo.naturalOrder = JUtils.jpeg_natural_order;
            cinfo.limSe = JConsts.DCTSIZE2 - 1;
        } else {
            switch (cinfo.se) {
                case 1 * 1 - 1 -> setBlockSize(cinfo, 1, JUtils.jpeg_natural_order, cinfo.se);
                case 2 * 2 - 1 -> setBlockSize(cinfo, 2, JUtils.jpeg_natural_order2, cinfo.se);
                case 3 * 3 - 1 -> setBlockSize(cinfo, 3, JUtils.jpeg_natural_order3, cinfo.se);
                case 4 * 4 - 1 -> setBlockSize(cinfo, 4, JUtils.jpeg_natural_order4, cinfo.se);
                case 5 * 5 - 1 -> setBlockSize(cinfo, 5, JUtils.jpeg_natural_order5, cinfo.se);
                case 6 * 6 - 1 -> setBlockSize(cinfo, 6, JUtils.jpeg_natural_order6, cinfo.se);
                case 7 * 7 - 1 -> setBlockSize(cinfo, 7, JUtils.jpeg_natural_order7, cinfo.se);
                case 8 * 8 - 1 -> setBlockSize(cinfo, 8, JUtils.jpeg_natural_order, JConsts.DCTSIZE2 - 1);
                case 9 * 9 - 1 -> setBlockSize(cinfo, 9, JUtils.jpeg_natural_order, JConsts.DCTSIZE2 - 1);
                case 10 * 10 - 1 -> setBlockSize(cinfo, 10, JUtils.jpeg_natural_order, JConsts.DCTSIZE2 - 1);
                case 11 * 11 - 1 -> setBlockSize(cinfo, 11, JUtils.jpeg_natural_order, JConsts.DCTSIZE2 - 1);
                case 12 * 12 - 1 -> setBlockSize(cinfo, 12, JUtils.jpeg_natural_order, JConsts.DCTSIZE2 - 1);
                case 13 * 13 - 1 -> setBlockSize(cinfo, 13, JUtils.jpeg_natural_order, JConsts.DCTSIZE2 - 1);
                case 14 * 14 - 1 -> setBlockSize(cinfo, 14, JUtils.jpeg_natural_order, JConsts.DCTSIZE2 - 1);
                case 15 * 15 - 1 -> setBlockSize(cinfo, 15, JUtils.jpeg_natural_order, JConsts.DCTSIZE2 - 1);
                case 16 * 16 - 1 -> setBlockSize(cinfo, 16, JUtils.jpeg_natural_order, JConsts.DCTSIZE2 - 1);
                default -> throw cinfo.err.errexit4(JError.JERR_BAD_PROGRESSION,
                        cinfo.ss, cinfo.se, cinfo.ah, cinfo.al);
            }
        }

        cinfo.minDctHScaledSize = cinfo.blockSize;
        cinfo.minDctVScaledSize = cinfo.blockSize;

        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            JpegComponentInfo compptr = cinfo.compInfo[ci];
            compptr.dctHScaledSize = cinfo.blockSize;
            compptr.dctVScaledSize = cinfo.blockSize;
            compptr.widthInBlocks = (int) JUtils.jdivRoundUp((long) cinfo.imageWidth * (long) compptr.hSampFactor,
                    (long) (cinfo.maxHSampFactor * cinfo.blockSize));
            compptr.heightInBlocks = (int) JUtils.jdivRoundUp((long) cinfo.imageHeight * (long) compptr.vSampFactor,
                    (long) (cinfo.maxVSampFactor * cinfo.blockSize));
            compptr.downsampledWidth = (int) JUtils.jdivRoundUp(
                    (long) cinfo.imageWidth * (long) compptr.hSampFactor, (long) cinfo.maxHSampFactor);
            compptr.downsampledHeight = (int) JUtils.jdivRoundUp(
                    (long) cinfo.imageHeight * (long) compptr.vSampFactor, (long) cinfo.maxVSampFactor);
            compptr.componentNeeded = true;
            compptr.quantTable = null;
        }

        cinfo.totalIMcuRows = (int) JUtils.jdivRoundUp((long) cinfo.imageHeight,
                (long) (cinfo.maxVSampFactor * cinfo.blockSize));

        cinfo.inputctl.hasMultipleScans = cinfo.compsInScan < cinfo.numComponents || cinfo.progressiveMode;
    }

    /** One case of {@code initial_setup}'s switch on {@code Se}: block size, natural order and {@code lim_Se}. */
    private static void setBlockSize(JpegDecompress cinfo, int blockSize, int[] naturalOrder, int limSe) {
        cinfo.blockSize = blockSize;
        cinfo.naturalOrder = naturalOrder;
        cinfo.limSe = limSe;
    }

    /** {@code per_scan_setup}: the MCU layout of the scan the SOS marker described. */
    private static void perScanSetup(JpegDecompress cinfo) {
        if (cinfo.compsInScan == 1) {
            JpegComponentInfo compptr = cinfo.curCompInfo[0];

            cinfo.mcusPerRow = compptr.widthInBlocks;
            cinfo.mcuRowsInScan = compptr.heightInBlocks;

            compptr.mcuWidth = 1;
            compptr.mcuHeight = 1;
            compptr.mcuBlocks = 1;
            compptr.mcuSampleWidth = compptr.dctHScaledSize;
            compptr.lastColWidth = 1;
            // For a noninterleaved scan this is the number of block rows in the last iMCU row.
            int tmp = compptr.heightInBlocks % compptr.vSampFactor;
            if (tmp == 0) {
                tmp = compptr.vSampFactor;
            }
            compptr.lastRowHeight = tmp;

            cinfo.blocksInMcu = 1;
            cinfo.mcuMembership[0] = 0;
        } else {
            if (cinfo.compsInScan <= 0 || cinfo.compsInScan > JConsts.MAX_COMPS_IN_SCAN) {
                throw cinfo.err.errexit2(JError.JERR_COMPONENT_COUNT, cinfo.compsInScan, JConsts.MAX_COMPS_IN_SCAN);
            }

            cinfo.mcusPerRow = (int) JUtils.jdivRoundUp((long) cinfo.imageWidth,
                    (long) (cinfo.maxHSampFactor * cinfo.blockSize));
            cinfo.mcuRowsInScan = cinfo.totalIMcuRows;

            cinfo.blocksInMcu = 0;

            for (int ci = 0; ci < cinfo.compsInScan; ci++) {
                JpegComponentInfo compptr = cinfo.curCompInfo[ci];
                compptr.mcuWidth = compptr.hSampFactor;
                compptr.mcuHeight = compptr.vSampFactor;
                compptr.mcuBlocks = compptr.mcuWidth * compptr.mcuHeight;
                compptr.mcuSampleWidth = compptr.mcuWidth * compptr.dctHScaledSize;
                int tmp = compptr.widthInBlocks % compptr.mcuWidth;
                if (tmp == 0) {
                    tmp = compptr.mcuWidth;
                }
                compptr.lastColWidth = tmp;
                tmp = compptr.heightInBlocks % compptr.mcuHeight;
                if (tmp == 0) {
                    tmp = compptr.mcuHeight;
                }
                compptr.lastRowHeight = tmp;
                int mcublks = compptr.mcuBlocks;
                if (cinfo.blocksInMcu + mcublks > JConsts.D_MAX_BLOCKS_IN_MCU) {
                    throw cinfo.err.errexit(JError.JERR_BAD_MCU_SIZE);
                }
                while (mcublks-- > 0) {
                    cinfo.mcuMembership[cinfo.blocksInMcu++] = ci;
                }
            }
        }
    }

    /**
     * {@code latch_quant_tables}: copies the quantization table of each component of the scan at the first scan
     * that contains it; the output side uses only these copies, so a table redefined later does not apply.
     */
    private static void latchQuantTables(JpegDecompress cinfo) {
        for (int ci = 0; ci < cinfo.compsInScan; ci++) {
            JpegComponentInfo compptr = cinfo.curCompInfo[ci];
            if (compptr.quantTable != null) {
                continue;
            }
            int qtblno = compptr.quantTblNo;
            if (qtblno < 0 || qtblno >= JConsts.NUM_QUANT_TBLS || cinfo.quantTblPtrs[qtblno] == null) {
                throw cinfo.err.errexit1(JError.JERR_NO_QUANT_TABLE, qtblno);
            }
            JQuantTbl qtbl = new JQuantTbl();
            System.arraycopy(cinfo.quantTblPtrs[qtblno].quantval, 0, qtbl.quantval, 0, JConsts.DCTSIZE2);
            compptr.quantTable = qtbl;
        }
    }

    /** {@code start_input_pass}: initialises the input modules to read a scan. */
    void startInputPass(JpegDecompress cinfo) {
        perScanSetup(cinfo);
        latchQuantTables(cinfo);
        cinfo.entropy.startPassHuffDecoder(cinfo);
        cinfo.coef.startInputPass(cinfo);
        consumeInputIsCoef = true;
    }

    /** {@code finish_input_pass}: called by the coefficient controller after the last data of a scan. */
    void finishInputPass(JpegDecompress cinfo) {
        cinfo.entropy.finishPassHuff(cinfo);
        consumeInputIsCoef = false;
    }

    /**
     * {@code consume_markers}: reads markers before, between or after scans; returns {@code JPEG_REACHED_SOS}
     * or {@code JPEG_REACHED_EOI}, never for a pseudo SOS (one with no components), which is processed and
     * passed over.
     */
    private int consumeMarkers(JpegDecompress cinfo) {
        if (eoiReached) {
            return JConsts.JPEG_REACHED_EOI;
        }

        for (;;) {
            int val = cinfo.marker.readMarkers(cinfo);

            switch (val) {
                case JConsts.JPEG_REACHED_SOS -> {
                    if (inheaders != 0) {
                        if (inheaders == 1) {
                            initialSetup(cinfo);
                        }
                        if (cinfo.compsInScan == 0) {
                            inheaders = 2;
                            continue;
                        }
                        inheaders = 0;
                    } else {
                        if (!hasMultipleScans) {
                            throw cinfo.err.errexit(JError.JERR_EOI_EXPECTED);
                        }
                        if (cinfo.compsInScan == 0) {
                            continue;
                        }
                        startInputPass(cinfo);
                    }
                    return val;
                }
                case JConsts.JPEG_REACHED_EOI -> {
                    eoiReached = true;
                    if (inheaders != 0) {
                        if (cinfo.marker.sawSof) {
                            throw cinfo.err.errexit(JError.JERR_SOF_NO_SOS);
                        }
                    } else {
                        // Keeps decompress_data from looping if output_scan_number exceeds the scan count.
                        if (cinfo.outputScanNumber > cinfo.inputScanNumber) {
                            cinfo.outputScanNumber = cinfo.inputScanNumber;
                        }
                    }
                    return val;
                }
                default -> {
                    return val;
                }
            }
        }
    }

    /** {@code reset_input_controller}: resets state to begin a fresh datastream. */
    void resetInputController(JpegDecompress cinfo) {
        consumeInputIsCoef = false;
        hasMultipleScans = false;
        eoiReached = false;
        inheaders = 1;
        cinfo.err.resetErrorMgr();
        cinfo.marker.resetMarkerReader(cinfo);
        cinfo.coefBits = null;
    }

    /** {@code jinit_input_controller}: called once, when the decompression object is created. */
    static void jinitInputController(JpegDecompress cinfo) {
        JdInput inputctl = new JdInput();
        cinfo.inputctl = inputctl;
        inputctl.hasMultipleScans = false;
        inputctl.eoiReached = false;
        inputctl.inheaders = 1;
    }
}
