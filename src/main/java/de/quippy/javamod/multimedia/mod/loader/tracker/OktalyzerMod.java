/*
 * @(#) OktalyzerMod.java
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
import java.util.List;

import de.quippy.javamod.io.ModfileInputStream;
import de.quippy.javamod.io.RandomAccessInputStream;
import de.quippy.javamod.multimedia.mod.ModConstants;
import de.quippy.javamod.multimedia.mod.loader.instrument.InstrumentsContainer;
import de.quippy.javamod.multimedia.mod.loader.instrument.Sample;
import de.quippy.javamod.multimedia.mod.loader.pattern.Pattern;
import de.quippy.javamod.multimedia.mod.loader.pattern.PatternContainer;
import de.quippy.javamod.multimedia.mod.loader.pattern.PatternElement;
import de.quippy.javamod.multimedia.mod.midi.MidiMacros;
import de.quippy.javamod.multimedia.mod.mixer.BasicModMixer;
import de.quippy.javamod.multimedia.mod.mixer.ScreamTrackerMixer;


/**
 * Oktalyzer (OKT) module loader, ported from OpenMPT's Load_okt.cpp.
 * <p>
 * OKT modules are converted internally to IT format.
 */
public class OktalyzerMod extends ScreamTrackerMod {

    private static final String[] MODFILEEXTENSION = {
            "okt"
    };

    private static final String OKT_MAGIC = "OKTASONG";

    // Big-endian IFF chunk IDs
    private static final int ID_CMOD = 0x434D4F44; // "CMOD"
    private static final int ID_SAMP = 0x53414D50; // "SAMP"
    private static final int ID_SPEE = 0x53504545; // "SPEE"
    private static final int ID_SLEN = 0x534C454E; // "SLEN"
    private static final int ID_PLEN = 0x504C454E; // "PLEN"
    private static final int ID_PATT = 0x50415454; // "PATT"
    private static final int ID_PBOD = 0x50424F44; // "PBOD"
    private static final int ID_SBOD = 0x53424F44; // "SBOD"

    private static final int MAX_OKT_SAMPLES = 36;
    private static final int MAX_TOTAL_SAMPLES = 72; // +36 for unlooped copies of type "B" samples
    private static final int MAX_PATTERN_ROWS = 256;

    // IT effect command codes used in JavaMod's PatternElementIT / ScreamTrackerMixer
    private static final int CMD_NONE = 0x00;
    private static final int CMD_SPEED = 0x01;
    private static final int CMD_POSITIONJUMP = 0x02;
    private static final int CMD_VOLUMESLIDE = 0x04;
    private static final int CMD_PORTAMENTODOWN = 0x05;
    private static final int CMD_PORTAMENTOUP = 0x06;
    private static final int CMD_ARPEGGIO = 0x0A;
    private static final int CMD_CHANNELVOLUME = 0x0D;
    private static final int CMD_CHANNELVOLSLIDE = 0x0E;

    // IT volume column codes
    private static final int VOLCMD_NONE = 0x00;
    private static final int VOLCMD_VOLUME = 0x01;
    private static final int VOLCMD_VOLSLIDEDOWN = 0x02;
    private static final int VOLCMD_VOLSLIDEUP = 0x03;
    private static final int VOLCMD_FINEVOLDOWN = 0x04;
    private static final int VOLCMD_FINEVOLUP = 0x05;
    private static final int VOLCMD_PORTADOWN = 0x0C;
    private static final int VOLCMD_PORTAUP = 0x0D;

    private static final int[] EFFECT_WEIGHTS = {
            CMD_NONE,
            CMD_PORTAMENTOUP,
            CMD_PORTAMENTODOWN,
            CMD_VOLUMESLIDE,
            CMD_ARPEGGIO,
            CMD_CHANNELVOLSLIDE,
            CMD_CHANNELVOLUME,
            CMD_SPEED,
            CMD_POSITIONJUMP
    };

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
        return null;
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
        return true;
    }

    @Override
    public boolean checkLoadingPossible(ModfileInputStream inputStream) throws IOException {
        if (inputStream.getLength() < 8) {
            return false;
        }
        String magic = inputStream.readString(8);
        inputStream.seek(0);
        return OKT_MAGIC.equals(magic);
    }

    /**
     * 8 bytes ("OKTASONG")
     */
    @Override
    public boolean checkLoadingPossible(InputStream inputStream) throws IOException {
        DataInput di = new DataInputStream(inputStream);
        byte[] buf = new byte[8];
        di.readFully(buf);
        return OKT_MAGIC.equals(new String(buf, StandardCharsets.ISO_8859_1));
    }

    private static int readU16BE(byte[] buf, int off) {
        return ((buf[off] & 0xFF) << 8) | (buf[off + 1] & 0xFF);
    }

    private static long readU32BE(byte[] buf, int off) {
        return ((long) (buf[off] & 0xFF) << 24)
                | ((long) (buf[off + 1] & 0xFF) << 16)
                | ((long) (buf[off + 2] & 0xFF) << 8)
                | (buf[off + 3] & 0xFF);
    }

    private static String readNullTerminated(byte[] buf, int off, int len) {
        int end = off;
        int max = Math.min(buf.length, off + len);
        while (end < max && buf[end] != 0) {
            end++;
        }
        return new String(buf, off, end - off, StandardCharsets.ISO_8859_1);
    }

    private static int invertArpeggioParam(int param) {
        param &= 0x0F;
        if (param == 0) return 0;
        if (param <= 0x0C) return 0x0C - param;
        return 0x18 - param;
    }

    private static int getEffectWeight(int cmd) {
        for (int i = 0; i < EFFECT_WEIGHTS.length; i++) {
            if (EFFECT_WEIGHTS[i] == cmd) {
                return i;
            }
        }
        return 0;
    }

    private static int[] convertToVolCommand(int effect, int param, boolean force) {
        switch (effect) {
            case CMD_PORTAMENTOUP:
                if (!force && ((param & 3) != 0 || param >= 0xE0)) break;
                return new int[] {VOLCMD_PORTAUP, param / 4};
            case CMD_PORTAMENTODOWN:
                if (!force && ((param & 3) != 0 || param >= 0xE0)) break;
                return new int[] {VOLCMD_PORTADOWN, param / 4};
            case CMD_VOLUMESLIDE:
                if (param == 0) break;
                if ((param & 0x0F) == 0) return new int[] {VOLCMD_VOLSLIDEUP, param >> 4};
                if ((param & 0xF0) == 0) return new int[] {VOLCMD_VOLSLIDEDOWN, param};
                if ((param & 0x0F) == 0x0F) return new int[] {VOLCMD_FINEVOLUP, param >> 4};
                if ((param & 0xF0) == 0xF0) return new int[] {VOLCMD_FINEVOLDOWN, param & 0x0F};
                break;
            default:
                break;
        }
        return new int[] {VOLCMD_NONE, 0};
    }

    private static void fillInTwoCommands(PatternElement pe, int effect1, int param1, int effect2, int param2) {
        for (int n = 0; n < 4; n++) {
            int[] volCmd = convertToVolCommand(effect1, param1, n > 1);
            if (effect1 == CMD_NONE || volCmd[0] != VOLCMD_NONE) {
                pe.setVolumeEffect(volCmd[0]);
                pe.setVolumeEffectOp(volCmd[1]);
                pe.setEffect(effect2);
                pe.setEffectOp(param2 & 0xFF);
                return;
            }
            int te = effect1; effect1 = effect2; effect2 = te;
            int tp = param1; param1 = param2; param2 = tp;
        }
        if (getEffectWeight(effect1) > getEffectWeight(effect2)) {
            pe.setEffect(effect1);
            pe.setEffectOp(param1 & 0xFF);
        } else {
            pe.setEffect(effect2);
            pe.setEffectOp(param2 & 0xFF);
        }
    }

    private static void readOKTPattern(byte[] chunk, int patIdx, PatternContainer patternContainer,
                                       int numChannels, int[] pairedChn, Sample[] samples, int origSamples,
                                       int[] sampleType, boolean[] needCopy) {
        if (chunk.length < 2) {
            patternContainer.createPattern(patIdx, 64, numChannels);
            for (int r = 0; r < 64; r++) {
                for (int c = 0; c < numChannels; c++) {
                    patternContainer.createPatternElement(patIdx, r, c);
                }
            }
            return;
        }

        int rows = Math.max(1, Math.min(MAX_PATTERN_ROWS, readU16BE(chunk, 0)));
        patternContainer.createPattern(patIdx, rows, numChannels);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < numChannels; c++) {
                patternContainer.createPatternElement(patIdx, r, c);
            }
        }
        Pattern pattern = patternContainer.getPattern(patIdx);

        int pos = 2;
        for (int row = 0; row < rows; row++) {
            for (int chn = 0; chn < numChannels; chn++) {
                if (pos + 4 > chunk.length) {
                    return;
                }
                PatternElement pe = pattern.getPatternElement(row, chn);
                int oldCmd = pe.getEffect();
                int oldParam = pe.getEffectOp();

                int note = chunk[pos++] & 0xFF;
                int instr = chunk[pos++] & 0xFF;
                int effect = chunk[pos++] & 0xFF;
                int param = chunk[pos++] & 0xFF;

                if (note > 0 && note <= 36) {
                    int noteIndex = note + (ModConstants.NOTE_MIDDLEC - 13);
                    if (pairedChn[chn] != 0 && noteIndex >= ModConstants.NOTE_MIDDLEC + 22) {
                        noteIndex = ModConstants.NOTE_MIDDLEC + 21;
                    }
                    int rawNote = noteIndex - ModConstants.NOTE_MIN;
                    pe.setNoteIndex(noteIndex);
                    pe.setPeriod((rawNote >= 0 && rawNote < ModConstants.noteValues.length) ? ModConstants.noteValues[rawNote] : 1);

                    int mappedInstr = instr + 1;
                    if (mappedInstr >= 1 && mappedInstr <= origSamples && samples[mappedInstr - 1] != null) {
                        Sample smp = samples[mappedInstr - 1];
                        if (pairedChn[chn] != 0 && smp.volume < ModConstants.MAXSAMPLEVOLUME) {
                            pe.setVolumeEffect(VOLCMD_VOLUME);
                            pe.setVolumeEffectOp(ModConstants.MAXSAMPLEVOLUME);
                        }
                        int stype = sampleType[mappedInstr - 1];
                        if ((stype == 1 && pairedChn[chn] != 0) || (stype == 0 && pairedChn[chn] == 0)) {
                            mappedInstr += 100;
                        } else if (stype == 2 && pairedChn[chn] != 0 && (smp.loopType & ModConstants.LOOP_SUSTAIN_ON) != 0) {
                            needCopy[mappedInstr - 1] = true;
                            mappedInstr += MAX_OKT_SAMPLES;
                        }
                    }
                    pe.setInstrument(mappedInstr);
                }

                switch (effect) {
                    case 0: // Nothing
                        break;
                    case 1: // Portamento Down (Period -> pitch up)
                        if (param != 0) {
                            pe.setEffect(CMD_PORTAMENTOUP);
                            pe.setEffectOp(param);
                        }
                        break;
                    case 2: // Portamento Up (Period -> pitch down)
                        if (param != 0) {
                            pe.setEffect(CMD_PORTAMENTODOWN);
                            pe.setEffectOp(param);
                        }
                        break;
                    case 10: // A Arpeggio 1 (down, orig, up)
                        if (param != 0) {
                            pe.setEffect(CMD_ARPEGGIO);
                            pe.setEffectOp((param & 0x0F) | (invertArpeggioParam(param >> 4) << 4));
                        }
                        break;
                    case 11: // B Arpeggio 2 (orig, up, orig, down)
                        if (param != 0) {
                            pe.setEffect(CMD_ARPEGGIO);
                            pe.setEffectOp((param & 0xF0) | invertArpeggioParam(param & 0x0F));
                        }
                        break;
                    case 12: // C Arpeggio 3 (up, up, orig)
                        if (param != 0) {
                            pe.setEffect(CMD_ARPEGGIO);
                            pe.setEffectOp(param);
                        }
                        break;
                    case 25: // P Pos Jump
                        pe.setEffect(CMD_POSITIONJUMP);
                        pe.setEffectOp(param);
                        break;
                    case 27: // R Release sample
                        pe.setNoteIndex(ModConstants.KEY_OFF);
                        pe.setPeriod(ModConstants.KEY_OFF);
                        pe.setInstrument(0);
                        break;
                    case 28: // S Speed
                        if (param > 0 && param < 0x20) {
                            pe.setEffect(CMD_SPEED);
                            pe.setEffectOp(param);
                        }
                        break;
                    case 31: { // V Volume
                        int newCmd = oldCmd;
                        int newParam = oldParam;
                        if ((param & 0x0F) != 0) {
                            newCmd = (pairedChn[chn] != 0) ? CMD_CHANNELVOLSLIDE : CMD_VOLUMESLIDE;
                            newParam = param & 0x0F;
                        }
                        switch (param >> 4) {
                            case 4:
                                if (param != 0x40) {
                                    break;
                                }
                                // fall through: 0x40 is set volume
                            case 0:
                            case 1:
                            case 2:
                            case 3:
                                if (pairedChn[chn] != 0) {
                                    newCmd = CMD_CHANNELVOLUME;
                                    newParam = param;
                                } else {
                                    pe.setVolumeEffect(VOLCMD_VOLUME);
                                    pe.setVolumeEffectOp(Math.min(param, 64));
                                    newCmd = oldCmd;
                                    newParam = oldParam;
                                }
                                break;
                            case 5: // Normal slide up
                                newParam = (newParam << 4) & 0xF0;
                                break;
                            case 6: // Fine slide down
                                newParam = 0xF0 | Math.min(newParam, 0x0E);
                                break;
                            case 7: // Fine slide up
                                newParam = (Math.min(newParam, 0x0E) << 4) | 0x0F;
                                break;
                            default:
                                newCmd = oldCmd;
                                newParam = oldParam;
                                break;
                        }
                        pe.setEffect(newCmd);
                        pe.setEffectOp(newParam);

                        // Volume is shared between two mixed channels
                        if (newCmd == CMD_CHANNELVOLUME || newCmd == CMD_CHANNELVOLSLIDE) {
                            int otherChn = chn + pairedChn[chn];
                            if (otherChn >= 0 && otherChn < numChannels) {
                                PatternElement other = pattern.getPatternElement(row, otherChn);
                                int[] volCmd = convertToVolCommand(other.getEffect(), other.getEffectOp(), true);
                                if (volCmd[0] != VOLCMD_NONE) {
                                    other.setVolumeEffect(volCmd[0]);
                                    other.setVolumeEffectOp(volCmd[1]);
                                }
                                if (getEffectWeight(other.getEffect()) < getEffectWeight(newCmd)) {
                                    other.setEffect(newCmd);
                                    other.setEffectOp(newParam);
                                } else if (row < rows - 1) {
                                    PatternElement nextOther = pattern.getPatternElement(row + 1, otherChn);
                                    nextOther.setEffect(newCmd);
                                    nextOther.setEffectOp(newParam);
                                }
                            }
                        }
                        break;
                    }
                    default:
                        break;
                }

                if (oldCmd != CMD_NONE && pe.getEffect() != oldCmd) {
                    fillInTwoCommands(pe, pe.getEffect(), pe.getEffectOp(), oldCmd, oldParam);
                }
            }
        }
    }

    @Override
    protected void loadModFileInternal(RandomAccessInputStream inputStream) throws IOException {
        if (inputStream.getLength() < 8) {
            throw new IOException("Truncated Oktalyzer OKT");
        }
        String magic = inputStream.readString(8);
        if (!OKT_MAGIC.equals(magic)) {
            throw new IOException("Unsupported Oktalyzer OKT");
        }

        int numChannels = 0;
        int[] pairedChn = new int[8];
        int[] panList = new int[8];
        int defaultSpeed = 6;
        int numOrders = 0;
        byte[] rawOrders = null;

        Sample[] samples = new Sample[MAX_TOTAL_SAMPLES];
        int[] sampleType = new int[MAX_OKT_SAMPLES];
        boolean[] needCopy = new boolean[MAX_OKT_SAMPLES];
        int origSamples = 0;

        List<byte[]> patternChunks = new ArrayList<>();
        List<byte[]> sampleChunks = new ArrayList<>();

        // Parse IFF chunks
        while (inputStream.getFilePointer() + 8 <= inputStream.getLength()) {
            int sig = inputStream.readMotorolaDWord();
            long chunkSize = Integer.toUnsignedLong(inputStream.readMotorolaDWord());
            long avail = inputStream.getLength() - inputStream.getFilePointer();
            int toRead = (int) Math.min(chunkSize, avail);
            byte[] chunk = new byte[toRead];
            if (toRead > 0) {
                inputStream.read(chunk, 0, toRead);
            }

            switch (sig) {
                case ID_CMOD:
                    if (numChannels == 0 && chunk.length >= 8) {
                        int realChn = 0;
                        for (int chn = 0; chn < 4; chn++) {
                            int paired = readU16BE(chunk, chn * 2);
                            int pan = ((chn & 3) == 1 || (chn & 3) == 2) ? 0xC0 : 0x40;
                            if (paired != 0) {
                                pairedChn[realChn] = 1;
                                panList[realChn] = pan;
                                realChn++;
                                pairedChn[realChn] = -1;
                                panList[realChn] = pan;
                                realChn++;
                            } else {
                                pairedChn[realChn] = 0;
                                panList[realChn] = pan;
                                realChn++;
                            }
                        }
                        numChannels = realChn;
                    }
                    break;

                case ID_SAMP:
                    if (origSamples == 0) {
                        origSamples = Math.min(chunk.length / 32, MAX_OKT_SAMPLES);
                        for (int smp = 0; smp < origSamples; smp++) {
                            int off = smp * 32;
                            Sample s = new Sample();
                            s.name = readNullTerminated(chunk, off, 20);
                            s.dosFileName = "";
                            long length = readU32BE(chunk, off + 20) & ~1L;
                            long loopStart = readU16BE(chunk, off + 24) * 2L;
                            long loopLength = readU16BE(chunk, off + 26) * 2L;
                            int vol = readU16BE(chunk, off + 28);
                            int type = readU16BE(chunk, off + 30);

                            s.baseFrequency = 8287;
                            s.volume = Math.min(vol, ModConstants.MAXSAMPLEVOLUME);
                            s.globalVolume = ModConstants.MAXSAMPLEVOLUME;
                            s.sampleLength = (int) length;
                            s.byteLength = (int) length;
                            s.sampleType = ModConstants.SM_PCMS;
                            s.isStereo = false;
                            s.fineTune = 0;
                            s.transpose = 0;
                            s.setPanning = false;
                            s.defaultPanning = ModConstants.PANNING_CENTER;
                            s.loopStart = 0;
                            s.loopStop = 0;
                            s.loopLength = 0;
                            s.loopType = 0;
                            s.sustainLoopStart = 0;
                            s.sustainLoopStop = 0;
                            s.sustainLoopLength = 0;

                            if (loopLength > 2 && loopStart + loopLength <= length) {
                                s.loopType = ModConstants.LOOP_SUSTAIN_ON;
                                s.sustainLoopStart = (int) loopStart;
                                s.sustainLoopStop = (int) (loopStart + loopLength);
                                s.sustainLoopLength = (int) loopLength;
                            }

                            samples[smp] = s;
                            sampleType[smp] = type;
                        }
                    }
                    break;

                case ID_SPEE:
                    if (chunk.length >= 2) {
                        defaultSpeed = Math.max(1, Math.min(255, readU16BE(chunk, 0)));
                    }
                    break;

                case ID_SLEN:
                    break;

                case ID_PLEN:
                    if (chunk.length >= 2) {
                        numOrders = readU16BE(chunk, 0);
                    }
                    break;

                case ID_PATT:
                    rawOrders = chunk;
                    break;

                case ID_PBOD:
                    if (patternChunks.size() < 256) {
                        patternChunks.add(chunk);
                    }
                    break;

                case ID_SBOD:
                    if (sampleChunks.size() < MAX_TOTAL_SAMPLES && chunk.length > 0) {
                        sampleChunks.add(chunk);
                    }
                    break;

                default:
                    break;
            }
        }

        if (numChannels == 0) {
            throw new IOException("Missing CMOD chunk in Oktalyzer OKT");
        }

        // Initialize globals (converted internally to IT format)
        setModType(ModConstants.MODTYPE_IT);
        setModID("OKT");
        setTrackerName("Oktalyzer");
        setSongName("");
        setNChannels(numChannels);
        setTempo(defaultSpeed);
        setBPMSpeed(125);
        setSongRestart(0);
        setBaseVolume(ModConstants.MAXGLOBALVOLUME);
        setMixingPreAmp(48);
        songFlags = ModConstants.SONG_ISSTEREO | ModConstants.SONG_AMIGALIMITS;

        usePanningValues = true;
        panningValue = new int[numChannels];
        System.arraycopy(panList, 0, panningValue, 0, numChannels);

        // Finalize order list
        int orderCount = (rawOrders != null) ? Math.min(numOrders, rawOrders.length) : 0;
        allocArrangement(Math.max(1, orderCount));
        setSongLength(orderCount);
        int[] arrangement = getArrangement();
        for (int i = 0; i < orderCount; i++) {
            int ord = rawOrders[i] & 0xFF;
            if (ord == 0xFF) arrangement[i] = ModConstants.INVALID_PAT_INDEX;
            else if (ord == 0xFE) arrangement[i] = ModConstants.IGNORE_PAT_INDEX;
            else arrangement[i] = ord;
        }

        // Read patterns
        int numPats = patternChunks.size();
        setNPattern(numPats);
        PatternContainer patternContainer = new PatternContainer(this, numPats);
        setPatternContainer(patternContainer);
        for (int pat = 0; pat < numPats; pat++) {
            readOKTPattern(patternChunks.get(pat), pat, patternContainer, numChannels, pairedChn, samples, origSamples, sampleType, needCopy);
        }

        // Read sample data (8-bit signed mono PCM)
        int totalSamples = origSamples;
        int fileSmp = 0;
        for (int smp = 0; smp < origSamples; smp++) {
            if (fileSmp >= sampleChunks.size()) {
                break;
            }
            Sample s = samples[smp];
            if (s == null || s.sampleLength == 0) {
                continue;
            }
            byte[] smpData = sampleChunks.get(fileSmp++);
            s.sampleLength = Math.min(s.sampleLength, smpData.length);
            s.byteLength = s.sampleLength;
            s.allocSampleData();
            for (int j = 0; j < s.sampleLength; j++) {
                s.sampleL[j] = ModConstants.promoteSigned8BitToSigned32Bit(smpData[j]);
            }
            s.fixSampleLoops(getModType());

            if (needCopy[smp]) {
                // Unlooped copy of type "B" sample for paired channels
                int copyIdx = smp + MAX_OKT_SAMPLES;
                totalSamples = Math.max(totalSamples, copyIdx + 1);
                Sample copy = new Sample();
                copy.name = s.name;
                copy.dosFileName = "";
                copy.baseFrequency = s.baseFrequency;
                copy.volume = s.volume;
                copy.globalVolume = s.globalVolume;
                copy.sampleLength = s.sampleLength;
                copy.byteLength = s.sampleLength;
                copy.sampleType = ModConstants.SM_PCMS;
                copy.isStereo = false;
                copy.setPanning = false;
                copy.defaultPanning = ModConstants.PANNING_CENTER;
                copy.loopType = 0;
                copy.allocSampleData();
                for (int j = 0; j < copy.sampleLength; j++) {
                    copy.sampleL[j] = ModConstants.promoteSigned8BitToSigned32Bit(smpData[j]);
                }
                copy.fixSampleLoops(getModType());
                samples[copyIdx] = copy;
            }
        }

        setNSamples(totalSamples);
        setNInstruments(0);
        InstrumentsContainer instrumentContainer = new InstrumentsContainer(this, 0, totalSamples);
        for (int i = 0; i < totalSamples; i++) {
            instrumentContainer.setSample(i, samples[i]);
        }
        setInstrumentContainer(instrumentContainer);

        removeEndOfArrangement();
    }
}
