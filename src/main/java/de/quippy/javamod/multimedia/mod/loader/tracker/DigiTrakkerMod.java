/*
 * @(#) DigiTrakkerMod.java
 *
 *-----------------------------------------------------------------------
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 2 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program; if not, write to the Free Software
 *  Foundation, Inc., 675 Mass Ave, Cambridge, MA 02139, USA.
 *----------------------------------------------------------------------
 */

package de.quippy.javamod.multimedia.mod.loader.tracker;

import java.io.DataInput;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import de.quippy.javamod.io.ModfileInputStream;
import de.quippy.javamod.io.RandomAccessInputStream;
import de.quippy.javamod.multimedia.mod.ModConstants;
import de.quippy.javamod.multimedia.mod.loader.instrument.Envelope;
import de.quippy.javamod.multimedia.mod.loader.instrument.Envelope.EnvelopeType;
import de.quippy.javamod.multimedia.mod.loader.instrument.Instrument;
import de.quippy.javamod.multimedia.mod.loader.instrument.InstrumentsContainer;
import de.quippy.javamod.multimedia.mod.loader.instrument.Sample;
import de.quippy.javamod.multimedia.mod.loader.pattern.Pattern;
import de.quippy.javamod.multimedia.mod.loader.pattern.PatternContainer;
import de.quippy.javamod.multimedia.mod.loader.pattern.PatternElement;
import de.quippy.javamod.multimedia.mod.midi.MidiMacros;
import de.quippy.javamod.multimedia.mod.mixer.BasicModMixer;
import de.quippy.javamod.multimedia.mod.mixer.ScreamTrackerMixer;


/**
 * DigiTrakker (MDL) module loader, ported from OpenMPT's Load_mdl.cpp.
 * <p>
 * MDL modules are converted internally to IT format.
 */
public class DigiTrakkerMod extends ScreamTrackerMod {

    private static final String[] MODFILEEXTENSION = {
            "mdl"
    };

    private static final int MAX_SAMPLES = 256;
    private static final int MAX_INSTRUMENTS = 256;

    // 16-bit little-endian chunk IDs
    private static final int ID_INFO = 'I' | ('N' << 8);
    private static final int ID_MESSAGE = 'M' | ('E' << 8);
    private static final int ID_PATS = 'P' | ('A' << 8);
    private static final int ID_PATNAMES = 'P' | ('N' << 8);
    private static final int ID_TRACKS = 'T' | ('R' << 8);
    private static final int ID_INSTRS = 'I' | ('I' << 8);
    private static final int ID_VOLENVS = 'V' | ('E' << 8);
    private static final int ID_PANENVS = 'P' | ('E' << 8);
    private static final int ID_FREQENVS = 'F' | ('E' << 8);
    private static final int ID_SAMPLEINFO = 'I' | ('S' << 8);
    private static final int ID_SAMPLEDATA = 'S' | ('A' << 8);

    // Note event flags
    private static final int MDLNOTE_NOTE = 1 << 0;
    private static final int MDLNOTE_SAMPLE = 1 << 1;
    private static final int MDLNOTE_VOLUME = 1 << 2;
    private static final int MDLNOTE_EFFECTS = 1 << 3;
    private static final int MDLNOTE_PARAM1 = 1 << 4;
    private static final int MDLNOTE_PARAM2 = 1 << 5;

    // IT effect command codes used in JavaMod's PatternElementIT / ScreamTrackerMixer
    private static final int CMD_NONE = 0x00;
    private static final int CMD_SPEED = 0x01;
    private static final int CMD_POSITIONJUMP = 0x02;
    private static final int CMD_PATTERNBREAK = 0x03;
    private static final int CMD_VOLUMESLIDE = 0x04;
    private static final int CMD_PORTAMENTODOWN = 0x05;
    private static final int CMD_PORTAMENTOUP = 0x06;
    private static final int CMD_TONEPORTAMENTO = 0x07;
    private static final int CMD_VIBRATO = 0x08;
    private static final int CMD_TREMOR = 0x09;
    private static final int CMD_ARPEGGIO = 0x0A;
    private static final int CMD_VIBRATOVOL = 0x0B;
    private static final int CMD_TONEPORTAVOL = 0x0C;
    private static final int CMD_OFFSET = 0x0F;
    private static final int CMD_PANNINGSLIDE = 0x10;
    private static final int CMD_RETRIG = 0x11;
    private static final int CMD_TREMOLO = 0x12;
    private static final int CMD_S3MCMDEX = 0x13;
    private static final int CMD_TEMPO = 0x14;
    private static final int CMD_GLOBALVOLUME = 0x16;
    private static final int CMD_GLOBALVOLSLIDE = 0x17;
    private static final int CMD_PANNING8 = 0x18;
    private static final int CMD_FINETUNE = 0x1E;

    // IT volume column command codes
    private static final int VOLCMD_NONE = 0x00;
    private static final int VOLCMD_VOLUME = 0x01;
    private static final int VOLCMD_VOLSLIDEDOWN = 0x02;
    private static final int VOLCMD_VOLSLIDEUP = 0x03;
    private static final int VOLCMD_FINEVOLDOWN = 0x04;
    private static final int VOLCMD_FINEVOLUP = 0x05;
    private static final int VOLCMD_VIBRATODEPTH = 0x07;
    private static final int VOLCMD_PANNING = 0x08;
    private static final int VOLCMD_TONEPORTAMENTO = 0x0B;
    private static final int VOLCMD_PORTADOWN = 0x0C;
    private static final int VOLCMD_PORTAUP = 0x0D;
    private static final int VOLCMD_OFFSET = 0x0E;

    // IT vibrato waveform types (0=sine, 1=ramp down, 2=square)
    private static final int[] MDL_VIBRATO_TYPE = {0, 1, 2, 0};

    private static final int[] MDL_EFF_TRANS = {
            /* 0 */ CMD_NONE,
            /* 1st column only */
            /* 1 */ CMD_PORTAMENTOUP,
            /* 2 */ CMD_PORTAMENTODOWN,
            /* 3 */ CMD_TONEPORTAMENTO,
            /* 4 */ CMD_VIBRATO,
            /* 5 */ CMD_ARPEGGIO,
            /* 6 */ CMD_NONE,
            /* Either column */
            /* 7 */ CMD_TEMPO,
            /* 8 */ CMD_PANNING8,
            /* 9 */ CMD_S3MCMDEX,
            /* A */ CMD_NONE,
            /* B */ CMD_POSITIONJUMP,
            /* C */ CMD_GLOBALVOLUME,
            /* D */ CMD_PATTERNBREAK,
            /* E */ CMD_S3MCMDEX,
            /* F */ CMD_SPEED,
            /* 2nd column only */
            /* G */ CMD_VOLUMESLIDE, // up
            /* H */ CMD_VOLUMESLIDE, // down
            /* I */ CMD_RETRIG,
            /* J */ CMD_TREMOLO,
            /* K */ CMD_TREMOR,
            /* L */ CMD_NONE
    };

    private static final int[] EFFECT_WEIGHTS = {
            CMD_NONE,
            CMD_TREMOLO,
            CMD_VIBRATO,
            CMD_FINETUNE,
            CMD_S3MCMDEX,
            CMD_PANNINGSLIDE,
            CMD_PANNING8,
            CMD_PORTAMENTOUP,
            CMD_PORTAMENTODOWN,
            CMD_VOLUMESLIDE,
            CMD_VIBRATOVOL,
            CMD_OFFSET,
            CMD_TREMOR,
            CMD_RETRIG,
            CMD_ARPEGGIO,
            CMD_TONEPORTAMENTO,
            CMD_TONEPORTAVOL,
            CMD_GLOBALVOLSLIDE,
            CMD_GLOBALVOLUME,
            CMD_TEMPO,
            CMD_SPEED,
            CMD_POSITIONJUMP,
            CMD_PATTERNBREAK
    };

    private String songMessage;

    @Override
    public String[] getFileExtensionList() {
        return MODFILEEXTENSION;
    }

    @Override
    public BasicModMixer getModMixer(int sampleRate, int doISP, int doAmigaEmulation, int doNoLoops, int maxNNAChannels) {
        return new ScreamTrackerMixer(this, sampleRate, doISP, doAmigaEmulation, doNoLoops, maxNNAChannels);
    }

    @Override
    public int getPanningSeparation() {
        return 128;
    }

    @Override
    public int getPanningValue(int channel) {
        return panningValue[channel];
    }

    @Override
    public int getChannelVolume(int channel) {
        return 64;
    }

    @Override
    public int getFrequencyTable() {
        return ModConstants.IT_AMIGA_TABLE;
    }

    @Override
    public String getSongMessage() {
        return songMessage;
    }

    @Override
    public MidiMacros getMidiConfig() {
        return null;
    }

    @Override
    public boolean getFT2Tremolo() {
        return false;
    }

    @Override
    public boolean getModSpeedIsTicks() {
        return false;
    }

    @Override
    public boolean supportsAmigaFilter() {
        return false;
    }

    @Override
    public boolean checkLoadingPossible(ModfileInputStream inputStream) throws IOException {
        if (inputStream.getLength() < 5) {
            return false;
        }
        String id = inputStream.readString(4);
        int ver = inputStream.read();
        inputStream.seek(0);
        return "DMDL".equals(id) && ver < 0x20;
    }

    /**
     * 5 bytes ("DMDL" + version < 0x20)
     */
    @Override
    public boolean checkLoadingPossible(InputStream inputStream) throws IOException {
        DataInput di = new DataInputStream(inputStream);
        byte[] buf = new byte[5];
        di.readFully(buf);
        String id = new String(buf, 0, 4, StandardCharsets.ISO_8859_1);
        int ver = buf[4] & 0xFF;
        return "DMDL".equals(id) && ver < 0x20;
    }

    private static String trimSpacePadded(byte[] buf, int off, int len) {
        int end = Math.min(buf.length, off + len);
        while (end > off && (buf[end - 1] == ' ' || buf[end - 1] == 0)) {
            end--;
        }
        return new String(buf, off, end - off, StandardCharsets.ISO_8859_1);
    }

    private static int readU16LE(byte[] buf, int off) {
        return (buf[off] & 0xFF) | ((buf[off + 1] & 0xFF) << 8);
    }

    private static long readU32LE(byte[] buf, int off) {
        return (buf[off] & 0xFFL)
                | ((buf[off + 1] & 0xFFL) << 8)
                | ((buf[off + 2] & 0xFFL) << 16)
                | ((buf[off + 3] & 0xFFL) << 24);
    }

    private static int getEffectWeight(int cmd) {
        for (int i = 0; i < EFFECT_WEIGHTS.length; i++) {
            if (EFFECT_WEIGHTS[i] == cmd) {
                return i;
            }
        }
        return 0;
    }

    private static int[] convertMDLCommand(int command, int param) {
        if (command < 0 || command >= MDL_EFF_TRANS.length) {
            return new int[] {CMD_NONE, 0};
        }
        int cmd = MDL_EFF_TRANS[command];
        param &= 0xFF;

        switch (command) {
            case 0x07: // Tempo
                param = Math.max(param, 0x20);
                break;
            case 0x08: // Panning
                param = (param & 0x7F) * 2;
                break;
            case 0x09: // Set Envelope
                if (param < 0x40) param = 0x78;
                else if (param < 0x80) param = 0x7A;
                else if (param < 0xC0) param = 0x7C;
                else cmd = CMD_NONE;
                break;
            case 0x0C: // Global volume
                param = (param + 1) / 2;
                break;
            case 0x0D: // Pattern break (BCD)
                param = 10 * (param >> 4) + (param & 0x0F);
                break;
            case 0x0E: // Special
                switch (param >> 4) {
                    case 0x0, 0x3, 0x8 -> cmd = CMD_NONE;
                    case 0x1 -> {
                        cmd = CMD_PANNINGSLIDE;
                        param = (Math.min(param & 0x0F, 0x0E) << 4) | 0x0F;
                    }
                    case 0x2 -> {
                        cmd = CMD_PANNINGSLIDE;
                        param = 0xF0 | Math.min(param & 0x0F, 0x0E);
                    }
                    case 0x4 -> param = 0x30 | (param & 0x0F);
                    case 0x5 -> {
                        cmd = CMD_FINETUNE;
                        param = ((param << 4) ^ 0x80) & 0xFF;
                    }
                    case 0x6 -> param = 0xB0 | (param & 0x0F);
                    case 0x7 -> param = 0x40 | (param & 0x0F);
                    case 0x9 -> {
                        cmd = CMD_RETRIG;
                        param &= 0x0F;
                    }
                    case 0xA -> {
                        cmd = CMD_GLOBALVOLSLIDE;
                        param = 0xF0 & (((param & 0x0F) + 1) << 3);
                    }
                    case 0xB -> {
                        cmd = CMD_GLOBALVOLSLIDE;
                        param = ((param & 0x0F) + 1) >> 1;
                    }
                    case 0xC, 0xD, 0xE -> { }
                    case 0xF -> cmd = CMD_OFFSET;
                    default -> cmd = CMD_NONE;
                }
                break;
            case 0x10: // Volslide up
                if (param < 0xE0) {
                    param = Math.min(param >> 2, 0x0F) << 4;
                } else if (param < 0xF0) {
                    param = (((param & 0x0F) << 2) | 0x0F) & 0xFF;
                } else {
                    param = ((param << 4) | 0x0F) & 0xFF;
                }
                break;
            case 0x11: // Volslide down
                if (param < 0xE0) {
                    param = Math.min(param >> 2, 0x0F);
                } else if (param < 0xF0) {
                    param = ((param & 0x0F) >> 2) | 0xF0;
                }
                break;
            default:
                break;
        }
        return new int[] {cmd, param & 0xFF};
    }

    private static int[] convertToVolCommand(int effect, int param, boolean force) {
        switch (effect) {
            case CMD_PORTAMENTOUP:
                if (!force && ((param & 3) != 0 || param >= 0xE0)) break;
                return new int[] {VOLCMD_PORTAUP, param / 4};
            case CMD_PORTAMENTODOWN:
                if (!force && ((param & 3) != 0 || param >= 0xE0)) break;
                return new int[] {VOLCMD_PORTADOWN, param / 4};
            case CMD_TONEPORTAMENTO:
                if (param >= 0xF0) return new int[] {VOLCMD_TONEPORTAMENTO, 9};
                for (int n = 0; n < ModConstants.IT_VolColumnPortaNoteSpeedTranslation.length; n++) {
                    if (force
                            ? (param <= ModConstants.IT_VolColumnPortaNoteSpeedTranslation[n])
                            : (param == ModConstants.IT_VolColumnPortaNoteSpeedTranslation[n])) {
                        return new int[] {VOLCMD_TONEPORTAMENTO, n};
                    }
                }
                break;
            case CMD_VIBRATO:
                if (force) param = Math.min(param & 0x0F, 9);
                else if ((param & 0x0F) > 9 || (param & 0xF0) != 0) break;
                return new int[] {VOLCMD_VIBRATODEPTH, param & 0x0F};
            case CMD_PANNING8:
                return new int[] {VOLCMD_PANNING, (param == 255) ? 64 : (param / 4)};
            case CMD_VOLUMESLIDE:
                if (param == 0) break;
                if ((param & 0x0F) == 0) return new int[] {VOLCMD_VOLSLIDEUP, param >> 4};
                if ((param & 0xF0) == 0) return new int[] {VOLCMD_VOLSLIDEDOWN, param};
                if ((param & 0x0F) == 0x0F) return new int[] {VOLCMD_FINEVOLUP, param >> 4};
                if ((param & 0xF0) == 0xF0) return new int[] {VOLCMD_FINEVOLDOWN, param & 0x0F};
                break;
            case CMD_S3MCMDEX:
                if ((param & 0xF0) == 0x80) return new int[] {VOLCMD_PANNING, ((param & 0x0F) << 2) + 2};
                break;
            default:
                break;
        }
        return new int[] {VOLCMD_NONE, 0};
    }

    private static void importMDLCommands(PatternElement pe, int vol, int cmd1, int cmd2, int param1, int param2) {
        if (cmd2 >= 1 && cmd2 <= 6) {
            cmd2 += 15;
        }
        int[] c1 = convertMDLCommand(cmd1, param1);
        int[] c2 = convertMDLCommand(cmd2, param2);
        int e1 = c1[0], p1 = c1[1];
        int e2 = c2[0], p2 = c2[1];

        int offset = -1;
        int otherCmd = CMD_NONE;
        if (e1 == CMD_OFFSET) {
            offset = ((p1 & 0x0F) << 8) | p2;
            p1 = ((p1 & 0x0F) != 0) ? 0xFF : p2;
            if (e2 == CMD_OFFSET) {
                e2 = CMD_NONE;
            } else {
                otherCmd = e2;
            }
        } else if (e2 == CMD_OFFSET) {
            offset = (p2 & 0x0F) << 8;
            p2 = ((p2 & 0x0F) != 0) ? 0xFF : 0;
            otherCmd = e1;
        }

        if (offset >= 0 && offset > 0xFF && getEffectWeight(otherCmd) < getEffectWeight(CMD_OFFSET)) {
            pe.setEffect(CMD_OFFSET);
            pe.setEffectOp(offset & 0xFF);
            pe.setVolumeEffect(VOLCMD_OFFSET);
            pe.setVolumeEffectOp((offset >> 8) & 0xFF);
            return;
        }

        if (vol != 0) {
            pe.setVolumeEffect(VOLCMD_VOLUME);
            pe.setVolumeEffectOp(Math.min((vol + 2) / 4, 64));
        }

        // Combine slide commands (Dxx + G00 / H00 -> Lxx / Kxx)
        if (e1 == CMD_VOLUMESLIDE && (e2 == CMD_VIBRATO || e2 == CMD_TONEPORTAMENTO || e2 == CMD_TONEPORTAVOL) && p2 == 0) {
            e1 = (e2 == CMD_VIBRATO) ? CMD_VIBRATOVOL : CMD_TONEPORTAVOL;
            e2 = CMD_NONE;
        } else if (e2 == CMD_VOLUMESLIDE && (e1 == CMD_VIBRATO || e1 == CMD_TONEPORTAMENTO || e1 == CMD_TONEPORTAVOL) && p1 == 0) {
            e1 = (e1 == CMD_VIBRATO) ? CMD_VIBRATOVOL : CMD_TONEPORTAVOL;
            p1 = p2;
            e2 = CMD_NONE;
        }

        if (e1 == CMD_NONE || (e1 == e2 && e1 != CMD_S3MCMDEX)) {
            pe.setEffect(e2);
            pe.setEffectOp(p2);
            return;
        } else if (e2 == CMD_NONE) {
            pe.setEffect(e1);
            pe.setEffectOp(p1);
            return;
        } else if (vol == 0) {
            for (int n = 0; n < 4; n++) {
                int[] volCmd = convertToVolCommand(e1, p1, n > 1);
                if (e1 == CMD_NONE || volCmd[0] != VOLCMD_NONE) {
                    pe.setVolumeEffect(volCmd[0]);
                    pe.setVolumeEffectOp(volCmd[1]);
                    pe.setEffect(e2);
                    pe.setEffectOp(p2);
                    return;
                }
                int te = e1; e1 = e2; e2 = te;
                int tp = p1; p1 = p2; p2 = tp;
            }
            if (getEffectWeight(e1) > getEffectWeight(e2)) {
                pe.setEffect(e1);
                pe.setEffectOp(p1);
            } else {
                pe.setEffect(e2);
                pe.setEffectOp(p2);
            }
        } else {
            if (getEffectWeight(e1) > getEffectWeight(e2)) {
                pe.setEffect(e1);
                pe.setEffectOp(p1);
            } else {
                pe.setEffect(e2);
                pe.setEffectOp(p2);
            }
        }
    }

    private static final class MDLEnvelopeData {
        final int[] x = new int[15];
        final int[] y = new int[15];
        int flags;
        int loop;

        Envelope toEnvelope(EnvelopeType type, boolean enabled, boolean scalePitch) {
            Envelope env = new Envelope(type);
            int count = 0;
            int tick = -x[0];
            int[] pos = new int[15];
            int[] val = new int[15];
            for (int n = 0; n < 15; n++) {
                if (x[n] == 0) break;
                tick += x[n];
                pos[count] = Math.max(0, tick);
                int v = Math.min(y[n], 64);
                if (scalePitch) {
                    v = (v * 6) / 16;
                }
                val[count] = v;
                count++;
            }
            if (count == 0) {
                env.setITType(0);
                return env;
            }
            int[] finalPos = new int[count];
            int[] finalVal = new int[count];
            System.arraycopy(pos, 0, finalPos, 0, count);
            System.arraycopy(val, 0, finalVal, 0, count);
            env.setNumberOfPoints(count);
            env.positions = finalPos;
            env.value = finalVal;
            env.loopStartPoint = loop & 0x0F;
            env.loopEndPoint = (loop >> 4) & 0x0F;
            env.sustainStartPoint = flags & 0x0F;
            env.sustainEndPoint = flags & 0x0F;

            int itFlags = 0;
            if (enabled) itFlags |= 0x01;
            if ((flags & 0x20) != 0) itFlags |= 0x02; // loop
            if ((flags & 0x10) != 0) itFlags |= 0x04; // sustain

            // Fade-out is only supposed to happen on key-off, not at end of volume envelope
            if (type == EnvelopeType.volume && enabled && (itFlags & 0x02) == 0) {
                env.loopStartPoint = count - 1;
                env.loopEndPoint = count - 1;
                itFlags |= 0x02;
            }
            env.setITType(itFlags);
            env.sanitize(64);
            return env;
        }
    }

    private static MDLEnvelopeData[] readEnvelopes(byte[] chunk) {
        MDLEnvelopeData[] envs = new MDLEnvelopeData[64];
        if (chunk == null || chunk.length < 1) return envs;
        int pos = 0;
        int numEnvs = chunk[pos++] & 0xFF;
        while (numEnvs-- > 0 && pos + 33 <= chunk.length) {
            int envNum = chunk[pos++] & 0xFF;
            MDLEnvelopeData d = new MDLEnvelopeData();
            for (int n = 0; n < 15; n++) {
                d.x[n] = chunk[pos++] & 0xFF;
                d.y[n] = chunk[pos++] & 0xFF;
            }
            d.flags = chunk[pos++] & 0xFF;
            d.loop = chunk[pos++] & 0xFF;
            if (envNum < 64) {
                envs[envNum] = d;
            }
        }
        return envs;
    }

    /**
     * LSB-first bit reader for Huffman MDL compressed samples (ported from OpenMPT SampleIO.cpp).
     */
    private static final class MDLBitReader {
        private final byte[] data;
        private int pos;
        private final int end;
        private int bitBuf;
        private int bitCount;

        MDLBitReader(byte[] data, int off, int len) {
            this.data = data;
            this.pos = off;
            this.end = Math.min(data.length, off + len);
        }

        int readBits(int n) {
            while (bitCount < n) {
                if (pos >= end) {
                    return -1;
                }
                bitBuf |= (data[pos++] & 0xFF) << bitCount;
                bitCount += 8;
            }
            int val = bitBuf & ((1 << n) - 1);
            bitBuf >>>= n;
            bitCount -= n;
            return val;
        }
    }

    private int readMDLSampleData(Sample sample, byte[] saChunk, int saPos, boolean is16Bit, boolean isCompressed) {
        if (saChunk == null || sample.sampleLength <= 0 || saPos >= saChunk.length) {
            return saPos;
        }
        sample.allocSampleData();
        if (isCompressed) {
            if (saPos + 4 > saChunk.length) {
                return saPos;
            }
            int packedSize = (int) readU32LE(saChunk, saPos);
            saPos += 4;
            if (packedSize < 4 || saPos >= saChunk.length) {
                return Math.min(saChunk.length, saPos + Math.max(0, packedSize));
            }
            MDLBitReader bits = new MDLBitReader(saChunk, saPos, packedSize);
            int dlt = 0;
            int lowbyte = 0;
            for (int j = 0; j < sample.sampleLength; j++) {
                if (is16Bit) {
                    lowbyte = bits.readBits(8);
                    if (lowbyte < 0) break;
                }
                int signBit = bits.readBits(1);
                if (signBit < 0) break;
                int modeBit = bits.readBits(1);
                if (modeBit < 0) break;
                int hibyte;
                if (modeBit != 0) {
                    hibyte = bits.readBits(3);
                    if (hibyte < 0) break;
                } else {
                    hibyte = 8;
                    int b;
                    while ((b = bits.readBits(1)) == 0) {
                        hibyte += 0x10;
                    }
                    if (b < 0) break;
                    int lo4 = bits.readBits(4);
                    if (lo4 < 0) break;
                    hibyte = (hibyte + lo4) & 0xFF;
                }
                if (signBit != 0) {
                    hibyte = (~hibyte) & 0xFF;
                }
                dlt = (dlt + hibyte) & 0xFF;
                if (!is16Bit) {
                    sample.sampleL[j] = ModConstants.promoteSigned8BitToSigned32Bit((byte) dlt);
                } else {
                    short s16 = (short) ((lowbyte & 0xFF) | (dlt << 8));
                    sample.sampleL[j] = ModConstants.promoteSigned16BitToSigned32Bit(s16);
                }
            }
            sample.fixSampleLoops(getModType());
            return Math.min(saChunk.length, saPos + packedSize);
        } else {
            if (is16Bit) {
                for (int j = 0; j < sample.sampleLength && saPos + 2 <= saChunk.length; j++) {
                    short s16 = (short) ((saChunk[saPos] & 0xFF) | ((saChunk[saPos + 1] & 0xFF) << 8));
                    saPos += 2;
                    sample.sampleL[j] = ModConstants.promoteSigned16BitToSigned32Bit(s16);
                }
            } else {
                for (int j = 0; j < sample.sampleLength && saPos < saChunk.length; j++) {
                    sample.sampleL[j] = ModConstants.promoteSigned8BitToSigned32Bit(saChunk[saPos++]);
                }
            }
            sample.fixSampleLoops(getModType());
            return saPos;
        }
    }

    private static int getMDLPatternChannelCount(byte[] paChunk, int numChannels, int fileVersion) {
        if (paChunk == null || paChunk.length < 1) return numChannels;
        int pos = 0;
        int numPats = paChunk[pos++] & 0xFF;
        for (int pat = 0; pat < numPats && numChannels < 32; pat++) {
            int readChans = 32;
            if (fileVersion >= 0x10) {
                if (pos + 18 > paChunk.length) break;
                readChans = paChunk[pos] & 0xFF;
                pos += 18;
            }
            for (int chn = 0; chn < readChans && pos + 2 <= paChunk.length; chn++) {
                int trk = readU16LE(paChunk, pos);
                pos += 2;
                if (trk > 0 && chn >= numChannels && chn < 32) {
                    numChannels = chn + 1;
                }
            }
        }
        return numChannels;
    }

    private static void copyElement(PatternElement src, PatternElement dst) {
        dst.setNoteIndex(src.getNoteIndex());
        dst.setPeriod(src.getPeriod());
        dst.setInstrument(src.getInstrument());
        dst.setVolumeEffect(src.getVolumeEffect());
        dst.setVolumeEffectOp(src.getVolumeEffectOp());
        dst.setEffect(src.getEffect());
        dst.setEffectOp(src.getEffectOp());
    }

    @Override
    protected void loadModFileInternal(RandomAccessInputStream inputStream) throws IOException {
        if (inputStream.getLength() < 5) {
            throw new IOException("Truncated DigiTrakker MDL");
        }
        String id = inputStream.readString(4);
        int fileVersion = inputStream.read();
        if (!"DMDL".equals(id) || fileVersion >= 0x20) {
            throw new IOException("Unsupported DigiTrakker MDL");
        }

        // Read all RIFF-style chunks (2-byte ID + 4-byte LE length)
        Map<Integer, byte[]> chunks = new HashMap<>();
        while (inputStream.getFilePointer() + 6 <= inputStream.getLength()) {
            int chunkId = inputStream.readIntelUnsignedWord();
            long chunkLen = Integer.toUnsignedLong(inputStream.readIntelDWord());
            long avail = inputStream.getLength() - inputStream.getFilePointer();
            int toRead = (int) Math.min(chunkLen, avail);
            byte[] data = new byte[toRead];
            if (toRead > 0) {
                inputStream.read(data, 0, toRead);
            }
            chunks.putIfAbsent(chunkId, data);
        }

        byte[] infoChunk = chunks.get(ID_INFO);
        if (infoChunk == null || infoChunk.length < 91) {
            throw new IOException("Missing IN chunk in DigiTrakker MDL");
        }

        // Parse MDLInfoBlock (91 bytes)
        String title = trimSpacePadded(infoChunk, 0, 32);
        String composer = trimSpacePadded(infoChunk, 32, 20);
        int numOrders = readU16LE(infoChunk, 52);
        int restartPos = readU16LE(infoChunk, 54);
        int globalVol = infoChunk[56] & 0xFF;
        int speed = infoChunk[57] & 0xFF;
        int tempo = infoChunk[58] & 0xFF;

        int infoChannels = 0;
        for (int c = 0; c < 32; c++) {
            if ((infoChunk[59 + c] & 0x80) == 0) {
                infoChannels = c + 1;
            }
        }
        int numChannels = Math.max(1, getMDLPatternChannelCount(chunks.get(ID_PATS), infoChannels, fileVersion));

        // Initialize globals (converted internally to IT format)
        setModType(ModConstants.MODTYPE_IT);
        setModID("MDL");
        version = fileVersion;
        String verStr = (fileVersion == 0x11) ? "3" : (fileVersion == 0x10) ? "2.3" : (fileVersion == 0x00) ? "2.0 - 2.2b" : "";
        setTrackerName(verStr.isEmpty() ? "Digitrakker" : ("Digitrakker " + verStr));
        setSongName(title);
        if (!composer.isEmpty()) {
            this.author = composer;
        }
        setNChannels(numChannels);
        setBaseVolume(Math.min((globalVol + 1) / 2, ModConstants.MAXGLOBALVOLUME));
        setTempo(Math.max(1, Math.min(255, speed)));
        setBPMSpeed(Math.max(4, Math.min(255, tempo)));
        setSongRestart(restartPos);
        int preAmp = ModConstants.MAX_MIXING_PREAMP / numChannels;
        setMixingPreAmp((preAmp < ModConstants.MIN_MIXING_PREAMP) ? ModConstants.MIN_MIXING_PREAMP : Math.min(preAmp, 0x80));
        songFlags = ModConstants.SONG_ISSTEREO | ModConstants.SONG_ITCOMPATMODE;
        if (chunks.containsKey(ID_INSTRS)) {
            songFlags |= ModConstants.SONG_USEINSTRUMENTS;
        }

        // Orders & channel names from remainder of IN chunk
        int inPos = 91;
        int actualOrders = Math.min(numOrders, Math.max(0, infoChunk.length - inPos));
        allocArrangement(Math.max(1, actualOrders));
        setSongLength(actualOrders);
        int[] arrangement = getArrangement();
        for (int i = 0; i < actualOrders; i++) {
            arrangement[i] = infoChunk[inPos++] & 0xFF;
        }

        usePanningValues = true;
        panningValue = new int[numChannels];
        String[] channelNames = new String[numChannels];
        for (int c = 0; c < numChannels; c++) {
            int setup = infoChunk[59 + c] & 0xFF;
            int pan = (setup & 0x7F) * 2;
            if (pan == 254) pan = 256;
            if ((setup & 0x80) != 0) pan |= ModConstants.CHANNEL_IS_MUTED;
            panningValue[c] = pan;
            if (inPos + 8 <= infoChunk.length) {
                channelNames[c] = trimSpacePadded(infoChunk, inPos, 8);
                inPos += 8;
            }
        }

        // Song message (ME chunk, CR line endings)
        byte[] msgChunk = chunks.get(ID_MESSAGE);
        if (msgChunk != null && msgChunk.length > 0) {
            songMessage = new String(msgChunk, StandardCharsets.ISO_8859_1).replace('\r', '\n');
        } else {
            songMessage = null;
        }

        // Samples (IS + SA chunks)
        Sample[] samples = new Sample[MAX_SAMPLES];
        int maxSampleIndex = 0;
        byte[] isChunk = chunks.get(ID_SAMPLEINFO);
        byte[] saChunk = chunks.get(ID_SAMPLEDATA);
        if (isChunk != null && isChunk.length >= 1) {
            int isPos = 0;
            int saPos = 0;
            int numSamples = isChunk[isPos++] & 0xFF;
            int entrySize = (fileVersion < 0x10) ? (32 + 8 + 2 + 12 + 2) : (32 + 8 + 4 + 12 + 2);
            for (int i = 0; i < numSamples && isPos + 1 + entrySize <= isChunk.length; i++) {
                int sampleIndex = isChunk[isPos++] & 0xFF;
                if (sampleIndex == 0 || sampleIndex >= MAX_SAMPLES) {
                    break;
                }
                if (sampleIndex > maxSampleIndex) {
                    maxSampleIndex = sampleIndex;
                }

                Sample sample = new Sample();
                sample.name = trimSpacePadded(isChunk, isPos, 32); isPos += 32;
                sample.dosFileName = trimSpacePadded(isChunk, isPos, 8); isPos += 8;

                long c4speed;
                if (fileVersion < 0x10) {
                    c4speed = readU16LE(isChunk, isPos); isPos += 2;
                } else {
                    c4speed = readU32LE(isChunk, isPos); isPos += 4;
                }
                long length = readU32LE(isChunk, isPos); isPos += 4;
                long loopStart = readU32LE(isChunk, isPos); isPos += 4;
                long loopLen = readU32LE(isChunk, isPos); isPos += 4;
                int vol = isChunk[isPos++] & 0xFF;
                int flags = isChunk[isPos++] & 0xFF;

                sample.baseFrequency = (c4speed == 0) ? ModConstants.BASEFREQUENCY : (int) Math.max(c4speed * 2, 256);
                sample.volume = (fileVersion < 0x10) ? Math.min((vol + 2) >> 2, ModConstants.MAXSAMPLEVOLUME) : ModConstants.MAXSAMPLEVOLUME;
                sample.globalVolume = ModConstants.MAXSAMPLEVOLUME;
                sample.isStereo = false;
                sample.fineTune = 0;
                sample.transpose = 0;
                sample.setPanning = false;
                sample.defaultPanning = ModConstants.PANNING_CENTER;
                sample.ITPingPongCorrection = 1;
                sample.sustainLoopStart = 0;
                sample.sustainLoopStop = 0;
                sample.sustainLoopLength = 0;

                boolean is16Bit = (flags & 0x01) != 0;
                boolean isPingPong = (flags & 0x02) != 0;
                boolean isCompressed = (flags & 0x0C) != 0;

                sample.sampleType = ModConstants.SM_PCMS | (is16Bit ? ModConstants.SM_16BIT : 0);
                sample.byteLength = (int) length;
                sample.sampleLength = is16Bit ? (int) (length / 2) : (int) length;
                sample.loopStart = is16Bit ? (int) (loopStart / 2) : (int) loopStart;
                long loopEnd = (loopLen != 0) ? (loopStart + loopLen) : 0;
                sample.loopStop = is16Bit ? (int) (loopEnd / 2) : (int) loopEnd;
                sample.loopLength = Math.max(0, sample.loopStop - sample.loopStart);
                sample.loopType = 0;
                if (loopLen != 0) {
                    sample.loopType |= ModConstants.LOOP_ON;
                    if (isPingPong) sample.loopType |= ModConstants.LOOP_IS_PINGPONG;
                }

                // 16-bit cue points for VOLCMD_OFFSET
                int[] cues = new int[Sample.MAX_CUES];
                for (int c = 0; c < cues.length; c++) {
                    cues[c] = Math.min((c + 1) << 16, sample.sampleLength);
                }
                sample.setCues(cues);

                saPos = readMDLSampleData(sample, saChunk, saPos, is16Bit, isCompressed);
                samples[sampleIndex - 1] = sample;
            }
        }

        // Instruments (II + VE/PE/FE chunks)
        Instrument[] instruments = new Instrument[MAX_INSTRUMENTS];
        int maxInstrumentIndex = 0;
        byte[] iiChunk = chunks.get(ID_INSTRS);
        if (iiChunk != null && iiChunk.length >= 1) {
            MDLEnvelopeData[] volEnvs = readEnvelopes(chunks.get(ID_VOLENVS));
            MDLEnvelopeData[] panEnvs = readEnvelopes(chunks.get(ID_PANENVS));
            MDLEnvelopeData[] pitchEnvs = readEnvelopes(chunks.get(ID_FREQENVS));

            int pos = 0;
            int numInstruments = iiChunk[pos++] & 0xFF;
            for (int i = 0; i < numInstruments && pos + 2 <= iiChunk.length; i++) {
                int insIdx = iiChunk[pos++] & 0xFF;
                int numSmp = iiChunk[pos++] & 0xFF;
                int needed = 32 + numSmp * 14;
                if (insIdx == 0 || insIdx >= MAX_INSTRUMENTS || pos + needed > iiChunk.length) {
                    pos = Math.min(iiChunk.length, pos + needed);
                    continue;
                }
                if (insIdx > maxInstrumentIndex) {
                    maxInstrumentIndex = insIdx;
                }

                Instrument instr = new Instrument();
                instr.name = trimSpacePadded(iiChunk, pos, 32);
                pos += 32;
                instr.sampleIndex = new int[120];
                instr.noteIndex = new int[120];
                for (int n = 0; n < 120; n++) instr.noteIndex[n] = n;
                instr.NNA = ModConstants.NNA_CUT;
                instr.duplicateNoteCheck = ModConstants.DCT_NONE;
                instr.duplicateNoteAction = ModConstants.DNA_CUT;
                instr.globalVolume = 128;

                int firstNote = 0;
                for (int s = 0; s < numSmp; s++) {
                    int smpNum = iiChunk[pos++] & 0xFF;
                    int lastNote = iiChunk[pos++] & 0xFF;
                    int vol = iiChunk[pos++] & 0xFF;
                    int volEnvFlags = iiChunk[pos++] & 0xFF;
                    int pan = iiChunk[pos++] & 0xFF;
                    int panEnvFlags = iiChunk[pos++] & 0xFF;
                    int fadeout = readU16LE(iiChunk, pos); pos += 2;
                    int vibSpeed = iiChunk[pos++] & 0xFF;
                    int vibDepth = iiChunk[pos++] & 0xFF;
                    int vibSweep = iiChunk[pos++] & 0xFF;
                    int vibType = iiChunk[pos++] & 0xFF;
                    pos++; // reserved
                    int freqEnvFlags = iiChunk[pos++] & 0xFF;

                    if (smpNum == 0 || smpNum > maxSampleIndex) {
                        continue;
                    }
                    int clampedLast = Math.min(lastNote, 119);
                    for (int n = firstNote; n <= clampedLast; n++) {
                        instr.sampleIndex[n] = smpNum; // 1-based
                    }
                    firstNote = clampedLast + 1;

                    int vEnvIdx = volEnvFlags & 0x3F;
                    if (volEnvs[vEnvIdx] != null) {
                        instr.volumeEnvelope = volEnvs[vEnvIdx].toEnvelope(EnvelopeType.volume, (volEnvFlags & 0x80) != 0, false);
                    }
                    int pEnvIdx = panEnvFlags & 0x3F;
                    if (panEnvs[pEnvIdx] != null) {
                        instr.panningEnvelope = panEnvs[pEnvIdx].toEnvelope(EnvelopeType.panning, (panEnvFlags & 0x80) != 0, false);
                    }
                    int fEnvIdx = freqEnvFlags & 0x3F;
                    if (pitchEnvs[fEnvIdx] != null) {
                        instr.pitchEnvelope = pitchEnvs[fEnvIdx].toEnvelope(EnvelopeType.pitch, (freqEnvFlags & 0x80) != 0, true);
                    }
                    instr.volumeFadeOut = (fadeout + 1) / 2;

                    Sample smp = samples[smpNum - 1];
                    if (smp != null) {
                        if ((volEnvFlags & 0x40) != 0) {
                            smp.volume = Math.min((vol + 2) >> 2, ModConstants.MAXSAMPLEVOLUME);
                        }
                        smp.defaultPanning = Math.min(pan * 2, 254);
                        if ((panEnvFlags & 0x40) != 0) {
                            smp.setPanning = true;
                        }
                        smp.vibratoType = MDL_VIBRATO_TYPE[vibType & 3];
                        smp.vibratoDepth = (vibDepth + 3) / 4;
                        smp.vibratoRate = vibSpeed;
                        smp.vibratoSweep = (vibSweep != 0) ? Math.min(255, (smp.vibratoDepth * 256 + vibSweep / 2) / vibSweep) : 255;
                    }
                }
                instruments[insIdx - 1] = instr;
            }
        }

        setNInstruments(maxInstrumentIndex);
        setNSamples(maxSampleIndex);
        InstrumentsContainer instrumentContainer = new InstrumentsContainer(this, maxInstrumentIndex, maxSampleIndex);
        for (int i = 0; i < maxInstrumentIndex; i++) {
            instrumentContainer.setInstrument(i, instruments[i]);
        }
        for (int i = 0; i < maxSampleIndex; i++) {
            instrumentContainer.setSample(i, samples[i]);
        }
        setInstrumentContainer(instrumentContainer);

        // Read tracks (TR chunk)
        byte[][] tracks = null;
        byte[] trChunk = chunks.get(ID_TRACKS);
        if (trChunk != null && trChunk.length >= 2) {
            int pos = 0;
            int numTracks = readU16LE(trChunk, pos); pos += 2;
            tracks = new byte[numTracks + 1][];
            for (int t = 1; t <= numTracks && pos + 2 <= trChunk.length; t++) {
                int trkLen = readU16LE(trChunk, pos); pos += 2;
                int avail = Math.min(trkLen, trChunk.length - pos);
                byte[] trkData = new byte[avail];
                System.arraycopy(trChunk, pos, trkData, 0, avail);
                tracks[t] = trkData;
                pos += avail;
            }
        }

        // Read patterns (PA chunk)
        byte[] paChunk = chunks.get(ID_PATS);
        int numPats = (paChunk != null && paChunk.length >= 1) ? (paChunk[0] & 0xFF) : 0;
        setNPattern(numPats);
        PatternContainer patternContainer = new PatternContainer(this, numPats);
        setPatternContainer(patternContainer);

        if (paChunk != null && numPats > 0) {
            int pos = 1;
            for (int pat = 0; pat < numPats; pat++) {
                int patChans = 32;
                int numRows = 64;
                String patName = "";
                if (fileVersion >= 0x10) {
                    if (pos + 18 > paChunk.length) break;
                    patChans = paChunk[pos] & 0xFF;
                    numRows = (paChunk[pos + 1] & 0xFF) + 1;
                    patName = trimSpacePadded(paChunk, pos + 2, 16);
                    pos += 18;
                }

                patternContainer.createPattern(pat, numRows, numChannels);
                for (int r = 0; r < numRows; r++) {
                    for (int c = 0; c < numChannels; c++) {
                        patternContainer.createPatternElement(pat, r, c);
                    }
                }
                Pattern pattern = patternContainer.getPattern(pat);
                if (!patName.isEmpty()) {
                    pattern.setPatternName(patName);
                }

                for (int chn = 0; chn < patChans && pos + 2 <= paChunk.length; chn++) {
                    int trkNum = readU16LE(paChunk, pos); pos += 2;
                    if (trkNum == 0 || tracks == null || trkNum >= tracks.length || tracks[trkNum] == null || chn >= numChannels) {
                        continue;
                    }
                    byte[] trk = tracks[trkNum];
                    int tPos = 0;
                    int row = 0;
                    while (row < numRows && tPos < trk.length) {
                        int b = trk[tPos++] & 0xFF;
                        int x = b >> 2;
                        int y = b & 3;
                        switch (y) {
                            case 0:
                                row += x + 1;
                                break;
                            case 1:
                                if (row > 0) {
                                    PatternElement orig = pattern.getPatternElement(row - 1, chn);
                                    int count = x + 1;
                                    while (row < numRows && count-- > 0) {
                                        copyElement(orig, pattern.getPatternElement(row, chn));
                                        row++;
                                    }
                                }
                                break;
                            case 2:
                                if (row > x) {
                                    copyElement(pattern.getPatternElement(x, chn), pattern.getPatternElement(row, chn));
                                }
                                row++;
                                break;
                            case 3: {
                                PatternElement pe = pattern.getPatternElement(row, chn);
                                if ((x & MDLNOTE_NOTE) != 0 && tPos < trk.length) {
                                    int note = trk[tPos++] & 0xFF;
                                    if (note > 120) {
                                        pe.setNoteIndex(ModConstants.KEY_OFF);
                                        pe.setPeriod(ModConstants.KEY_OFF);
                                    } else if (note > 0) {
                                        pe.setNoteIndex(note);
                                        int periodIdx = note - 1;
                                        pe.setPeriod((periodIdx < ModConstants.noteValues.length) ? ModConstants.noteValues[periodIdx] : 1);
                                    }
                                }
                                if ((x & MDLNOTE_SAMPLE) != 0 && tPos < trk.length) {
                                    pe.setInstrument(trk[tPos++] & 0xFF);
                                }
                                int vol = ((x & MDLNOTE_VOLUME) != 0 && tPos < trk.length) ? (trk[tPos++] & 0xFF) : 0;
                                int e1 = 0, e2 = 0, p1 = 0, p2 = 0;
                                if ((x & MDLNOTE_EFFECTS) != 0 && tPos < trk.length) {
                                    int ef = trk[tPos++] & 0xFF;
                                    e1 = ef & 0x0F;
                                    e2 = ef >> 4;
                                }
                                if ((x & MDLNOTE_PARAM1) != 0 && tPos < trk.length) {
                                    p1 = trk[tPos++] & 0xFF;
                                }
                                if ((x & MDLNOTE_PARAM2) != 0 && tPos < trk.length) {
                                    p2 = trk[tPos++] & 0xFF;
                                }
                                importMDLCommands(pe, vol, e1, e2, p1, p2);
                                row++;
                                break;
                            }
                        }
                    }
                }
            }
        }

        // Pattern names (PN chunk)
        byte[] pnChunk = chunks.get(ID_PATNAMES);
        if (pnChunk != null && numPats > 0) {
            for (int i = 0; i < numPats && (i + 1) * 16 <= pnChunk.length; i++) {
                String name = trimSpacePadded(pnChunk, i * 16, 16);
                if (!name.isEmpty()) {
                    patternContainer.getPattern(i).setPatternName(name);
                }
            }
        }

        if (numPats > 0) {
            patternContainer.setChannelNames(channelNames);
        }

        removeEndOfArrangement();
    }
}
