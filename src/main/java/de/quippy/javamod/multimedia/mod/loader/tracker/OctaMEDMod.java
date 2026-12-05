/*
 * @(#) OctaMEDMod.java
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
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
import de.quippy.javamod.multimedia.mod.loader.pattern.PatternRow;
import de.quippy.javamod.multimedia.mod.midi.MidiMacros;
import de.quippy.javamod.multimedia.mod.mixer.BasicModMixer;
import de.quippy.javamod.multimedia.mod.mixer.ProTrackerMixer;


/**
 * OctaMED / MED Soundstudio (MMD0 / MMD1 / MMD2 / MMD3) module loader,
 * ported from OpenMPT's Load_med.cpp.
 * <p>
 * MED modules are converted internally to XM format.
 */
public class OctaMEDMod extends ProTrackerMod {

    private static final String[] MODFILEEXTENSION = {
            "med", "mmd0", "mmd1", "mmd2", "mmd3"
    };

    private static final int MMD0_HEADER_SIZE = 52;
    private static final int MMD0_SAMPLE_SIZE = 8;
    private static final int MMD_SONG_SIZE = 284;
    private static final int MMD0_EXP_SIZE = 80;
    private static final int MMD_INSTR_HEADER_SIZE = 6;
    private static final int MMD_SYNTH_INSTR_SIZE = 272;
    private static final int MAX_CHANNELS = 64;

    // MMDSong flags
    private static final int FLAG_VOLHEX = 0x10;
    private static final int FLAG_STSLIDE = 0x20;
    private static final int FLAG_8CHANNEL = 0x40;

    // MMDSong flags2
    private static final int FLAG2_BMASK = 0x1F;
    private static final int FLAG2_BPM = 0x20;
    private static final int FLAG2_MIX = 0x80;

    // MMD2Song flags3
    private static final int FLAG3_FREEPAN = 0x02;

    // MMDInstrHeader types
    private static final int INSTR_HYBRID = -2;
    private static final int INSTR_SYNTHETIC = -1;
    private static final int INSTR_SAMPLE = 0;
    private static final int INSTR_EXTSAMPLE = 7;
    private static final int INSTR_TYPEMASK = 0x0F;
    private static final int INSTR_S_16 = 0x10;
    private static final int INSTR_STEREO = 0x20;
    private static final int INSTR_DELTA = 0x40;

    // MMDInstrExt flags
    private static final int SSFLG_LOOP = 0x01;
    private static final int SSFLG_DISABLED = 0x04;
    private static final int SSFLG_PINGPONG = 0x08;

    // MMDTag constants
    private static final int MMDTAG_END = 0x00000000;
    private static final int MMDTAG_MASK = 0x1FFFFFFF;
    private static final int MMDTAG_TRK_NAME = 1;
    private static final int MMDTAG_TRK_NAMELEN = 2;

    // MMDPlaySeqCommand commands
    private static final int PLAYSEQ_STOP = 1;
    private static final int PLAYSEQ_JUMP = 2;

    // XM effect command codes used in JavaMod's PatternElementXM / ProTrackerMixer
    private static final int CMD_NONE = 0x00;
    private static final int CMD_ARPEGGIO = 0x00;
    private static final int CMD_PORTAMENTOUP = 0x01;
    private static final int CMD_PORTAMENTODOWN = 0x02;
    private static final int CMD_TONEPORTAMENTO = 0x03;
    private static final int CMD_VIBRATO = 0x04;
    private static final int CMD_TONEPORTAVOL = 0x05;
    private static final int CMD_VIBRATOVOL = 0x06;
    private static final int CMD_TREMOLO = 0x07;
    private static final int CMD_PANNING8 = 0x08;
    private static final int CMD_OFFSET = 0x09;
    private static final int CMD_VOLUMESLIDE = 0x0A;
    private static final int CMD_POSITIONJUMP = 0x0B;
    private static final int CMD_VOLUME = 0x0C;
    private static final int CMD_PATTERNBREAK = 0x0D;
    private static final int CMD_MODCMDEX = 0x0E;
    private static final int CMD_SPEED_TEMPO = 0x0F;
    private static final int CMD_XFINEPORTAUPDOWN = 0x21;
    private static final int CMD_XPARAM = 0x26;

    // XM volume column codes
    private static final int VOLCMD_NONE = 0x00;
    private static final int VOLCMD_VOLUME = 0x01;
    private static final int VOLCMD_VOLSLIDEDOWN = 0x02;
    private static final int VOLCMD_VOLSLIDEUP = 0x03;
    private static final int VOLCMD_FINEVOLDOWN = 0x04;
    private static final int VOLCMD_FINEVOLUP = 0x05;
    private static final int VOLCMD_VIBRATODEPTH = 0x07;
    private static final int VOLCMD_PANNING = 0x08;
    private static final int VOLCMD_TONEPORTAMENTO = 0x0B;

    private static final int[] TEMPOS_8CH = {
            179, 164, 152, 141, 131, 123, 116, 110, 104, 99
    };

    private static final int[] SAMPLES_PER_TYPE = {
            1, 5, 3, 2, 4, 6, 7
    };

    private static final int[][] OCT_SAMPLE_MAP = {
            {1, 1, 0, 0, 0, 0, 0, 0},  // 2
            {2, 2, 1, 1, 0, 0, 0, 0},  // 3
            {3, 3, 2, 2, 1, 0, 0, 0},  // 4
            {4, 3, 2, 1, 1, 0, 0, 0},  // 5
            {5, 4, 3, 2, 1, 0, 0, 0},  // 6
            {6, 5, 4, 3, 2, 1, 0, 0},  // 7
    };

    private static final int[][] OCT_TRANSPOSE_MAP = {
            { 0, 0, -12, -12, -24, -36, -48, -60},  // 2
            { 0, 0, -12, -12, -24, -36, -48, -60},  // 3
            { 0, 0, -12, -12, -24, -36, -48, -60},  // 4
            {12, 0, -12, -24, -24, -36, -48, -60},  // 5
            {12, 0, -12, -24, -36, -48, -48, -60},  // 6
            {12, 0, -12, -24, -36, -48, -60, -72},  // 7
    };

    private String songMessage;
    private boolean amigaHardware;

    @Override
    public String[] getFileExtensionList() {
        return MODFILEEXTENSION;
    }

    @Override
    public BasicModMixer getModMixer(int sampleRate, int doISP, int doAmigaEmulation, int doNoLoops, int maxNNAChannels) {
        return new ProTrackerMixer(this, sampleRate, doISP, doAmigaEmulation, doNoLoops, maxNNAChannels);
    }

    @Override
    public int getPanningSeparation() {
        return 128;
    }

    @Override
    public int getPanningValue(int channel) {
        return (panningValue != null && channel < panningValue.length) ? panningValue[channel] : ModConstants.PANNING_CENTER;
    }

    @Override
    public int getChannelVolume(int channel) {
        return (channelVolume != null && channel < channelVolume.length) ? channelVolume[channel] : 64;
    }

    @Override
    public int getFrequencyTable() {
        return ModConstants.XM_AMIGA_TABLE;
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
        return amigaHardware;
    }

    private static long readU32BE(byte[] buf, int off) {
        return ((long) (buf[off] & 0xFF) << 24)
                | ((long) (buf[off + 1] & 0xFF) << 16)
                | ((long) (buf[off + 2] & 0xFF) << 8)
                | (buf[off + 3] & 0xFF);
    }

    private static int readU16BE(byte[] buf, int off) {
        return ((buf[off] & 0xFF) << 8) | (buf[off + 1] & 0xFF);
    }

    private static boolean validateHeader(byte[] hdr) {
        if (hdr == null || hdr.length < MMD0_HEADER_SIZE) {
            return false;
        }
        if (hdr[0] != 'M' || hdr[1] != 'M' || hdr[2] != 'D') {
            return false;
        }
        int ver = hdr[3] & 0xFF;
        if (ver < '0' || ver > '3') {
            return false;
        }
        long songOffset = readU32BE(hdr, 8);
        long blockArrOffset = readU32BE(hdr, 16);
        long sampleArrOffset = readU32BE(hdr, 24);
        long expDataOffset = readU32BE(hdr, 32);

        long maxU32 = 0xFFFFFFFFL;
        if (songOffset < MMD0_HEADER_SIZE
                || songOffset > maxU32 - (63L * MMD0_SAMPLE_SIZE) - MMD_SONG_SIZE
                || blockArrOffset < MMD0_HEADER_SIZE
                || (sampleArrOffset > 0 && sampleArrOffset < MMD0_HEADER_SIZE)
                || expDataOffset > maxU32 - MMD0_EXP_SIZE) {
            return false;
        }
        return true;
    }

    private static long getHeaderMinimumFileSize(byte[] hdr) {
        long songOffset = readU32BE(hdr, 8);
        long blockArrOffset = readU32BE(hdr, 16);
        long sampleArrOffset = readU32BE(hdr, 24);
        long expDataOffset = readU32BE(hdr, 32);

        long minSize = songOffset + (63L * MMD0_SAMPLE_SIZE) + MMD_SONG_SIZE;
        minSize = Math.max(minSize, blockArrOffset);
        if (sampleArrOffset > 0) {
            minSize = Math.max(minSize, sampleArrOffset);
        }
        if (expDataOffset > 0) {
            minSize = Math.max(minSize, expDataOffset + MMD0_EXP_SIZE);
        }
        return minSize;
    }

    @Override
    public boolean checkLoadingPossible(ModfileInputStream inputStream) throws IOException {
        if (inputStream.getLength() < MMD0_HEADER_SIZE) {
            return false;
        }
        byte[] hdr = new byte[MMD0_HEADER_SIZE];
        int read = inputStream.read(hdr, 0, MMD0_HEADER_SIZE);
        inputStream.seek(0);
        if (read < MMD0_HEADER_SIZE || !validateHeader(hdr)) {
            return false;
        }
        return inputStream.getLength() >= getHeaderMinimumFileSize(hdr);
    }

    /**
     * 52 bytes (MMD0FileHeader)
     */
    @Override
    public boolean checkLoadingPossible(InputStream inputStream) throws IOException {
        DataInput di = new DataInputStream(inputStream);
        byte[] hdr = new byte[MMD0_HEADER_SIZE];
        di.readFully(hdr);
        return validateHeader(hdr);
    }

    private static String readNullTerminated(byte[] buf, int off, int len) {
        int end = off;
        int max = Math.min(buf.length, off + len);
        while (end < max && buf[end] != 0) {
            end++;
        }
        return new String(buf, off, end - off, StandardCharsets.ISO_8859_1);
    }

    private static String readNullTerminatedStream(RandomAccessInputStream in, int len) throws IOException {
        if (len <= 0) return "";
        int toRead = (int) Math.min(len, Math.max(0, in.getLength() - in.getFilePointer()));
        byte[] buf = new byte[toRead];
        int read = in.read(buf, 0, toRead);
        if (read <= 0) return "";
        return readNullTerminated(buf, 0, read);
    }

    private static double mmdTempoToBPM(int tempo, boolean is8Ch, boolean softwareMixing, boolean bpmMode, int rowsPerBeat) {
        if (bpmMode && !is8Ch) {
            if (tempo < 7) {
                return 111.5;
            }
            return (tempo * rowsPerBeat) / 4.0;
        }
        if (is8Ch && tempo > 0) {
            int idx = Math.min(tempo, 10) - 1;
            return TEMPOS_8CH[idx];
        } else if (!softwareMixing && tempo > 0 && tempo <= 10) {
            return (6.0 * 1773447.0 / 14500.0) / tempo;
        } else if (softwareMixing && tempo < 8) {
            return 157.86;
        }
        return tempo / 0.264;
    }

    private static final class PatternContext {
        final int transpose;
        final int numTracks;
        final int version;
        final int rowsPerBeat;
        final boolean is8Ch;
        final boolean softwareMixing;
        final boolean bpmMode;
        final boolean volHex;
        final boolean vol7bit;

        PatternContext(int transpose, int numTracks, int version, int rowsPerBeat,
                       boolean is8Ch, boolean softwareMixing, boolean bpmMode, boolean volHex, boolean vol7bit) {
            this.transpose = transpose;
            this.numTracks = numTracks;
            this.version = version;
            this.rowsPerBeat = rowsPerBeat;
            this.is8Ch = is8Ch;
            this.softwareMixing = softwareMixing;
            this.bpmMode = bpmMode;
            this.volHex = volHex;
            this.vol7bit = vol7bit;
        }
    }

    /**
     * Converts a single MED effect into an XM effect on {@code pe}.
     *
     * @return optional extra command int[2] { cmd, param } for the next row (CMD_XPARAM), or null
     */
    private static int[] convertMEDEffect(PatternElement pe, int command, int param, int param2, PatternContext ctx) {
        int nibbleLo = Math.min(param, 0x0F);
        switch (command) {
            case 0x00: // Arpeggio
                if (param != 0) {
                    pe.setEffect(CMD_ARPEGGIO);
                    pe.setEffectOp(param);
                }
                break;
            case 0x01: // Portamento Up
                if (param != 0) {
                    pe.setEffect(CMD_PORTAMENTOUP);
                    pe.setEffectOp(param);
                }
                break;
            case 0x02: // Portamento Down
                if (param != 0) {
                    pe.setEffect(CMD_PORTAMENTODOWN);
                    pe.setEffectOp(param);
                }
                break;
            case 0x03: // Tone Portamento
                pe.setEffect(CMD_TONEPORTAMENTO);
                pe.setEffectOp(param);
                break;
            case 0x04: // Vibrato (twice as deep as in ProTracker)
                pe.setEffect(CMD_VIBRATO);
                pe.setEffectOp((param & 0xF0) | Math.min((param & 0x0F) * 2, 0x0F));
                break;
            case 0x05: // Tone Porta + Volume Slide
                if (param != 0) {
                    pe.setEffect(CMD_TONEPORTAVOL);
                    pe.setEffectOp(param);
                } else {
                    pe.setEffect(CMD_TONEPORTAMENTO);
                    pe.setEffectOp(0);
                }
                break;
            case 0x06: // Vibrato + Volume Slide
                if (param != 0) {
                    pe.setEffect(CMD_VIBRATOVOL);
                    pe.setEffectOp(param);
                } else {
                    pe.setEffect(CMD_VIBRATO);
                    pe.setEffectOp(0);
                }
                break;
            case 0x07: // Tremolo
                pe.setEffect(CMD_TREMOLO);
                pe.setEffectOp(param);
                break;
            case 0x08: // Hold and decay (not directly mapped)
                break;
            case 0x09: // Set secondary speed (ticks per row)
                if (param > 0 && param <= 0x20) {
                    pe.setEffect(CMD_SPEED_TEMPO);
                    pe.setEffectOp(Math.min(param, 0x1F));
                }
                break;
            case 0x0B: // Position Jump
                pe.setEffect(CMD_POSITIONJUMP);
                pe.setEffectOp(param);
                break;
            case 0x0C: // Set Volume
                if (!ctx.volHex && param < 0x99) {
                    int vol = Math.min((param >> 4) * 10 + (param & 0x0F), 64);
                    pe.setEffect(CMD_VOLUME);
                    pe.setEffectOp(vol);
                } else if (ctx.volHex && !ctx.vol7bit) {
                    pe.setEffect(CMD_VOLUME);
                    pe.setEffectOp(Math.min(param & 0x7F, 64));
                } else if (ctx.volHex) {
                    pe.setEffect(CMD_VOLUME);
                    pe.setEffectOp(Math.min(((param & 0x7F) + 1) / 2, 64));
                }
                break;
            case 0x0D: // Volume Slide
                if (param != 0) {
                    pe.setEffect(CMD_VOLUMESLIDE);
                    pe.setEffectOp(param);
                }
                break;
            case 0x0E: // Synth jump / MIDI panning (unsupported in XM)
                break;
            case 0x0F: // Misc
                if (param == 0) {
                    pe.setEffect(CMD_PATTERNBREAK);
                    pe.setEffectOp(0);
                } else if (param <= 0xF0) {
                    pe.setEffect(CMD_SPEED_TEMPO);
                    if (param < 0x03) {
                        pe.setEffectOp(0x70);
                    } else {
                        int bpm = (int) Math.round(mmdTempoToBPM(param, ctx.is8Ch, ctx.softwareMixing, ctx.bpmMode, ctx.rowsPerBeat));
                        bpm = Math.max(32, bpm);
                        if (bpm <= 0xFF) {
                            pe.setEffectOp(bpm);
                        } else {
                            pe.setEffectOp((bpm >> 8) & 0xFF);
                            return new int[] {CMD_XPARAM, bpm & 0xFF};
                        }
                    }
                } else {
                    switch (param) {
                        case 0xF1: // Play note twice
                            pe.setEffect(CMD_MODCMDEX);
                            pe.setEffectOp(0x93);
                            break;
                        case 0xF2: // Delay note
                            pe.setEffect(CMD_MODCMDEX);
                            pe.setEffectOp(0xD3);
                            break;
                        case 0xF3: // Play note three times
                            pe.setEffect(CMD_MODCMDEX);
                            pe.setEffectOp(0x92);
                            break;
                        case 0xF8: // Turn filter off
                        case 0xF9: // Turn filter on
                            pe.setEffect(CMD_MODCMDEX);
                            pe.setEffectOp(0xF9 - param);
                            break;
                        case 0xFF: // Turn note off
                            if (pe.getNoteIndex() == ModConstants.NO_NOTE) {
                                pe.setEffect(CMD_MODCMDEX);
                                pe.setEffectOp(0xC0); // Note cut on tick 0
                            }
                            break;
                        default:
                            break;
                    }
                }
                break;
            case 0x11: // Fine slide pitch up
                pe.setEffect(CMD_MODCMDEX);
                pe.setEffectOp(0x10 | nibbleLo);
                break;
            case 0x12: // Fine slide pitch down
                pe.setEffect(CMD_MODCMDEX);
                pe.setEffectOp(0x20 | nibbleLo);
                break;
            case 0x14: // Vibrato (ProTracker compatible depth)
                pe.setEffect(CMD_VIBRATO);
                pe.setEffectOp(param);
                break;
            case 0x15: // Set finetune
                pe.setEffect(CMD_MODCMDEX);
                pe.setEffectOp(0x50 | (param & 0x0F));
                break;
            case 0x16: // Pattern loop
                pe.setEffect(CMD_MODCMDEX);
                pe.setEffectOp(0x60 | nibbleLo);
                break;
            case 0x18: // Stop note
                pe.setEffect(CMD_MODCMDEX);
                pe.setEffectOp(0xC0 | nibbleLo);
                break;
            case 0x19: // Sample offset
                pe.setEffect(CMD_OFFSET);
                pe.setEffectOp(param);
                break;
            case 0x1A: // Slide volume up once
                pe.setEffect(CMD_MODCMDEX);
                pe.setEffectOp(0xA0 | nibbleLo);
                break;
            case 0x1B: // Slide volume down once
                pe.setEffect(CMD_MODCMDEX);
                pe.setEffectOp(0xB0 | nibbleLo);
                break;
            case 0x1D: // Pattern break (hex -> BCD for XM 0x0D)
                pe.setEffect(CMD_PATTERNBREAK);
                int bcd = ((param / 10) << 4) | (param % 10);
                pe.setEffectOp(Math.min(bcd, 0x99));
                break;
            case 0x1E: // Repeat row
                pe.setEffect(CMD_MODCMDEX);
                pe.setEffectOp(0xE0 | Math.min(param, 0x0F));
                break;
            case 0x1F: // Note delay and retrigger
                if ((param & 0xF0) != 0) {
                    pe.setEffect(CMD_MODCMDEX);
                    pe.setEffectOp(0xD0 | (param >> 4));
                } else if ((param & 0x0F) != 0) {
                    pe.setEffect(CMD_MODCMDEX);
                    pe.setEffectOp(0x90 | param);
                }
                break;
            case 0x20: // Reverse sample
                if (param == 0 && param2 == 0 && pe.getNoteIndex() > 0) {
                    pe.setEffect(CMD_XFINEPORTAUPDOWN);
                    pe.setEffectOp(0x9F);
                }
                break;
            case 0x2E: // Set panning
                if (param <= 0x10 || param >= 0xF0) {
                    int pan = Math.min(255, Math.max(0, (((param ^ 0x80) - 0x70) * 8)));
                    pe.setEffect(CMD_PANNING8);
                    pe.setEffectOp(pan);
                }
                break;
            default:
                break;
        }
        return null;
    }

    /**
     * Tries to move an XM effect into the XM volume column when combining extra command pages.
     */
    private static boolean tryMoveToVolumeColumn(PatternElement pe, int cmd, int param) {
        if (pe.getVolumeEffect() != VOLCMD_NONE) {
            return false;
        }
        switch (cmd) {
            case CMD_VOLUME:
                pe.setVolumeEffect(VOLCMD_VOLUME);
                pe.setVolumeEffectOp(Math.min(param, 64));
                return true;
            case CMD_PANNING8:
                pe.setVolumeEffect(VOLCMD_PANNING);
                pe.setVolumeEffectOp((param == 255) ? 64 : (param / 4));
                return true;
            case CMD_VOLUMESLIDE:
                if (param != 0) {
                    if ((param & 0x0F) == 0) {
                        pe.setVolumeEffect(VOLCMD_VOLSLIDEUP);
                        pe.setVolumeEffectOp(param >> 4);
                        return true;
                    } else if ((param & 0xF0) == 0) {
                        pe.setVolumeEffect(VOLCMD_VOLSLIDEDOWN);
                        pe.setVolumeEffectOp(param & 0x0F);
                        return true;
                    }
                }
                return false;
            case CMD_MODCMDEX:
                if ((param & 0xF0) == 0xA0) {
                    pe.setVolumeEffect(VOLCMD_FINEVOLUP);
                    pe.setVolumeEffectOp(param & 0x0F);
                    return true;
                } else if ((param & 0xF0) == 0xB0) {
                    pe.setVolumeEffect(VOLCMD_FINEVOLDOWN);
                    pe.setVolumeEffectOp(param & 0x0F);
                    return true;
                }
                return false;
            case CMD_TONEPORTAMENTO:
                pe.setVolumeEffect(VOLCMD_TONEPORTAMENTO);
                pe.setVolumeEffectOp(Math.min(param >> 4, 0x0F));
                return true;
            case CMD_VIBRATO:
                if ((param & 0xF0) == 0) {
                    pe.setVolumeEffect(VOLCMD_VIBRATODEPTH);
                    pe.setVolumeEffectOp(param & 0x0F);
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    private static void translateMEDPattern(RandomAccessInputStream in, byte[] cmdExtBuf, int[] cmdExtPos,
                                            Pattern pattern, PatternContext ctx, boolean isExtraPage) throws IOException {
        int numRows = pattern.getRowCount();
        for (int row = 0; row < numRows; row++) {
            for (int chn = 0; chn < ctx.numTracks; chn++) {
                PatternElement pe = pattern.getPatternElement(row, chn);
                int oldCmd = pe.getEffect();
                int oldParam = pe.getEffectOp();
                boolean hadOldCmd = (oldCmd != CMD_NONE || oldParam != 0);

                int note = ModConstants.NO_NOTE;
                int cmd = 0;
                int param1 = 0;
                int param2 = 0;

                if (ctx.version < 1) {
                    int noteInstr = in.read();
                    int instrCmd = in.read();
                    int param = in.read();

                    if ((noteInstr & 0x3F) != 0) {
                        note = (noteInstr & 0x3F) + ctx.transpose;
                    }
                    int instr = (instrCmd >> 4) | ((noteInstr & 0x80) >> 3) | ((noteInstr & 0x40) >> 1);
                    if (instr != 0) {
                        pe.setInstrument(instr);
                    }
                    cmd = instrCmd & 0x0F;
                    param1 = param;
                } else if (isExtraPage) {
                    cmd = in.read();
                    param1 = in.read();
                    if (cmdExtBuf != null && cmdExtPos[0] < cmdExtBuf.length) {
                        param2 = cmdExtBuf[cmdExtPos[0]++] & 0xFF;
                    }
                } else {
                    int noteVal = in.read();
                    int instr = in.read();
                    cmd = in.read();
                    param1 = in.read();
                    if (cmdExtBuf != null && cmdExtPos[0] < cmdExtBuf.length) {
                        param2 = cmdExtBuf[cmdExtPos[0]++] & 0xFF;
                    }

                    if ((noteVal & 0x7F) != 0) {
                        note = (noteVal & 0x7F) + ctx.transpose;
                    } else if (noteVal == 0x80) {
                        pe.setNoteIndex(ModConstants.KEY_OFF);
                        pe.setPeriod(ModConstants.KEY_OFF);
                    }
                    if ((instr & 0x3F) != 0) {
                        pe.setInstrument(instr & 0x3F);
                    }
                }

                if (note > 0) {
                    // Wrap out-of-range notes into XM's 1..96 range
                    while (note > 96) {
                        note -= 12;
                    }
                    while (note < 1) {
                        note += 12;
                    }
                    pe.setNoteIndex(note);
                    int periodIdx = note - 1;
                    pe.setPeriod((periodIdx < ModConstants.noteValues.length) ? ModConstants.noteValues[periodIdx] : 1);
                }

                if (cmd == 0 && param1 == 0) {
                    continue;
                }

                int[] extraCmd = convertMEDEffect(pe, cmd, param1, param2, ctx);

                if (hadOldCmd && (pe.getEffect() != oldCmd || pe.getEffectOp() != oldParam)) {
                    int newCmd = pe.getEffect();
                    int newParam = pe.getEffectOp();
                    // Try to preserve the previous command in the volume column
                    if (!tryMoveToVolumeColumn(pe, oldCmd, oldParam)) {
                        // Or move the new command to the volume column and keep the old one
                        if (tryMoveToVolumeColumn(pe, newCmd, newParam)) {
                            pe.setEffect(oldCmd);
                            pe.setEffectOp(oldParam);
                        }
                    }
                    if (row > 0 && oldCmd == CMD_XPARAM && pe.getEffect() != CMD_XPARAM) {
                        PatternElement prev = pattern.getPatternElement(row - 1, chn);
                        prev.setEffectOp(0xFF);
                    }
                }

                if (extraCmd != null) {
                    if (row < numRows - 1) {
                        PatternElement next = pattern.getPatternElement(row + 1, chn);
                        next.setEffect(extraCmd[0]);
                        next.setEffectOp(extraCmd[1]);
                    } else {
                        pe.setEffectOp(0xFF);
                    }
                }
            }
        }
    }

    private static void writeEffect(Pattern pattern, int startRow, int cmd, int param, boolean backwards) {
        int rowCount = pattern.getRowCount();
        int step = backwards ? -1 : 1;
        for (int row = startRow; row >= 0 && row < rowCount; row += step) {
            PatternRow patternRow = pattern.getPatternRow(row);
            int channels = patternRow.getChannels();
            for (int chn = 0; chn < channels; chn++) {
                PatternElement pe = patternRow.getPatternElement(chn);
                if (pe != null && pe.getEffect() == CMD_NONE && pe.getEffectOp() == 0) {
                    pe.setEffect(cmd);
                    pe.setEffectOp(param & 0xFF);
                    return;
                }
            }
        }
    }

    private void setupAmigaPanning(int numChannels) {
        panningValue = new int[numChannels];
        for (int chn = 0; chn < numChannels; chn++) {
            int mod4 = chn & 3;
            panningValue[chn] = (mod4 == 0 || mod4 == 3) ? 64 : 192;
        }
    }

    @Override
    protected void loadModFileInternal(RandomAccessInputStream inputStream) throws IOException {
        byte[] fileHdr = new byte[MMD0_HEADER_SIZE];
        if (inputStream.read(fileHdr, 0, MMD0_HEADER_SIZE) < MMD0_HEADER_SIZE || !validateHeader(fileHdr)) {
            throw new IOException("Unsupported OctaMED MOD");
        }
        if (inputStream.getLength() < getHeaderMinimumFileSize(fileHdr)) {
            throw new IOException("Truncated OctaMED MOD");
        }

        int ver = (fileHdr[3] & 0xFF) - '0';
        long songOffset = readU32BE(fileHdr, 8);
        long blockArrOffset = readU32BE(fileHdr, 16);
        long sampleArrOffset = readU32BE(fileHdr, 24);
        long expDataOffset = readU32BE(fileHdr, 32);

        // Read 63 MMD0Sample headers (504 bytes) + MMDSong (284 bytes)
        inputStream.seek(songOffset);
        byte[] sampleHeadersRaw = new byte[63 * MMD0_SAMPLE_SIZE];
        inputStream.read(sampleHeadersRaw, 0, sampleHeadersRaw.length);

        byte[] songRaw = new byte[MMD_SONG_SIZE];
        inputStream.read(songRaw, 0, MMD_SONG_SIZE);

        int numBlocks = readU16BE(songRaw, 0);
        int songLenHeader = readU16BE(songRaw, 2);
        // song[256] is at offset 4..259
        int defaultTempo = readU16BE(songRaw, 260);
        int playTranspose = songRaw[262]; // signed int8
        int flags = songRaw[263] & 0xFF;
        int flags2 = songRaw[264] & 0xFF;
        int tempo2 = songRaw[265] & 0xFF;
        // trackVol[16] at 266..281
        int masterVol = songRaw[282] & 0xFF;
        int numMedSamples = songRaw[283] & 0xFF;

        if (numMedSamples > 63 || numBlocks > 0x7FFF) {
            throw new IOException("Invalid OctaMED header counts");
        }

        // Scan patterns to find max channel count
        int numChannels = 4;
        for (int pat = 0; pat < numBlocks; pat++) {
            long ptrPos = blockArrOffset + pat * 4L;
            if (ptrPos + 4 > inputStream.getLength()) continue;
            inputStream.seek(ptrPos);
            long patOff = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
            if (patOff == 0 || patOff + (ver < 1 ? 2 : 8) > inputStream.getLength()) continue;
            inputStream.seek(patOff);
            int tracks = (ver < 1) ? inputStream.read() : inputStream.readMotorolaUnsignedWord();
            if (tracks > numChannels) {
                numChannels = tracks;
            }
        }
        if (numChannels < 1 || numChannels > MAX_CHANNELS) {
            throw new IOException("Unsupported OctaMED channel count: " + numChannels);
        }

        // Initialize module globals (converted internally to XM)
        setModType(ModConstants.MODTYPE_XM);
        setModID("MMD" + ver);
        version = ver;
        setNChannels(numChannels);
        setSongRestart(0);
        songFlags = ModConstants.SONG_ISSTEREO;
        if ((flags & FLAG_STSLIDE) == 0) {
            songFlags |= ModConstants.SONG_FASTVOLSLIDES;
        }
        boolean hardwareMixSamples = (ver < 2) || ((flags2 & FLAG2_MIX) == 0);
        amigaHardware = hardwareMixSamples && numChannels <= 4;

        switch (ver) {
            case 0 -> setTrackerName(numChannels > 4 ? "OctaMED v2.10 (MMD0)" : "MED v2 (MMD0)");
            case 1 -> setTrackerName("OctaMED v4 (MMD1)");
            case 2 -> setTrackerName("OctaMED v5 (MMD2)");
            default -> setTrackerName("OctaMED Soundstudio (MMD3)");
        }

        // Read instrument offsets
        long[] instrOffsets = new long[numMedSamples];
        if (sampleArrOffset > 0) {
            inputStream.seek(sampleArrOffset);
            for (int i = 0; i < numMedSamples; i++) {
                instrOffsets[i] = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
            }
        } else if (numMedSamples > 0) {
            throw new IOException("Missing OctaMED sample array");
        }

        // Read optional MMD0Exp
        long instrExtOffset = 0;
        int instrExtEntries = 0;
        int instrExtEntrySize = 0;
        long annoText = 0;
        long annoLength = 0;
        long instrInfoOffset = 0;
        int instrInfoEntries = 0;
        int instrInfoEntrySize = 0;
        long songNameOffset = 0;
        long songNameLength = 0;
        long mmdInfoOffset = 0;
        long trackInfoOffset = 0;

        if (expDataOffset > 0 && expDataOffset + MMD0_EXP_SIZE <= inputStream.getLength()) {
            inputStream.seek(expDataOffset);
            byte[] expRaw = new byte[MMD0_EXP_SIZE];
            inputStream.read(expRaw, 0, MMD0_EXP_SIZE);
            instrExtOffset = readU32BE(expRaw, 4);
            instrExtEntries = readU16BE(expRaw, 8);
            instrExtEntrySize = readU16BE(expRaw, 10);
            annoText = readU32BE(expRaw, 12);
            annoLength = readU32BE(expRaw, 16);
            instrInfoOffset = readU32BE(expRaw, 20);
            instrInfoEntries = readU16BE(expRaw, 24);
            instrInfoEntrySize = readU16BE(expRaw, 26);
            songNameOffset = readU32BE(expRaw, 44);
            songNameLength = readU32BE(expRaw, 48);
            mmdInfoOffset = readU32BE(expRaw, 56);
            trackInfoOffset = readU32BE(expRaw, 68);
        }

        // Load instruments and samples
        List<Instrument> instrumentList = new ArrayList<>();
        List<Sample> sampleList = new ArrayList<>();

        for (int insIdx = 0; insIdx < numMedSamples; insIdx++) {
            int smpOff = insIdx * MMD0_SAMPLE_SIZE;
            int hdrLoopStartWords = readU16BE(sampleHeadersRaw, smpOff);
            int hdrLoopLengthWords = readU16BE(sampleHeadersRaw, smpOff + 2);
            int sampleVolume = sampleHeadersRaw[smpOff + 6] & 0xFF;
            int sampleTranspose = sampleHeadersRaw[smpOff + 7]; // signed int8

            // Read optional MMDInstrExt for this instrument
            boolean hasExt = false;
            int extHold = 0;
            int extDecay = 0;
            int extFinetune = 0;
            int extInstrFlags = 0;
            long extLoopStart = 0;
            long extLoopLength = 0;
            int extVolume = 127;
            if (instrExtOffset > 0 && insIdx < instrExtEntries && instrExtEntrySize > 0) {
                long pos = instrExtOffset + (long) insIdx * instrExtEntrySize;
                if (pos + instrExtEntrySize <= inputStream.getLength()) {
                    inputStream.seek(pos);
                    byte[] extBuf = new byte[Math.max(22, instrExtEntrySize)];
                    inputStream.read(extBuf, 0, instrExtEntrySize);
                    hasExt = true;
                    extHold = extBuf[0] & 0xFF;
                    extDecay = extBuf[1] & 0xFF;
                    extFinetune = extBuf[3]; // signed int8
                    if (instrExtEntrySize > 5) {
                        extInstrFlags = extBuf[5] & 0xFF;
                    }
                    if (instrExtEntrySize > 14) {
                        extLoopStart = readU32BE(extBuf, 10);
                        extLoopLength = readU32BE(extBuf, 14);
                    }
                    if (instrExtEntrySize > 18) {
                        extVolume = extBuf[18] & 0xFF;
                    }
                }
            }

            // Read optional MMDInstrInfo name
            String instrName = "";
            if (instrInfoOffset > 0 && insIdx < instrInfoEntries && instrInfoEntrySize > 0) {
                long pos = instrInfoOffset + (long) insIdx * instrInfoEntrySize;
                if (pos < inputStream.getLength()) {
                    inputStream.seek(pos);
                    instrName = readNullTerminatedStream(inputStream, Math.min(40, instrInfoEntrySize));
                }
            }

            // Read MMDInstrHeader
            long instrLength = 0;
            int instrType = 0;
            long sampleDataStart = 0;
            if (instrOffsets[insIdx] > 0 && instrOffsets[insIdx] + MMD_INSTR_HEADER_SIZE <= inputStream.getLength()) {
                inputStream.seek(instrOffsets[insIdx]);
                instrLength = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                instrType = inputStream.readMotorolaWord(); // signed int16
                sampleDataStart = inputStream.getFilePointer();
            }

            boolean isSynth = instrType < 0;
            int maskedType = instrType & INSTR_TYPEMASK;

            Instrument instr = new Instrument();
            instr.name = instrName;
            instr.sampleIndex = new int[96];
            int baseSmpIdx = sampleList.size();
            Arrays.fill(instr.sampleIndex, baseSmpIdx + 1); // 1-based

            if (hasExt && instrExtEntrySize > 18) {
                instr.globalVolume = Math.min(128, ((extVolume + 1) / 2) * 2);
            }

            if (instrType == INSTR_SYNTHETIC || instrType == INSTR_HYBRID) {
                // Read MMDSynthInstr (272 bytes) + waveform offset table
                Sample synthSample = createDefaultSample(instrName.isEmpty() ? (instrType == INSTR_SYNTHETIC ? "Synth" : "Hybrid") : instrName,
                        sampleVolume, sampleTranspose);
                if (instrType == INSTR_SYNTHETIC && ver <= 2) {
                    synthSample.transpose -= 24;
                }
                if (sampleDataStart > 0 && sampleDataStart + MMD_SYNTH_INSTR_SIZE <= inputStream.getLength()) {
                    inputStream.seek(sampleDataStart);
                    byte[] synthRaw = new byte[MMD_SYNTH_INSTR_SIZE];
                    inputStream.read(synthRaw, 0, MMD_SYNTH_INSTR_SIZE);
                    int numWaveforms = readU16BE(synthRaw, 14);
                    if (numWaveforms > 0 && numWaveforms <= 64) {
                        long firstWfOff = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                        long wfAbs = instrOffsets[insIdx] + firstWfOff;
                        if (firstWfOff > MMD_INSTR_HEADER_SIZE + MMD_SYNTH_INSTR_SIZE && wfAbs < inputStream.getLength()) {
                            inputStream.seek(wfAbs);
                            if (instrType == INSTR_SYNTHETIC) {
                                int wfLen = inputStream.readMotorolaUnsignedWord() * 2;
                                synthSample.sampleLength = wfLen;
                                synthSample.byteLength = wfLen;
                                synthSample.loopStart = 0;
                                synthSample.loopStop = wfLen;
                                synthSample.loopLength = wfLen;
                                synthSample.loopType = ModConstants.LOOP_ON;
                                readSampleData(synthSample, inputStream);
                            } else {
                                long hybLen = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                                int hybType = inputStream.readMotorolaWord();
                                if (hybType == INSTR_SAMPLE && hybLen > 0) {
                                    synthSample.sampleLength = (int) hybLen;
                                    synthSample.byteLength = (int) hybLen;
                                    if (hdrLoopLengthWords > 1) {
                                        synthSample.loopStart = hdrLoopStartWords * 2;
                                        synthSample.loopStop = synthSample.loopStart + hdrLoopLengthWords * 2;
                                        synthSample.loopLength = hdrLoopLengthWords * 2;
                                        synthSample.loopType = ModConstants.LOOP_ON;
                                    }
                                    readSampleData(synthSample, inputStream);
                                }
                            }
                        }
                    }
                }
                if (hasExt) {
                    synthSample.fineTune = extFinetune * 16;
                    if (instrExtEntrySize > 5 && (extInstrFlags & SSFLG_DISABLED) != 0) {
                        synthSample.globalVolume = 0;
                    }
                }
                sampleList.add(synthSample);
            } else if (isSynth) {
                // VSTI / HighLife: add empty placeholder sample
                Sample empty = createDefaultSample(instrName, sampleVolume, sampleTranspose);
                sampleList.add(empty);
            } else {
                // Regular / Multi-octave / Extended sample
                int numOctSamples = (maskedType < SAMPLES_PER_TYPE.length) ? SAMPLES_PER_TYPE[maskedType] : 1;
                if (maskedType == INSTR_EXTSAMPLE) {
                    sampleTranspose -= 24;
                }

                if (numOctSamples > 1) {
                    int mapRow = numOctSamples - 2;
                    for (int n = 0; n < 96; n++) {
                        int effNote = n + sampleTranspose;
                        if (effNote < 0) effNote = (-effNote) % 12;
                        int octave = Math.max(0, Math.min(7, (effNote / 12) - 3));
                        instr.sampleIndex[n] = baseSmpIdx + OCT_SAMPLE_MAP[mapRow][octave] + 1;
                    }
                }

                int smFlags = ModConstants.SM_PCMS;
                long totalFrames = instrLength;
                boolean is16 = (instrType & INSTR_S_16) != 0;
                boolean isStereo = (instrType & INSTR_STEREO) != 0;
                boolean isDelta = (instrType & INSTR_DELTA) != 0;

                if (is16) {
                    smFlags |= ModConstants.SM_16BIT | ModConstants.SM_BigEndian;
                    totalFrames /= 2;
                }
                if (isStereo) {
                    smFlags |= ModConstants.SM_STEREO;
                }
                if (isDelta) {
                    smFlags |= ModConstants.SM_PCMD;
                }

                long curFrames = (numOctSamples > 1) ? (totalFrames / ((1L << numOctSamples) - 1)) : totalFrames;
                boolean hasLoop = hdrLoopLengthWords > 1;
                long curLoopStart = hdrLoopStartWords * 2L;
                long curLoopEnd = curLoopStart + hdrLoopLengthWords * 2L;

                long curExtLoopStart = extLoopStart;
                long curExtLoopEnd = extLoopStart + extLoopLength;

                if (sampleDataStart > 0) {
                    inputStream.seek(sampleDataStart);
                }

                for (int i = 0; i < numOctSamples; i++) {
                    int octTranspose = (numOctSamples > 1)
                            ? OCT_TRANSPOSE_MAP[numOctSamples - 2][Math.min(7, i)]
                            : sampleTranspose;
                    Sample current = createDefaultSample(instrName, sampleVolume, octTranspose);
                    current.isStereo = isStereo;
                    current.sampleType = smFlags;
                    current.sampleLength = (int) curFrames;
                    current.byteLength = (int) (curFrames * (is16 ? 2 : 1) * (isStereo ? 2 : 1));

                    if (hasLoop) {
                        current.loopStart = (int) curLoopStart;
                        current.loopStop = (int) curLoopEnd;
                        current.loopType = ModConstants.LOOP_ON;
                    }

                    if (hasExt) {
                        current.fineTune = extFinetune * 16;
                        if (instrExtEntrySize > 14) {
                            current.loopStart = (int) curExtLoopStart;
                            current.loopStop = (int) curExtLoopEnd;
                        }
                        if (instrExtEntrySize > 5) {
                            current.loopType = 0;
                            if ((extInstrFlags & SSFLG_LOOP) != 0) {
                                current.loopType |= ModConstants.LOOP_ON;
                            }
                            if ((extInstrFlags & SSFLG_PINGPONG) != 0) {
                                current.loopType |= ModConstants.LOOP_IS_PINGPONG;
                            }
                            if ((extInstrFlags & SSFLG_DISABLED) != 0) {
                                current.globalVolume = 0;
                            }
                        }
                    }
                    current.loopLength = Math.max(0, current.loopStop - current.loopStart);

                    if (sampleDataStart > 0 && current.sampleLength > 0) {
                        readSampleData(current, inputStream);
                    }

                    sampleList.add(current);

                    curFrames *= 2;
                    curLoopStart *= 2;
                    curLoopEnd *= 2;
                    curExtLoopStart *= 2;
                    curExtLoopEnd *= 2;
                }

                // Hold / Decay volume envelope
                if (hasExt && extHold > 0) {
                    Envelope volEnv = new Envelope(EnvelopeType.volume);
                    int endTick = extHold + (extDecay > 0 ? (64 / extDecay) : 0);
                    if (extHold == 1) {
                        volEnv.setNumberOfPoints(2);
                        volEnv.positions = new int[] {0, endTick};
                        volEnv.value = new int[] {64, 0};
                    } else {
                        volEnv.setNumberOfPoints(3);
                        volEnv.positions = new int[] {0, extHold - 1, endTick};
                        volEnv.value = new int[] {64, 64, 0};
                    }
                    volEnv.setXMType(1); // enabled
                    volEnv.sanitize(64);
                    instr.volumeEnvelope = volEnv;
                    instr.volumeFadeOut = (extDecay > 0) ? (extDecay * 512) : 32767;
                }
            }

            instrumentList.add(instr);
        }

        setNInstruments(instrumentList.size());
        setNSamples(sampleList.size());
        InstrumentsContainer instrumentContainer = new InstrumentsContainer(this, instrumentList.size(), sampleList.size());
        for (int i = 0; i < instrumentList.size(); i++) {
            instrumentContainer.setInstrument(i, instrumentList.get(i));
        }
        for (int i = 0; i < sampleList.size(); i++) {
            instrumentContainer.setSample(i, sampleList.get(i));
        }
        setInstrumentContainer(instrumentContainer);

        // Channel volumes, panning, orders
        channelVolume = new int[numChannels];
        Arrays.fill(channelVolume, 64);

        List<Integer> orderList = new ArrayList<>();
        Map<Integer, Integer> jumpTargets = new LinkedHashMap<>();
        int preamp = 32;

        if (ver < 2) {
            if (songLenHeader > 256) {
                throw new IOException("Invalid MMD0/MMD1 song length: " + songLenHeader);
            }
            for (int i = 0; i < songLenHeader; i++) {
                orderList.add(songRaw[4 + i] & 0xFF);
            }
            setupAmigaPanning(numChannels);
            int numChnVols = Math.min(numChannels, 16);
            for (int chn = 0; chn < numChnVols; chn++) {
                channelVolume[chn] = Math.min(songRaw[266 + chn] & 0xFF, 64);
            }
        } else {
            long playSeqTableOffset = readU32BE(songRaw, 4);
            long sectionTableOffset = readU32BE(songRaw, 8);
            long trackVolsOffset = readU32BE(songRaw, 12);
            int numTracksHdr = readU16BE(songRaw, 16);
            int numPlaySeqs = readU16BE(songRaw, 18);
            long trackPanOffset = readU32BE(songRaw, 20);
            long flags3 = readU32BE(songRaw, 24);
            int volAdjust = readU16BE(songRaw, 28);

            if (numTracksHdr < 1 || numTracksHdr > 64) {
                throw new IOException("Invalid MMD2/MMD3 track count: " + numTracksHdr);
            }
            boolean freePan = !hardwareMixSamples && ((flags3 & FLAG3_FREEPAN) != 0);
            if (volAdjust > 0) {
                preamp = (preamp * Math.min(volAdjust, 800) + 50) / 100;
            }
            if (freePan) {
                preamp /= 2;
            }

            if (trackVolsOffset > 0 && trackVolsOffset + numChannels <= inputStream.getLength()) {
                inputStream.seek(trackVolsOffset);
                for (int chn = 0; chn < numChannels; chn++) {
                    channelVolume[chn] = Math.min(inputStream.read(), 64);
                }
            }
            if ((freePan || ver > 2) && trackPanOffset > 0 && trackPanOffset + numChannels <= inputStream.getLength()) {
                panningValue = new int[numChannels];
                inputStream.seek(trackPanOffset);
                for (int chn = 0; chn < numChannels; chn++) {
                    int p = inputStream.readByte(); // signed -16..+16
                    p = Math.max(-16, Math.min(16, p));
                    panningValue[chn] = Math.min(255, (p + 16) * 8);
                }
            } else {
                setupAmigaPanning(numChannels);
            }

            // Read section table & play sequences
            if (sectionTableOffset > 0 && sectionTableOffset + songLenHeader * 2L <= inputStream.getLength()) {
                int[] sections = new int[songLenHeader];
                inputStream.seek(sectionTableOffset);
                for (int i = 0; i < songLenHeader; i++) {
                    sections[i] = inputStream.readMotorolaUnsignedWord();
                }

                for (int section : sections) {
                    if (section > numPlaySeqs) continue;
                    long seqPtrPos = playSeqTableOffset + section * 4L;
                    if (seqPtrPos + 4 > inputStream.getLength()) continue;
                    inputStream.seek(seqPtrPos);
                    long seqOff = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                    if (seqOff == 0 || seqOff + 42 > inputStream.getLength()) continue;

                    inputStream.seek(seqOff);
                    inputStream.skip(32); // playSeq name
                    long cmdTableOff = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                    inputStream.skip(4); // reserved
                    int seqLen = inputStream.readMotorolaUnsignedWord();

                    if (!orderList.isEmpty()) {
                        orderList.add(ModConstants.IGNORE_PAT_INDEX);
                    }
                    int orderStart = orderList.size();
                    for (int ord = 0; ord < seqLen && inputStream.getFilePointer() + 2 <= inputStream.getLength(); ord++) {
                        int pat = inputStream.readMotorolaUnsignedWord();
                        if (pat < 0x8000) {
                            orderList.add(pat);
                        }
                    }

                    if (cmdTableOff > 0 && cmdTableOff + 4 <= inputStream.getLength()) {
                        inputStream.seek(cmdTableOff);
                        while (inputStream.getFilePointer() + 4 <= inputStream.getLength()) {
                            int cmdOff = inputStream.readMotorolaUnsignedWord();
                            int cmdType = inputStream.read();
                            int extraSize = inputStream.read();
                            long afterCmd = inputStream.getFilePointer() + extraSize;
                            int targetOrd = orderStart + cmdOff;
                            if (cmdOff == 0xFFFF || targetOrd >= orderList.size()) {
                                break;
                            }
                            if (cmdType == PLAYSEQ_STOP) {
                                orderList.set(targetOrd, ModConstants.INVALID_PAT_INDEX);
                            } else if (cmdType == PLAYSEQ_JUMP && extraSize >= 2) {
                                int target = inputStream.readMotorolaUnsignedWord();
                                jumpTargets.put(targetOrd, target);
                                orderList.set(targetOrd, ModConstants.IGNORE_PAT_INDEX);
                            }
                            if (afterCmd <= inputStream.getLength()) {
                                inputStream.seek(afterCmd);
                            } else {
                                break;
                            }
                        }
                    }
                }
            }
        }

        // Tempo, speed, volume, preamp
        boolean volHex = (flags & FLAG_VOLHEX) != 0;
        boolean is8Ch = (flags & FLAG_8CHANNEL) != 0;
        boolean bpmMode = (flags2 & FLAG2_BPM) != 0;
        boolean softwareMixing = (flags2 & FLAG2_MIX) != 0;
        int rowsPerBeatVal = 1 + (flags2 & FLAG2_BMASK);

        int bpm = (int) Math.round(mmdTempoToBPM(defaultTempo, is8Ch, softwareMixing, bpmMode, rowsPerBeatVal));
        setBPMSpeed(Math.max(32, Math.min(255, bpm)));
        setTempo(Math.max(1, Math.min(32, tempo2)));
        if (bpmMode) {
            rowsPerBeat = rowsPerBeatVal;
            rowsPerMeasure = rowsPerBeatVal * 4;
        }
        setBaseVolume((masterVol > 0) ? Math.min(masterVol, 64) * 2 : ModConstants.MAXGLOBALVOLUME);
        int calcPreAmp = ModConstants.MAX_MIXING_PREAMP / numChannels;
        setMixingPreAmp((calcPreAmp < ModConstants.MIN_MIXING_PREAMP) ? ModConstants.MIN_MIXING_PREAMP : Math.min(Math.max(calcPreAmp, preamp), 0x80));

        // Song name and message
        if (songNameOffset > 0 && songNameLength > 0 && songNameOffset < inputStream.getLength()) {
            inputStream.seek(songNameOffset);
            setSongName(readNullTerminatedStream(inputStream, (int) songNameLength));
        } else {
            setSongName("");
        }

        StringBuilder msgBuilder = new StringBuilder();
        if (annoLength > 1 && annoText > 0 && annoText < inputStream.getLength()) {
            inputStream.seek(annoText);
            msgBuilder.append(readNullTerminatedStream(inputStream, (int) (annoLength - 1)));
        }
        if (mmdInfoOffset > 0 && mmdInfoOffset + 12 <= inputStream.getLength()) {
            inputStream.seek(mmdInfoOffset + 6);
            int infoType = inputStream.readMotorolaUnsignedWord();
            long infoLen = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
            if (infoType == 1 && infoLen > 0 && inputStream.getFilePointer() + infoLen <= inputStream.getLength()) {
                String infoText = readNullTerminatedStream(inputStream, (int) infoLen);
                if (!infoText.isEmpty()) {
                    if (!msgBuilder.isEmpty()) msgBuilder.append("\n\n");
                    msgBuilder.append(infoText);
                }
            }
        }
        songMessage = msgBuilder.isEmpty() ? null : msgBuilder.toString();

        // Read patterns
        setNPattern(numBlocks);
        PatternContainer patternContainer = new PatternContainer(this, numBlocks);
        setPatternContainer(patternContainer);

        for (int pat = 0; pat < numBlocks; pat++) {
            long ptrPos = blockArrOffset + pat * 4L;
            if (ptrPos + 4 > inputStream.getLength()) {
                patternContainer.createPattern(pat, 64, numChannels);
                for (int r = 0; r < 64; r++) {
                    for (int c = 0; c < numChannels; c++) {
                        patternContainer.createPatternElement(pat, r, c);
                    }
                }
                continue;
            }
            inputStream.seek(ptrPos);
            long patOff = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
            if (patOff == 0 || patOff >= inputStream.getLength()) {
                patternContainer.createPattern(pat, 64, numChannels);
                for (int r = 0; r < 64; r++) {
                    for (int c = 0; c < numChannels; c++) {
                        patternContainer.createPatternElement(pat, r, c);
                    }
                }
                continue;
            }

            inputStream.seek(patOff);
            int numTracks;
            int numRows;
            String patName = null;
            int transpose = 36 + playTranspose; // MED note 1 (Amiga C-1, period 856) -> XM note 37
            int numPages = 0;
            long[] pageOffsets = null;
            byte[] cmdExtBuf = null;
            boolean vol7bit = false;

            if (ver < 1) {
                numTracks = inputStream.read();
                numRows = inputStream.read() + 1;
            } else {
                if (ver > 2) {
                    transpose -= 24;
                }
                numTracks = inputStream.readMotorolaUnsignedWord();
                numRows = inputStream.readMotorolaUnsignedWord() + 1;
                long blockInfoOffset = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                long patDataPos = inputStream.getFilePointer();

                if (blockInfoOffset > 0 && blockInfoOffset + 36 <= inputStream.getLength()) {
                    inputStream.seek(blockInfoOffset);
                    inputStream.skip(4); // highlightMaskOffset
                    long nameOffset = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                    long nameLength = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                    long pageTableOffset = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                    long cmdExtTableOffset = Integer.toUnsignedLong(inputStream.readMotorolaDWord());

                    if (nameOffset > 0 && nameLength > 0 && nameOffset < inputStream.getLength()) {
                        inputStream.seek(nameOffset);
                        patName = readNullTerminatedStream(inputStream, (int) nameLength);
                    }
                    if (pageTableOffset > 0 && pageTableOffset + 4 <= inputStream.getLength()) {
                        inputStream.seek(pageTableOffset);
                        numPages = inputStream.readMotorolaUnsignedWord();
                        inputStream.skip(2);
                        pageOffsets = new long[numPages];
                        for (int p = 0; p < numPages && inputStream.getFilePointer() + 4 <= inputStream.getLength(); p++) {
                            pageOffsets[p] = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                        }
                    }
                    if (cmdExtTableOffset > 0 && cmdExtTableOffset + 4 <= inputStream.getLength()) {
                        inputStream.seek(cmdExtTableOffset);
                        long extDataPtr = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                        if (extDataPtr > 0 && extDataPtr < inputStream.getLength()) {
                            vol7bit = true;
                            inputStream.seek(extDataPtr);
                            int extLen = (int) Math.min((long) numTracks * numRows * (1 + numPages), inputStream.getLength() - extDataPtr);
                            cmdExtBuf = new byte[extLen];
                            inputStream.read(cmdExtBuf, 0, extLen);
                        }
                    }
                }
                inputStream.seek(patDataPos);
            }

            patternContainer.createPattern(pat, numRows, numChannels);
            for (int r = 0; r < numRows; r++) {
                for (int c = 0; c < numChannels; c++) {
                    patternContainer.createPatternElement(pat, r, c);
                }
            }
            Pattern pattern = patternContainer.getPattern(pat);
            if (patName != null && !patName.isEmpty()) {
                pattern.setPatternName(patName);
            }

            int clampedTracks = Math.min(numTracks, numChannels);
            PatternContext ctx = new PatternContext(transpose, clampedTracks, ver, rowsPerBeatVal, is8Ch, softwareMixing, bpmMode, volHex, vol7bit);
            int[] cmdExtPos = {0};
            translateMEDPattern(inputStream, cmdExtBuf, cmdExtPos, pattern, ctx, false);

            if (pageOffsets != null) {
                for (long pageOff : pageOffsets) {
                    if (pageOff == 0 || pageOff >= inputStream.getLength()) continue;
                    inputStream.seek(pageOff);
                    translateMEDPattern(inputStream, cmdExtBuf, cmdExtPos, pattern, ctx, true);
                }
            }
        }

        // Read optional MMD2/MMD3 track names
        if (ver >= 2 && trackInfoOffset > 0) {
            String[] trackNames = new String[numChannels];
            boolean anyTrackName = false;
            for (int chn = 0; chn < numChannels; chn++) {
                long ptrPos = trackInfoOffset + chn * 4L;
                if (ptrPos + 4 > inputStream.getLength()) break;
                inputStream.seek(ptrPos);
                long tagOff = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                if (tagOff == 0 || tagOff + 8 > inputStream.getLength()) continue;
                inputStream.seek(tagOff);
                long nameOff = 0;
                long nameLen = 0;
                while (inputStream.getFilePointer() + 8 <= inputStream.getLength()) {
                    int tagType = inputStream.readMotorolaDWord();
                    long tagData = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
                    if (tagType == MMDTAG_END) break;
                    int masked = tagType & MMDTAG_MASK;
                    if (masked == MMDTAG_TRK_NAME) {
                        nameOff = tagData;
                    } else if (masked == MMDTAG_TRK_NAMELEN) {
                        nameLen = tagData;
                    }
                }
                if (nameOff > 0 && nameLen > 0 && nameOff < inputStream.getLength()) {
                    inputStream.seek(nameOff);
                    trackNames[chn] = readNullTerminatedStream(inputStream, (int) nameLen);
                    anyTrackName = true;
                }
            }
            if (anyTrackName) {
                patternContainer.setChannelNames(trackNames);
            }
        }

        // Apply MMD2/MMD3 play sequence jump commands
        for (Map.Entry<Integer, Integer> entry : jumpTargets.entrySet()) {
            int from = entry.getKey();
            int to = entry.getValue();
            if (from > 0 && from - 1 < orderList.size()) {
                int patIdx = orderList.get(from - 1);
                if (patIdx >= 0 && patIdx < numBlocks) {
                    Pattern pat = patternContainer.getPattern(patIdx);
                    if (pat != null && pat.getRowCount() > 0) {
                        writeEffect(pat, pat.getRowCount() - 1, CMD_POSITIONJUMP, to, true);
                    }
                }
            }
        }

        // Finalize order list
        int arrLen = orderList.size();
        allocArrangement(Math.max(1, arrLen));
        setSongLength(arrLen);
        int[] arrangement = getArrangement();
        for (int i = 0; i < arrLen; i++) {
            arrangement[i] = orderList.get(i);
        }
        removeEndOfArrangement();
    }

    private static Sample createDefaultSample(String name, int volume, int transpose) {
        Sample s = new Sample();
        s.name = name;
        s.dosFileName = "";
        s.volume = Math.min(volume, ModConstants.MAXSAMPLEVOLUME);
        s.globalVolume = ModConstants.MAXSAMPLEVOLUME;
        s.transpose = transpose;
        s.fineTune = 0;
        s.baseFrequency = ModConstants.BASEFREQUENCY;
        s.isStereo = false;
        s.setPanning = false;
        s.defaultPanning = 128;
        s.loopStart = 0;
        s.loopStop = 0;
        s.loopLength = 0;
        s.loopType = 0;
        s.sustainLoopStart = 0;
        s.sustainLoopStop = 0;
        s.sustainLoopLength = 0;
        s.sampleType = ModConstants.SM_PCMS;
        s.sampleLength = 0;
        s.byteLength = 0;
        return s;
    }
}
