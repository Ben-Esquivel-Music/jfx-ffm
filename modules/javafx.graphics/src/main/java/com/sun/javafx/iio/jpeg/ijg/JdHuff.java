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

import static com.sun.javafx.iio.jpeg.ijg.JConsts.DCTSIZE2;

/**
 * Port of {@code jdhuff.c} of IJG libjpeg 10: Huffman entropy decoding. Branches that run only when the data
 * source suspends are omitted: {@link IioDecoder}'s source never suspends. The bit buffer is an {@code int}:
 * C's {@code INT32} buffer is only shifted left, OR-ed with bytes and read below bit 32, so its bits above 31
 * never reach a result on either width of C's {@code long}. The working copy of the source position that C
 * passes to the out-of-line helpers by pointer lives in the {@code br*} fields. The decoders of progressive
 * scans are in {@link JdHuffProg}.
 */
final class JdHuff {

    static final int DECODE_MCU = 0;
    static final int DECODE_MCU_SUB = 1;
    static final int DECODE_MCU_DC_FIRST = 2;
    static final int DECODE_MCU_AC_FIRST = 3;
    static final int DECODE_MCU_DC_REFINE = 4;
    static final int DECODE_MCU_AC_REFINE = 5;

    /** Bits of lookahead. */
    static final int HUFF_LOOKAHEAD = 8;
    /** {@code BIT_BUF_SIZE - 7}: fill the buffer with at least this many bits. */
    private static final int MIN_GET_BITS = 25;

    /** {@code bmask[n]} is the mask for the n rightmost bits. */
    static final int[] BMASK = {
        0, 0x0001, 0x0003, 0x0007, 0x000F, 0x001F, 0x003F, 0x007F, 0x00FF,
        0x01FF, 0x03FF, 0x07FF, 0x0FFF, 0x1FFF, 0x3FFF, 0x7FFF
    };

    private static final int[][] JPEG_ZIGZAG_ORDER = {
        {  0,  1,  5,  6, 14, 15, 27, 28 },
        {  2,  4,  7, 13, 16, 26, 29, 42 },
        {  3,  8, 12, 17, 25, 30, 41, 43 },
        {  9, 11, 18, 24, 31, 40, 44, 53 },
        { 10, 19, 23, 32, 39, 45, 52, 54 },
        { 20, 22, 33, 38, 46, 51, 55, 60 },
        { 21, 34, 37, 47, 50, 56, 59, 61 },
        { 35, 36, 48, 49, 57, 58, 62, 63 }
    };

    private static final int[][] JPEG_ZIGZAG_ORDER7 = {
        {  0,  1,  5,  6, 14, 15, 27 },
        {  2,  4,  7, 13, 16, 26, 28 },
        {  3,  8, 12, 17, 25, 29, 38 },
        {  9, 11, 18, 24, 30, 37, 39 },
        { 10, 19, 23, 31, 36, 40, 45 },
        { 20, 22, 32, 35, 41, 44, 46 },
        { 21, 33, 34, 42, 43, 47, 48 }
    };

    private static final int[][] JPEG_ZIGZAG_ORDER6 = {
        {  0,  1,  5,  6, 14, 15 },
        {  2,  4,  7, 13, 16, 25 },
        {  3,  8, 12, 17, 24, 26 },
        {  9, 11, 18, 23, 27, 32 },
        { 10, 19, 22, 28, 31, 33 },
        { 20, 21, 29, 30, 34, 35 }
    };

    private static final int[][] JPEG_ZIGZAG_ORDER5 = {
        {  0,  1,  5,  6, 14 },
        {  2,  4,  7, 13, 15 },
        {  3,  8, 12, 16, 21 },
        {  9, 11, 17, 20, 22 },
        { 10, 18, 19, 23, 24 }
    };

    private static final int[][] JPEG_ZIGZAG_ORDER4 = {
        { 0,  1,  5,  6 },
        { 2,  4,  7, 12 },
        { 3,  8, 11, 13 },
        { 9, 10, 14, 15 }
    };

    private static final int[][] JPEG_ZIGZAG_ORDER3 = {
        { 0, 1, 5 },
        { 2, 4, 6 },
        { 3, 7, 8 }
    };

    private static final int[][] JPEG_ZIGZAG_ORDER2 = {
        { 0, 1 },
        { 2, 3 }
    };

    /** {@code d_derived_tbl}: the decoding tables derived from one Huffman table. */
    static final class DDerivedTbl {
        /** Largest code of length k (-1 if none); {@code maxcode[17]} is a sentinel. */
        final int[] maxcode = new int[18];
        /** {@code huffval[]} index of the first symbol of code length k, less the smallest code of length k. */
        final int[] valoffset = new int[17];
        JHuffTbl pub;
        /** Indexed by the next 8 bits: the code length, or 0 if the code is longer. */
        final int[] lookNbits = new int[1 << HUFF_LOOKAHEAD];
        /** Indexed by the next 8 bits: the symbol ({@code UINT8}). */
        final int[] lookSym = new int[1 << HUFF_LOOKAHEAD];
        /** {@code lookNbits} and {@code lookSym} in one entry, see {@link #lookEntry}; 0 if the code is longer. */
        final int[] look = new int[1 << HUFF_LOOKAHEAD];
    }

    /** The {@code decode_mcu} method, as a selector. */
    int decodeMcu;

    /** {@code bitstate}: the bit buffer at the start of the MCU. */
    int bitstateGetBuffer;
    int bitstateBitsLeft;
    /** {@code saved}: the state at the start of the MCU. */
    int savedEobrun;
    final int[] savedLastDcVal = new int[JConsts.MAX_COMPS_IN_SCAN];

    /** Set once the out-of-data warning has been given for the current data segment. */
    boolean insufficientData;
    /** MCUs left in this restart interval ({@code unsigned int}). */
    int restartsToGo;

    /** Progressive mode: the derived tables, one per table number for DC and AC alike. */
    final DDerivedTbl[] derivedTbls = new DDerivedTbl[JConsts.NUM_HUFF_TBLS];
    /** Progressive mode: the table of the current AC scan. */
    DDerivedTbl acDerivedTbl;

    final DDerivedTbl[] dcDerivedTbls = new DDerivedTbl[JConsts.NUM_HUFF_TBLS];
    final DDerivedTbl[] acDerivedTbls = new DDerivedTbl[JConsts.NUM_HUFF_TBLS];

    /** The tables of each block of an MCU of this scan. */
    final DDerivedTbl[] dcCurTbls = new DDerivedTbl[JConsts.D_MAX_BLOCKS_IN_MCU];
    final DDerivedTbl[] acCurTbls = new DDerivedTbl[JConsts.D_MAX_BLOCKS_IN_MCU];
    /** How many coefficients of each block the output needs; 0 when it needs none. */
    final int[] coefLimit = new int[JConsts.D_MAX_BLOCKS_IN_MCU];

    /** {@code bitread_working_state}: the results of the out-of-line helpers. */
    int brNextInputByte;
    int brBytesInBuffer;
    int brGetBuffer;
    int brBitsLeft;

    /** The working copy of {@code saved.last_dc_val} within an MCU. */
    final int[] stateLastDcVal = new int[JConsts.MAX_COMPS_IN_SCAN];

    /** C's stack arrays of {@code jpeg_make_d_derived_tbl}, kept here so that a table build allocates none. */
    final int[] huffsize = new int[257];
    final int[] huffcode = new int[257];

    /** Calls the selected {@code decode_mcu} method. */
    void decodeMcuDispatch(JpegDecompress cinfo, short[][] mcuData, int[] mcuOffset) {
        switch (decodeMcu) {
            case DECODE_MCU -> decodeMcu(cinfo, mcuData, mcuOffset, JUtils.jpeg_natural_order, DCTSIZE2);
            case DECODE_MCU_SUB -> decodeMcu(cinfo, mcuData, mcuOffset, cinfo.naturalOrder, cinfo.limSe + 1);
            case DECODE_MCU_DC_FIRST -> JdHuffProg.decodeMcuDcFirst(this, cinfo, mcuData, mcuOffset);
            case DECODE_MCU_AC_FIRST -> JdHuffProg.decodeMcuAcFirst(this, cinfo, mcuData, mcuOffset);
            case DECODE_MCU_DC_REFINE -> JdHuffProg.decodeMcuDcRefine(this, cinfo, mcuData, mcuOffset);
            default -> JdHuffProg.decodeMcuAcRefine(this, cinfo, mcuData, mcuOffset);
        }
    }

    /**
     * {@code jpeg_make_d_derived_tbl}: computes the derived values of Huffman table {@code tblno} into
     * {@code pdtbl[index]}, allocating it if needed, and validates the table.
     */
    static void jpegMakeDDerivedTbl(JpegDecompress cinfo, boolean isDC, int tblno, DDerivedTbl[] pdtbl,
            int index) {
        int[] huffsize = cinfo.entropy.huffsize;
        int[] huffcode = cinfo.entropy.huffcode;

        if (tblno < 0 || tblno >= JConsts.NUM_HUFF_TBLS) {
            throw cinfo.err.errexit1(JError.JERR_NO_HUFF_TABLE, tblno);
        }
        JHuffTbl htbl = isDC ? cinfo.dcHuffTblPtrs[tblno] : cinfo.acHuffTblPtrs[tblno];
        if (htbl == null) {
            htbl = JComApi.jpegStdHuffTable(cinfo, isDC, tblno);
        }

        if (pdtbl[index] == null) {
            pdtbl[index] = new DDerivedTbl();
        }
        DDerivedTbl dtbl = pdtbl[index];
        dtbl.pub = htbl;

        // Figure C.1: the code length of each symbol.
        int p = 0;
        for (int l = 1; l <= 16; l++) {
            int i = htbl.bits[l];
            if (i < 0 || p + i > 256) {
                throw cinfo.err.errexit(JError.JERR_BAD_HUFF_TABLE);
            }
            while (i-- != 0) {
                huffsize[p++] = l;
            }
        }
        huffsize[p] = 0;
        int numsymbols = p;

        // Figure C.2: the codes; no code may be all ones, so each must still fit in its length.
        int code = 0;
        int si = huffsize[0];
        p = 0;
        while (huffsize[p] != 0) {
            while (huffsize[p] == si) {
                huffcode[p++] = code;
                code++;
            }
            if (code >= (1 << si)) {
                throw cinfo.err.errexit(JError.JERR_BAD_HUFF_TABLE);
            }
            code <<= 1;
            si++;
        }

        // Figure F.15: the tables for bit-sequential decoding.
        p = 0;
        for (int l = 1; l <= 16; l++) {
            if (htbl.bits[l] != 0) {
                dtbl.valoffset[l] = p - huffcode[p];
                p += htbl.bits[l];
                dtbl.maxcode[l] = huffcode[p - 1];
            } else {
                dtbl.maxcode[l] = -1;
            }
        }
        dtbl.maxcode[17] = 0xFFFFF;

        int[] lookNbits = dtbl.lookNbits;
        for (int i = 0; i < lookNbits.length; i++) {
            lookNbits[i] = 0;
            dtbl.look[i] = 0;
        }

        p = 0;
        for (int l = 1; l <= HUFF_LOOKAHEAD; l++) {
            for (int i = 1; i <= htbl.bits[l]; i++, p++) {
                int lookbits = huffcode[p] << (HUFF_LOOKAHEAD - l);
                for (int ctr = 1 << (HUFF_LOOKAHEAD - l); ctr > 0; ctr--) {
                    lookNbits[lookbits] = l;
                    dtbl.lookSym[lookbits] = htbl.huffval[p];
                    dtbl.look[lookbits] = lookEntry(isDC, l, htbl.huffval[p], lookbits);
                    lookbits++;
                }
            }
        }

        // DC symbols must lie in 0..15, which makes decoding safe; AC tables accept every byte value.
        if (isDC) {
            for (int i = 0; i < numsymbols; i++) {
                int sym = htbl.huffval[i];
                if (sym < 0 || sym > 15) {
                    throw cinfo.err.errexit(JError.JERR_BAD_HUFF_TABLE);
                }
            }
        }
    }

    /**
     * The packed lookahead entry for the 8 bits {@code lookbits}, which start with a code of length l for symbol
     * {@code sym}: bits 0-7 hold the symbol, 8-11 the code length. For an AC symbol whose value bits also lie in
     * the lookahead, bits 12-15 hold the code length plus the value length and bits 16-31 the value after
     * {@code HUFF_EXTEND}.
     */
    private static int lookEntry(boolean isDC, int l, int sym, int lookbits) {
        int entry = (l << 8) | sym;
        int s = sym & 15;
        if (!isDC && s != 0 && l + s <= HUFF_LOOKAHEAD) {
            int v = (lookbits >> (HUFF_LOOKAHEAD - l - s)) & ((1 << s) - 1);
            v -= ((v - (1 << (s - 1))) >> 31) & ((1 << s) - 1);
            entry |= ((l + s) << 12) | (v << 16);
        }
        return entry;
    }

    /**
     * {@code jpeg_fill_bit_buffer}: loads the bit buffer to at least {@code MIN_GET_BITS} bits, or, at the
     * marker that ends the data segment, to {@code nbits} by stuffing zeros, warning once per segment. Leaves its
     * results in the {@code br*} fields.
     */
    void jpegFillBitBuffer(JpegDecompress cinfo, int getBuffer, int bitsLeft, int nbits) {
        IioDecoder src = cinfo.iio;
        byte[] buf = src.buf;
        int nextInputByte = brNextInputByte;
        int bytesInBuffer = brBytesInBuffer;
        boolean noMoreBytes;

        if (cinfo.unreadMarker == 0) {
            noMoreBytes = false;
            while (bitsLeft < MIN_GET_BITS) {
                if (bytesInBuffer == 0) {
                    src.fillInputBuffer();
                    nextInputByte = src.nextInputByte;
                    bytesInBuffer = src.bytesInBuffer;
                }
                bytesInBuffer--;
                int c = buf[nextInputByte++] & 0xFF;

                // FF 00 is a stuffed FF data byte; FF FF are fill bytes before a marker. Several FFs followed by
                // 00 are taken as one FF data byte, which the standard does not allow.
                if (c == 0xFF) {
                    do {
                        if (bytesInBuffer == 0) {
                            src.fillInputBuffer();
                            nextInputByte = src.nextInputByte;
                            bytesInBuffer = src.bytesInBuffer;
                        }
                        bytesInBuffer--;
                        c = buf[nextInputByte++] & 0xFF;
                    } while (c == 0xFF);

                    if (c == 0) {
                        c = 0xFF;
                    } else {
                        cinfo.unreadMarker = c;
                        noMoreBytes = true;
                        break;
                    }
                }

                getBuffer = (getBuffer << 8) | c;
                bitsLeft += 8;
            }
        } else {
            noMoreBytes = true;
        }

        if (noMoreBytes) {
            if (nbits > bitsLeft) {
                // Corrupt data: zeros are stuffed in so that some image comes out, with one warning per segment.
                if (!insufficientData) {
                    cinfo.err.warnms(JError.JWRN_HIT_MARKER);
                    insufficientData = true;
                }
                getBuffer <<= MIN_GET_BITS - bitsLeft;
                bitsLeft = MIN_GET_BITS;
            }
        }

        brNextInputByte = nextInputByte;
        brBytesInBuffer = bytesInBuffer;
        brGetBuffer = getBuffer;
        brBitsLeft = bitsLeft;
    }

    /**
     * {@code jpeg_huff_decode}: decodes a code of at least {@code minBits} bits, one bit at a time. Leaves the
     * bit buffer in {@link #brGetBuffer} and {@link #brBitsLeft}.
     */
    int jpegHuffDecode(JpegDecompress cinfo, int getBuffer, int bitsLeft, DDerivedTbl htbl, int minBits) {
        int l = minBits;

        if (bitsLeft < l) {
            jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, l);
            getBuffer = brGetBuffer;
            bitsLeft = brBitsLeft;
        }
        int code = (getBuffer >> (bitsLeft -= l)) & BMASK[l];

        while (code > htbl.maxcode[l]) {
            code <<= 1;
            if (bitsLeft < 1) {
                jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, 1);
                getBuffer = brGetBuffer;
                bitsLeft = brBitsLeft;
            }
            code |= (getBuffer >> (bitsLeft -= 1)) & BMASK[1];
            l++;
        }

        brGetBuffer = getBuffer;
        brBitsLeft = bitsLeft;

        // Garbage input can reach the sentinel length 17.
        if (l > 16) {
            cinfo.err.warnms(JError.JWRN_HUFF_BAD_CODE);
            return 0;
        }

        return htbl.pub.huffval[code + htbl.valoffset[l]];
    }

    /** {@code finish_pass_huff}: whole bytes left in the bit buffer count as discarded before the marker. */
    void finishPassHuff(JpegDecompress cinfo) {
        cinfo.marker.discardedBytes += bitstateBitsLeft / 8;
        bitstateBitsLeft = 0;
    }

    /** {@code process_restart}: reads the restart marker and resets the decoder. */
    void processRestart(JpegDecompress cinfo) {
        finishPassHuff(cinfo);

        cinfo.marker.readRestartMarker(cinfo);

        for (int ci = 0; ci < cinfo.compsInScan; ci++) {
            savedLastDcVal[ci] = 0;
        }
        savedEobrun = 0;

        restartsToGo = cinfo.restartInterval;

        // Right at a marker the next segment is empty: keeping the flag avoids emitting bogus pixels for it.
        if (cinfo.unreadMarker == 0) {
            insufficientData = false;
        }
    }

    /**
     * {@code decode_mcu} (jdhuff.c:1207-1324) and {@code decode_mcu_sub} (jdhuff.c:1078-1199), which differ only
     * in the zigzag table and the last coefficient, {@code end - 1}: decodes one MCU into blocks the caller zeroed.
     * Out of data, the MCU stays zero: the rest of the segment is uniform gray.
     * <p>
     * The shape differs from the C; the result is the same. A block is one loop over the DC difference and the AC
     * coefficients that makes no call, so that C2 keeps its state in registers. A coefficient that would need a
     * call goes, before any of its bits is consumed, to {@link #decodeCoef}, the C's code for one coefficient:
     * when a fill of the bit buffer meets fewer than four bytes in the buffer, a 0xFF byte or a marker already
     * read (for other bytes the C's fill loop only appends bytes until 25 bits are buffered, which the loop does
     * at once), and when a code is longer than the lookahead and fewer than 16 bits are buffered (with 16 the C's
     * {@code jpeg_huff_decode} reads no byte, and the loop decodes the code in place). The loop fills where the
     * C fills, so every byte is read at the same point. A coefficient is stored while k, before its run is added,
     * is below the block's limit (the C's first AC loop) and dropped after that (the second). One lookahead entry
     * ({@link #lookEntry}) gives the code length and symbol and, when the value bits lie in the lookahead too, the
     * value, which the C reads there because its {@code CHECK_BIT_BUFFER} finds the bits buffered.
     * {@code BIT_MASK} and {@code HUFF_EXTEND} are computed, as in the C's {@code AVOID_TABLES} forms.
     */
    private void decodeMcu(JpegDecompress cinfo, short[][] mcuData, int[] mcuOffset, int[] naturalOrder, int end) {
        if (cinfo.restartInterval != 0) {
            if (restartsToGo == 0) {
                processRestart(cinfo);
            }
        }

        if (!insufficientData) {
            IioDecoder src = cinfo.iio;
            byte[] buf = src.buf;
            brNextInputByte = src.nextInputByte;
            brBytesInBuffer = src.bytesInBuffer;
            brGetBuffer = bitstateGetBuffer;
            brBitsLeft = bitstateBitsLeft;
            System.arraycopy(savedLastDcVal, 0, stateLastDcVal, 0, JConsts.MAX_COMPS_IN_SCAN);

            for (int blkn = 0; blkn < cinfo.blocksInMcu; blkn++) {
                short[] block = mcuData[blkn];
                int blockOff = mcuOffset[blkn];
                int limit = coefLimit[blkn];
                DDerivedTbl htbl = dcCurTbls[blkn];
                int k = 0;
                while (k < end) {
                    if (cinfo.unreadMarker == 0) {
                        int[] look = htbl.look;
                        int getBuffer = brGetBuffer;
                        int bitsLeft = brBitsLeft;
                        int next = brNextInputByte;
                        int avail = brBytesInBuffer;
                        while (k < end) {
                            if (bitsLeft < HUFF_LOOKAHEAD) {
                                if (avail < 4) {
                                    break;
                                }
                                int w = (buf[next] & 0xFF) << 24 | (buf[next + 1] & 0xFF) << 16
                                        | (buf[next + 2] & 0xFF) << 8 | (buf[next + 3] & 0xFF);
                                // Nonzero when one of the four bytes is 0xFF.
                                if (((~w - 0x01010101) & w & 0x80808080) != 0) {
                                    break;
                                }
                                // The C's fill loop appends n bytes to reach 25 bits; two shifts, because Java
                                // ignores a shift by 32.
                                int n = (32 - bitsLeft) >> 3;
                                getBuffer = ((getBuffer << 8) << ((n - 1) << 3)) | (w >>> ((4 - n) << 3));
                                bitsLeft += n << 3;
                                next += n;
                                avail -= n;
                            }
                            int nb;
                            int sym = look[(getBuffer >> (bitsLeft - HUFF_LOOKAHEAD)) & 0xFF];
                            int t = (sym >> 12) & 15;
                            if (t != 0) {
                                boolean keep = k < limit;
                                k += (sym >> 4) & 15;
                                bitsLeft -= t;
                                if (keep) {
                                    block[blockOff + naturalOrder[k]] = (short) (sym >> 16);
                                }
                                k++;
                                continue;
                            }
                            if (sym != 0) {
                                nb = (sym >> 8) & 15;
                            } else {
                                if (bitsLeft < 16) {
                                    break;
                                }
                                int[] maxcode = htbl.maxcode;
                                int code;
                                nb = HUFF_LOOKAHEAD + 1;
                                while ((code = (getBuffer >> (bitsLeft - nb)) & ((1 << nb) - 1)) > maxcode[nb]) {
                                    nb++;
                                }
                                if (nb > 16) {
                                    break;
                                }
                                sym = htbl.pub.huffval[code + htbl.valoffset[nb]];
                            }
                            int r = (sym >> 4) & 15;
                            int s = sym & 15;
                            if (bitsLeft - nb < s) {
                                if (avail < 4) {
                                    break;
                                }
                                int w = (buf[next] & 0xFF) << 24 | (buf[next + 1] & 0xFF) << 16
                                        | (buf[next + 2] & 0xFF) << 8 | (buf[next + 3] & 0xFF);
                                // Nonzero when one of the four bytes is 0xFF.
                                if (((~w - 0x01010101) & w & 0x80808080) != 0) {
                                    break;
                                }
                                bitsLeft -= nb;
                                // The C's fill loop appends n bytes to reach 25 bits; two shifts, because Java
                                // ignores a shift by 32.
                                int n = (32 - bitsLeft) >> 3;
                                getBuffer = ((getBuffer << 8) << ((n - 1) << 3)) | (w >>> ((4 - n) << 3));
                                bitsLeft += n << 3;
                                next += n;
                                avail -= n;
                            } else {
                                bitsLeft -= nb;
                            }
                            if (k == 0) {
                                bitsLeft -= s;
                                if (limit != 0) {
                                    int v = (getBuffer >> bitsLeft) & ((1 << s) - 1);
                                    v -= ((v - (1 << (s - 1))) >> 31) & ((1 << s) - 1);
                                    int ci = cinfo.mcuMembership[blkn];
                                    v += stateLastDcVal[ci];
                                    stateLastDcVal[ci] = v;
                                    block[blockOff] = (short) v;
                                }
                                k = 1;
                                htbl = acCurTbls[blkn];
                                if (htbl == null) {
                                    break;
                                }
                                look = htbl.look;
                            } else if (s != 0) {
                                boolean keep = k < limit;
                                k += r;
                                bitsLeft -= s;
                                if (keep) {
                                    int v = (getBuffer >> bitsLeft) & ((1 << s) - 1);
                                    v -= ((v - (1 << (s - 1))) >> 31) & ((1 << s) - 1);
                                    block[blockOff + naturalOrder[k]] = (short) v;
                                }
                                k++;
                            } else {
                                if (r != 15) {
                                    k = end;
                                    break;
                                }
                                k += 16;
                            }
                        }
                        brGetBuffer = getBuffer;
                        brBitsLeft = bitsLeft;
                        brNextInputByte = next;
                        brBytesInBuffer = avail;
                    }
                    if (k < end) {
                        boolean dc = k == 0;
                        k = decodeCoef(cinfo, htbl, block, blockOff, k, limit, naturalOrder, blkn);
                        if (dc) {
                            htbl = acCurTbls[blkn];
                        }
                    }
                }
            }

            src.nextInputByte = brNextInputByte;
            src.bytesInBuffer = brBytesInBuffer;
            bitstateGetBuffer = brGetBuffer;
            bitstateBitsLeft = brBitsLeft;
            System.arraycopy(stateLastDcVal, 0, savedLastDcVal, 0, JConsts.MAX_COMPS_IN_SCAN);
        }

        if (cinfo.restartInterval != 0) {
            restartsToGo--;
        }
    }

    /**
     * One step of {@code decode_mcu}'s block loop in the C's form, on the bit reader state of the {@code br*}
     * fields: the DC difference when {@code k} is 0, else one AC symbol. Returns the next k; an end of block
     * returns {@code Integer.MAX_VALUE}.
     */
    private int decodeCoef(JpegDecompress cinfo, DDerivedTbl htbl, short[] block, int blockOff, int k, int limit,
            int[] naturalOrder, int blkn) {
        int getBuffer = brGetBuffer;
        int bitsLeft = brBitsLeft;
        int s;
        if (bitsLeft < HUFF_LOOKAHEAD) {
            jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, 0);
            getBuffer = brGetBuffer;
            bitsLeft = brBitsLeft;
        }
        if (bitsLeft < HUFF_LOOKAHEAD) {
            s = jpegHuffDecode(cinfo, getBuffer, bitsLeft, htbl, 1);
            getBuffer = brGetBuffer;
            bitsLeft = brBitsLeft;
        } else {
            int look = (getBuffer >> (bitsLeft - HUFF_LOOKAHEAD)) & 0xFF;
            int nb = htbl.lookNbits[look];
            if (nb != 0) {
                bitsLeft -= nb;
                s = htbl.lookSym[look];
            } else {
                s = jpegHuffDecode(cinfo, getBuffer, bitsLeft, htbl, HUFF_LOOKAHEAD + 1);
                getBuffer = brGetBuffer;
                bitsLeft = brBitsLeft;
            }
        }

        boolean keep;
        int r = 0;
        if (k == 0) {
            keep = limit != 0;
        } else {
            r = s >> 4;
            s &= 15;
            keep = k < limit;
        }
        if (s != 0) {
            k += r;
            if (bitsLeft < s) {
                jpegFillBitBuffer(cinfo, getBuffer, bitsLeft, s);
                getBuffer = brGetBuffer;
                bitsLeft = brBitsLeft;
            }
            bitsLeft -= s;
            if (keep) {
                r = (getBuffer >> bitsLeft) & BMASK[s];
                s = r <= BMASK[s - 1] ? r - BMASK[s] : r;
            }
        } else if (k != 0) {
            k = r == 15 ? k + 15 : Integer.MAX_VALUE - 1;
        }
        brGetBuffer = getBuffer;
        brBitsLeft = bitsLeft;

        if (k == 0) {
            if (keep) {
                int ci = cinfo.mcuMembership[blkn];
                s += stateLastDcVal[ci];
                stateLastDcVal[ci] = s;
                block[blockOff] = (short) s;
            }
        } else if (keep && s != 0) {
            // The extra entries of naturalOrder keep a corrupt k past the last coefficient in the block.
            block[blockOff + naturalOrder[k]] = (short) s;
        }
        return k + 1;
    }

    /** {@code start_pass_huff_decoder}: initialises for a Huffman-compressed scan. */
    void startPassHuffDecoder(JpegDecompress cinfo) {
        if (cinfo.progressiveMode) {
            JdHuffProg.startPassProgressive(this, cinfo);
        } else {
            // This ought to be an error, but there are baseline files with all zeros in these bytes.
            if (cinfo.ss != 0 || cinfo.ah != 0 || cinfo.al != 0
                    || ((cinfo.isBaseline || cinfo.se < DCTSIZE2) && cinfo.se != cinfo.limSe)) {
                cinfo.err.warnms(JError.JWRN_NOT_SEQUENTIAL);
            }

            if (cinfo.limSe != DCTSIZE2 - 1) {
                decodeMcu = DECODE_MCU_SUB;
            } else {
                decodeMcu = DECODE_MCU;
            }

            for (int ci = 0; ci < cinfo.compsInScan; ci++) {
                JpegComponentInfo compptr = cinfo.curCompInfo[ci];
                int tbl = compptr.dcTblNo;
                jpegMakeDDerivedTbl(cinfo, true, tbl, dcDerivedTbls, tbl);
                if (cinfo.limSe != 0) {
                    tbl = compptr.acTblNo;
                    jpegMakeDDerivedTbl(cinfo, false, tbl, acDerivedTbls, tbl);
                }
                savedLastDcVal[ci] = 0;
            }

            for (int blkn = 0; blkn < cinfo.blocksInMcu; blkn++) {
                int ci = cinfo.mcuMembership[blkn];
                JpegComponentInfo compptr = cinfo.curCompInfo[ci];
                dcCurTbls[blkn] = dcDerivedTbls[compptr.dcTblNo];
                acCurTbls[blkn] = cinfo.limSe != 0 ? acDerivedTbls[compptr.acTblNo] : null;
                if (compptr.componentNeeded) {
                    ci = compptr.dctVScaledSize;
                    int i = compptr.dctHScaledSize;
                    switch (cinfo.limSe) {
                        case 1 * 1 - 1 -> coefLimit[blkn] = 1;
                        case 2 * 2 - 1 -> coefLimit[blkn] = 1 + zigzag(JPEG_ZIGZAG_ORDER2, 2, ci, i);
                        case 3 * 3 - 1 -> coefLimit[blkn] = 1 + zigzag(JPEG_ZIGZAG_ORDER3, 3, ci, i);
                        case 4 * 4 - 1 -> coefLimit[blkn] = 1 + zigzag(JPEG_ZIGZAG_ORDER4, 4, ci, i);
                        case 5 * 5 - 1 -> coefLimit[blkn] = 1 + zigzag(JPEG_ZIGZAG_ORDER5, 5, ci, i);
                        case 6 * 6 - 1 -> coefLimit[blkn] = 1 + zigzag(JPEG_ZIGZAG_ORDER6, 6, ci, i);
                        case 7 * 7 - 1 -> coefLimit[blkn] = 1 + zigzag(JPEG_ZIGZAG_ORDER7, 7, ci, i);
                        default -> coefLimit[blkn] = 1 + zigzag(JPEG_ZIGZAG_ORDER, 8, ci, i);
                    }
                } else {
                    coefLimit[blkn] = 0;
                }
            }
        }

        bitstateBitsLeft = 0;
        bitstateGetBuffer = 0;
        insufficientData = false;

        restartsToGo = cinfo.restartInterval;
    }

    /**
     * The zigzag index of the last coefficient a {@code rows} x {@code cols} output needs from an
     * {@code n} x {@code n} block; a size outside {@code 1..n} counts as {@code n}.
     */
    private static int zigzag(int[][] order, int n, int rows, int cols) {
        if (rows <= 0 || rows > n) {
            rows = n;
        }
        if (cols <= 0 || cols > n) {
            cols = n;
        }
        return order[rows - 1][cols - 1];
    }

    /** {@code jinit_huff_decoder}. */
    static void jinitHuffDecoder(JpegDecompress cinfo) {
        JdHuff entropy = new JdHuff();
        cinfo.entropy = entropy;

        if (cinfo.progressiveMode) {
            JdHuffProg.jinitProgressive(entropy, cinfo);
        } else {
            for (int i = 0; i < JConsts.NUM_HUFF_TBLS; i++) {
                entropy.dcDerivedTbls[i] = null;
                entropy.acDerivedTbls[i] = null;
            }
        }
    }
}
