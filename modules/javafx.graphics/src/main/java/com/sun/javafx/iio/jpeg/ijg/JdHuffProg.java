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
 * jdhuff.c:
 * Copyright (C) 1991-1997, Thomas G. Lane.
 * Modified 2006-2020 by Guido Vollbeding.
 * This file is part of the Independent JPEG Group's software.
 * For conditions of distribution and use, see the accompanying README file.
 *
 * Changed from the original: translated from C to Java for the JavaFX JPEG
 * decoder; see legal/jpeg_fx.md.
 */

package com.sun.javafx.iio.jpeg.ijg;

import java.util.Arrays;

import static com.sun.javafx.iio.jpeg.ijg.JConsts.DCTSIZE2;
import static com.sun.javafx.iio.jpeg.ijg.JdHuff.BMASK;
import static com.sun.javafx.iio.jpeg.ijg.JdHuff.HUFF_LOOKAHEAD;

/**
 * The progressive part of {@code jdhuff.c} of IJG libjpeg 10: the four MCU decoders of progressive scans, and the
 * progressive arms of {@code start_pass_huff_decoder} and {@code jinit_huff_decoder}, so that what only
 * progressive mode uses is in one class. The methods work on the state of {@link JdHuff}. Branches that run only
 * when the data source suspends are omitted, and with them the undo list of {@code decode_mcu_AC_refine}:
 * {@link IioDecoder}'s source never suspends.
 */
final class JdHuffProg {

    private JdHuffProg() {
    }

    /**
     * {@code decode_mcu_DC_first}: the DC coefficients of an initial scan (spectral selection or the first pass of
     * successive approximation), into blocks the caller zeroed. Out of data, the MCU stays zero.
     */
    static void decodeMcuDcFirst(JdHuff entropy, JpegDecompress cinfo, short[][] mcuData, int[] mcuOffset) {
        int al = cinfo.al;

        if (cinfo.restartInterval != 0) {
            if (entropy.restartsToGo == 0) {
                entropy.processRestart(cinfo);
            }
        }

        if (!entropy.insufficientData) {
            IioDecoder src = cinfo.iio;
            entropy.brNextInputByte = src.nextInputByte;
            entropy.brBytesInBuffer = src.bytesInBuffer;
            int getBuffer = entropy.bitstateGetBuffer;
            int bitsLeft = entropy.bitstateBitsLeft;
            int eobrun = entropy.savedEobrun;
            int[] lastDcVal = entropy.stateLastDcVal;
            System.arraycopy(entropy.savedLastDcVal, 0, lastDcVal, 0, JConsts.MAX_COMPS_IN_SCAN);

            for (int blkn = 0; blkn < cinfo.blocksInMcu; blkn++) {
                short[] block = mcuData[blkn];
                int blockOff = mcuOffset[blkn];
                int ci = cinfo.mcuMembership[blkn];
                JpegComponentInfo compptr = cinfo.curCompInfo[ci];
                JdHuff.DDerivedTbl tbl = entropy.derivedTbls[compptr.dcTblNo];
                int s;
                int r;

                // Section F.2.2.1: the DC coefficient difference.
                if (bitsLeft < HUFF_LOOKAHEAD) {
                    entropy.jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, 0);
                    getBuffer = entropy.brGetBuffer;
                    bitsLeft = entropy.brBitsLeft;
                }
                if (bitsLeft < HUFF_LOOKAHEAD) {
                    s = entropy.jpegHuffDecode(cinfo, getBuffer, bitsLeft, tbl, 1);
                    getBuffer = entropy.brGetBuffer;
                    bitsLeft = entropy.brBitsLeft;
                } else {
                    int look = (getBuffer >> (bitsLeft - HUFF_LOOKAHEAD)) & 0xFF;
                    int nb = tbl.lookNbits[look];
                    if (nb != 0) {
                        bitsLeft -= nb;
                        s = tbl.lookSym[look];
                    } else {
                        s = entropy.jpegHuffDecode(cinfo, getBuffer, bitsLeft, tbl, HUFF_LOOKAHEAD + 1);
                        getBuffer = entropy.brGetBuffer;
                        bitsLeft = entropy.brBitsLeft;
                    }
                }
                if (s != 0) {
                    if (bitsLeft < s) {
                        entropy.jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, s);
                        getBuffer = entropy.brGetBuffer;
                        bitsLeft = entropy.brBitsLeft;
                    }
                    r = (getBuffer >> (bitsLeft -= s)) & BMASK[s];
                    s = r <= BMASK[s - 1] ? r - BMASK[s] : r;
                }

                s += lastDcVal[ci];
                lastDcVal[ci] = s;
                block[blockOff] = (short) (s << al);
            }

            src.nextInputByte = entropy.brNextInputByte;
            src.bytesInBuffer = entropy.brBytesInBuffer;
            entropy.bitstateGetBuffer = getBuffer;
            entropy.bitstateBitsLeft = bitsLeft;
            entropy.savedEobrun = eobrun;
            System.arraycopy(lastDcVal, 0, entropy.savedLastDcVal, 0, JConsts.MAX_COMPS_IN_SCAN);
        }

        if (cinfo.restartInterval != 0) {
            entropy.restartsToGo--;
        }
    }

    /**
     * {@code decode_mcu_AC_first}: the AC coefficients of an initial scan, which always has one block per MCU.
     * Within a run of end-of-band blocks the block is left as it is and no bits are read.
     */
    static void decodeMcuAcFirst(JdHuff entropy, JpegDecompress cinfo, short[][] mcuData, int[] mcuOffset) {
        if (cinfo.restartInterval != 0) {
            if (entropy.restartsToGo == 0) {
                entropy.processRestart(cinfo);
            }
        }

        if (!entropy.insufficientData) {
            int eobrun = entropy.savedEobrun;

            if (eobrun != 0) {
                eobrun--;
            } else {
                IioDecoder src = cinfo.iio;
                entropy.brNextInputByte = src.nextInputByte;
                entropy.brBytesInBuffer = src.bytesInBuffer;
                int getBuffer = entropy.bitstateGetBuffer;
                int bitsLeft = entropy.bitstateBitsLeft;
                int se = cinfo.se;
                int al = cinfo.al;
                int[] naturalOrder = cinfo.naturalOrder;
                short[] block = mcuData[0];
                int blockOff = mcuOffset[0];
                JdHuff.DDerivedTbl tbl = entropy.acDerivedTbl;

                for (int k = cinfo.ss; k <= se; k++) {
                    int s;
                    int r;
                    if (bitsLeft < HUFF_LOOKAHEAD) {
                        entropy.jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, 0);
                        getBuffer = entropy.brGetBuffer;
                        bitsLeft = entropy.brBitsLeft;
                    }
                    if (bitsLeft < HUFF_LOOKAHEAD) {
                        s = entropy.jpegHuffDecode(cinfo, getBuffer, bitsLeft, tbl, 1);
                        getBuffer = entropy.brGetBuffer;
                        bitsLeft = entropy.brBitsLeft;
                    } else {
                        int look = (getBuffer >> (bitsLeft - HUFF_LOOKAHEAD)) & 0xFF;
                        int nb = tbl.lookNbits[look];
                        if (nb != 0) {
                            bitsLeft -= nb;
                            s = tbl.lookSym[look];
                        } else {
                            s = entropy.jpegHuffDecode(cinfo, getBuffer, bitsLeft, tbl, HUFF_LOOKAHEAD + 1);
                            getBuffer = entropy.brGetBuffer;
                            bitsLeft = entropy.brBitsLeft;
                        }
                    }
                    r = s >> 4;
                    s &= 15;
                    if (s != 0) {
                        k += r;
                        if (bitsLeft < s) {
                            entropy.jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, s);
                            getBuffer = entropy.brGetBuffer;
                            bitsLeft = entropy.brBitsLeft;
                        }
                        r = (getBuffer >> (bitsLeft -= s)) & BMASK[s];
                        s = r <= BMASK[s - 1] ? r - BMASK[s] : r;
                        block[blockOff + naturalOrder[k]] = (short) (s << al);
                    } else {
                        if (r != 15) {
                            // EOBr: a run of 2^r blocks plus r appended bits, this one included.
                            if (r != 0) {
                                eobrun = 1 << r;
                                if (bitsLeft < r) {
                                    entropy.jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, r);
                                    getBuffer = entropy.brGetBuffer;
                                    bitsLeft = entropy.brBitsLeft;
                                }
                                r = (getBuffer >> (bitsLeft -= r)) & BMASK[r];
                                eobrun += r;
                                eobrun--;
                            }
                            break;
                        }
                        k += 15;
                    }
                }

                src.nextInputByte = entropy.brNextInputByte;
                src.bytesInBuffer = entropy.brBytesInBuffer;
                entropy.bitstateGetBuffer = getBuffer;
                entropy.bitstateBitsLeft = bitsLeft;
            }

            entropy.savedEobrun = eobrun;
        }

        if (cinfo.restartInterval != 0) {
            entropy.restartsToGo--;
        }
    }

    /**
     * {@code decode_mcu_DC_refine}: the next bit of each block's two's-complement DC value. Out of data the bits
     * read are zero and change nothing, so the out-of-data flag is not tested.
     */
    static void decodeMcuDcRefine(JdHuff entropy, JpegDecompress cinfo, short[][] mcuData, int[] mcuOffset) {
        if (cinfo.restartInterval != 0) {
            if (entropy.restartsToGo == 0) {
                entropy.processRestart(cinfo);
            }
        }

        IioDecoder src = cinfo.iio;
        entropy.brNextInputByte = src.nextInputByte;
        entropy.brBytesInBuffer = src.bytesInBuffer;
        int getBuffer = entropy.bitstateGetBuffer;
        int bitsLeft = entropy.bitstateBitsLeft;

        int p1 = 1 << cinfo.al;

        for (int blkn = 0; blkn < cinfo.blocksInMcu; blkn++) {
            if (bitsLeft < 1) {
                entropy.jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, 1);
                getBuffer = entropy.brGetBuffer;
                bitsLeft = entropy.brBitsLeft;
            }
            if (((getBuffer >> (bitsLeft -= 1)) & BMASK[1]) != 0) {
                short[] block = mcuData[blkn];
                int blockOff = mcuOffset[blkn];
                block[blockOff] = (short) (block[blockOff] | p1);
            }
        }

        src.nextInputByte = entropy.brNextInputByte;
        src.bytesInBuffer = entropy.brBytesInBuffer;
        entropy.bitstateGetBuffer = getBuffer;
        entropy.bitstateBitsLeft = bitsLeft;

        if (cinfo.restartInterval != 0) {
            entropy.restartsToGo--;
        }
    }

    /**
     * {@code decode_mcu_AC_refine}: a successive approximation refinement scan of AC coefficients. A correction bit
     * of 1 increases the absolute value of an already nonzero coefficient; newly nonzero coefficients are +-1 in
     * the bit position being coded.
     */
    static void decodeMcuAcRefine(JdHuff entropy, JpegDecompress cinfo, short[][] mcuData, int[] mcuOffset) {
        if (cinfo.restartInterval != 0) {
            if (entropy.restartsToGo == 0) {
                entropy.processRestart(cinfo);
            }
        }

        if (!entropy.insufficientData) {
            int se = cinfo.se;
            int p1 = 1 << cinfo.al;
            int m1 = -p1;
            int[] naturalOrder = cinfo.naturalOrder;

            IioDecoder src = cinfo.iio;
            entropy.brNextInputByte = src.nextInputByte;
            entropy.brBytesInBuffer = src.bytesInBuffer;
            int getBuffer = entropy.bitstateGetBuffer;
            int bitsLeft = entropy.bitstateBitsLeft;
            int eobrun = entropy.savedEobrun;

            short[] block = mcuData[0];
            int blockOff = mcuOffset[0];
            JdHuff.DDerivedTbl tbl = entropy.acDerivedTbl;

            int k = cinfo.ss;

            if (eobrun == 0) {
                do {
                    int s;
                    int r;
                    if (bitsLeft < HUFF_LOOKAHEAD) {
                        entropy.jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, 0);
                        getBuffer = entropy.brGetBuffer;
                        bitsLeft = entropy.brBitsLeft;
                    }
                    if (bitsLeft < HUFF_LOOKAHEAD) {
                        s = entropy.jpegHuffDecode(cinfo, getBuffer, bitsLeft, tbl, 1);
                        getBuffer = entropy.brGetBuffer;
                        bitsLeft = entropy.brBitsLeft;
                    } else {
                        int look = (getBuffer >> (bitsLeft - HUFF_LOOKAHEAD)) & 0xFF;
                        int nb = tbl.lookNbits[look];
                        if (nb != 0) {
                            bitsLeft -= nb;
                            s = tbl.lookSym[look];
                        } else {
                            s = entropy.jpegHuffDecode(cinfo, getBuffer, bitsLeft, tbl, HUFF_LOOKAHEAD + 1);
                            getBuffer = entropy.brGetBuffer;
                            bitsLeft = entropy.brBitsLeft;
                        }
                    }
                    r = s >> 4;
                    s &= 15;
                    if (s != 0) {
                        // The size of a newly nonzero coefficient should always be 1.
                        if (s != 1) {
                            cinfo.err.warnms(JError.JWRN_HUFF_BAD_CODE);
                        }
                        if (bitsLeft < 1) {
                            entropy.jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, 1);
                            getBuffer = entropy.brGetBuffer;
                            bitsLeft = entropy.brBitsLeft;
                        }
                        if (((getBuffer >> (bitsLeft -= 1)) & BMASK[1]) != 0) {
                            s = p1;
                        } else {
                            s = m1;
                        }
                    } else {
                        if (r != 15) {
                            // EOBr: the rest of the block is handled by the end-of-band logic below.
                            eobrun = 1 << r;
                            if (r != 0) {
                                if (bitsLeft < r) {
                                    entropy.jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, r);
                                    getBuffer = entropy.brGetBuffer;
                                    bitsLeft = entropy.brBitsLeft;
                                }
                                r = (getBuffer >> (bitsLeft -= r)) & BMASK[r];
                                eobrun += r;
                            }
                            break;
                        }
                        // ZRL: s stays 0.
                    }
                    // Advance over already-nonzero coefficients, appending their correction bits, and over r
                    // still-zero ones.
                    do {
                        int thiscoef = blockOff + naturalOrder[k];
                        if (block[thiscoef] != 0) {
                            if (bitsLeft < 1) {
                                entropy.jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, 1);
                                getBuffer = entropy.brGetBuffer;
                                bitsLeft = entropy.brBitsLeft;
                            }
                            if (((getBuffer >> (bitsLeft -= 1)) & BMASK[1]) != 0) {
                                if ((block[thiscoef] & p1) == 0) {
                                    if (block[thiscoef] >= 0) {
                                        block[thiscoef] = (short) (block[thiscoef] + p1);
                                    } else {
                                        block[thiscoef] = (short) (block[thiscoef] + m1);
                                    }
                                }
                            }
                        } else {
                            if (--r < 0) {
                                break;
                            }
                        }
                        k++;
                    } while (k <= se);
                    if (s != 0) {
                        int pos = naturalOrder[k];
                        block[blockOff + pos] = (short) s;
                    }
                    k++;
                } while (k <= se);
            }

            if (eobrun != 0) {
                // The positions after the end of band get a correction bit for each already-nonzero coefficient.
                do {
                    int thiscoef = blockOff + naturalOrder[k];
                    if (block[thiscoef] != 0) {
                        if (bitsLeft < 1) {
                            entropy.jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, 1);
                            getBuffer = entropy.brGetBuffer;
                            bitsLeft = entropy.brBitsLeft;
                        }
                        if (((getBuffer >> (bitsLeft -= 1)) & BMASK[1]) != 0) {
                            if ((block[thiscoef] & p1) == 0) {
                                if (block[thiscoef] >= 0) {
                                    block[thiscoef] = (short) (block[thiscoef] + p1);
                                } else {
                                    block[thiscoef] = (short) (block[thiscoef] + m1);
                                }
                            }
                        }
                    }
                    k++;
                } while (k <= se);
                eobrun--;
            }

            src.nextInputByte = entropy.brNextInputByte;
            src.bytesInBuffer = entropy.brBytesInBuffer;
            entropy.bitstateGetBuffer = getBuffer;
            entropy.bitstateBitsLeft = bitsLeft;
            entropy.savedEobrun = eobrun;
        }

        if (cinfo.restartInterval != 0) {
            entropy.restartsToGo--;
        }
    }

    /**
     * The progressive arm of {@code start_pass_huff_decoder}: validates the scan, updates the progression status
     * (an inconsistent sequence is only a warning), selects the MCU decoder and builds the scan's tables.
     */
    static void startPassProgressive(JdHuff entropy, JpegDecompress cinfo) {
        boolean bad = false;
        if (cinfo.ss == 0) {
            if (cinfo.se != 0) {
                bad = true;
            }
        } else {
            // Ss and Se came from unsigned bytes, so they need no check against 0.
            if (cinfo.se < cinfo.ss || cinfo.se > cinfo.limSe) {
                bad = true;
            }
            // AC scans may have only one component.
            if (cinfo.compsInScan != 1) {
                bad = true;
            }
        }
        if (cinfo.ah != 0) {
            // A successive approximation refinement scan must have Al = Ah - 1.
            if (cinfo.ah - 1 != cinfo.al) {
                bad = true;
            }
        }
        // Al above 13 is rejected, although the standard does not say so for 8-bit precision.
        if (bad || cinfo.al > 13) {
            throw cinfo.err.errexit4(JError.JERR_BAD_PROGRESSION, cinfo.ss, cinfo.se, cinfo.ah, cinfo.al);
        }

        for (int ci = 0; ci < cinfo.compsInScan; ci++) {
            int cindex = cinfo.curCompInfo[ci].componentIndex;
            int[] coefBitPtr = cinfo.coefBits[cindex];
            if (cinfo.ss != 0 && coefBitPtr[0] < 0) {
                cinfo.err.warnms2(JError.JWRN_BOGUS_PROGRESSION, cindex, 0);
            }
            for (int coefi = cinfo.ss; coefi <= cinfo.se; coefi++) {
                int expected = (coefBitPtr[coefi] < 0) ? 0 : coefBitPtr[coefi];
                if (cinfo.ah != expected) {
                    cinfo.err.warnms2(JError.JWRN_BOGUS_PROGRESSION, cindex, coefi);
                }
                coefBitPtr[coefi] = cinfo.al;
            }
        }

        if (cinfo.ah == 0) {
            if (cinfo.ss == 0) {
                entropy.decodeMcu = JdHuff.DECODE_MCU_DC_FIRST;
            } else {
                entropy.decodeMcu = JdHuff.DECODE_MCU_AC_FIRST;
            }
        } else {
            if (cinfo.ss == 0) {
                entropy.decodeMcu = JdHuff.DECODE_MCU_DC_REFINE;
            } else {
                entropy.decodeMcu = JdHuff.DECODE_MCU_AC_REFINE;
            }
        }

        for (int ci = 0; ci < cinfo.compsInScan; ci++) {
            JpegComponentInfo compptr = cinfo.curCompInfo[ci];
            if (cinfo.ss == 0) {
                // DC refinement needs no table.
                if (cinfo.ah == 0) {
                    int tbl = compptr.dcTblNo;
                    JdHuff.jpegMakeDDerivedTbl(cinfo, true, tbl, entropy.derivedTbls, tbl);
                }
            } else {
                int tbl = compptr.acTblNo;
                JdHuff.jpegMakeDDerivedTbl(cinfo, false, tbl, entropy.derivedTbls, tbl);
                entropy.acDerivedTbl = entropy.derivedTbls[tbl];
            }
            entropy.savedLastDcVal[ci] = 0;
        }

        entropy.savedEobrun = 0;
    }

    /** The progressive arm of {@code jinit_huff_decoder}: the progression status table, every entry -1. */
    static void jinitProgressive(JdHuff entropy, JpegDecompress cinfo) {
        cinfo.mem.checkSmall((long) cinfo.numComponents * DCTSIZE2 * JMemMgr.SIZEOF_INT);
        cinfo.coefBits = new int[cinfo.numComponents][DCTSIZE2];
        for (int ci = 0; ci < cinfo.numComponents; ci++) {
            Arrays.fill(cinfo.coefBits[ci], -1);
        }

        for (int i = 0; i < JConsts.NUM_HUFF_TBLS; i++) {
            entropy.derivedTbls[i] = null;
        }
    }
}
