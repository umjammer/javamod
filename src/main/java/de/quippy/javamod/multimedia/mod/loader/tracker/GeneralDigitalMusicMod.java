/*
 * @(#) GeneralDigitalMusicMod.java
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
 * General Digital Music (GDM / BWSB Soundsystem) module loader,
 * ported from OpenMPT's Load_gdm.cpp.
 * <p>
 * GDM modules are converted internally to IT format.
 */
public class GeneralDigitalMusicMod extends ScreamTrackerMod {

    private static final String[] MODFILEEXTENSION = {
            "gdm"
    };

    private static final int GDM_HEADER_SIZE = 157;

    // GDM sample flags
    private static final int SMP_LOOP = 0x01;
    private static final int SMP_16BIT = 0x02;
    private static final int SMP_VOLUME = 0x04;
    private static final int SMP_PANNING = 0x08;

    // GDM pattern flags
    private static final int ROW_DONE = 0x00;
    private static final int CHANNEL_MASK = 0x1F;
    private static final int NOTE_FLAG = 0x20;
    private static final int EFFECT_FLAG = 0x40;
    private static final int EFFECT_MASK = 0x1F;
    private static final int EFFECT_MORE = 0x20;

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
    private static final int CMD_RETRIG = 0x11;
    private static final int CMD_TREMOLO = 0x12;
    private static final int CMD_S3MCMDEX = 0x13;
    private static final int CMD_TEMPO = 0x14;
    private static final int CMD_FINEVIBRATO = 0x15;
    private static final int CMD_GLOBALVOLUME = 0x16;
    // Internal sentinel commands translated before storing in PatternElementIT
    private static final int CMD_VOLUME = 0x100;
    private static final int CMD_MODCMDEX = 0x101;

    // IT volume column command codes
    private static final int VOLCMD_NONE = 0x00;
    private static final int VOLCMD_VOLUME = 0x01;
    private static final int VOLCMD_PANNING = 0x08;

    private static final int[] GDM_EFF_TRANS = {
            CMD_NONE, CMD_PORTAMENTOUP, CMD_PORTAMENTODOWN, CMD_TONEPORTAMENTO,
            CMD_VIBRATO, CMD_TONEPORTAVOL, CMD_VIBRATOVOL, CMD_TREMOLO,
            CMD_TREMOR, CMD_OFFSET, CMD_VOLUMESLIDE, CMD_POSITIONJUMP,
            CMD_VOLUME, CMD_PATTERNBREAK, CMD_MODCMDEX, CMD_SPEED,
            CMD_ARPEGGIO, CMD_NONE, CMD_RETRIG, CMD_GLOBALVOLUME,
            CMD_FINEVIBRATO, CMD_NONE, CMD_NONE, CMD_NONE,
            CMD_NONE, CMD_NONE, CMD_NONE, CMD_NONE,
            CMD_NONE, CMD_NONE, CMD_S3MCMDEX, CMD_TEMPO
    };

    private static final String[] GDM_ORIGIN_FORMAT = {
            "",
            "Generic MOD",
            "MultiTracker",
            "Scream Tracker 3",
            "Composer 669 / UNIS 669",
            "Farandole Composer",
            "UltraTracker",
            "Scream Tracker 2",
            "OctaMED",
            "Epic Megagames MASI"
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

    private static int readU16LE(byte[] buf, int off) {
        return (buf[off] & 0xFF) | ((buf[off + 1] & 0xFF) << 8);
    }

    private static long readU32LE(byte[] buf, int off) {
        return (buf[off] & 0xFFL)
                | ((buf[off + 1] & 0xFFL) << 8)
                | ((buf[off + 2] & 0xFFL) << 16)
                | ((buf[off + 3] & 0xFFL) << 24);
    }

    private static int getNumChannels(byte[] header) {
        for (int i = 0; i < 32; i++) {
            if ((header[81 + i] & 0xFF) == 0xFF) {
                return i;
            }
        }
        return 32;
    }

    private static boolean validateHeader(byte[] header) {
        if (header == null || header.length < GDM_HEADER_SIZE) {
            return false;
        }
        if (header[0] != 'G' || header[1] != 'D' || header[2] != 'M' || (header[3] & 0xFF) != 0xFE) {
            return false;
        }
        if (header[68] != 13 || header[69] != 10 || header[70] != 26) {
            return false;
        }
        if (header[71] != 'G' || header[72] != 'M' || header[73] != 'F' || header[74] != 'S') {
            return false;
        }
        int formatMajorVer = header[75] & 0xFF;
        int formatMinorVer = header[76] & 0xFF;
        int originalFormat = readU16LE(header, 116);
        if (formatMajorVer != 1 || formatMinorVer != 0
                || originalFormat == 0 || originalFormat >= GDM_ORIGIN_FORMAT.length
                || getNumChannels(header) == 0) {
            return false;
        }
        return true;
    }

    private static String readNullTerminated(byte[] buf, int off, int len) {
        int end = off;
        int max = Math.min(buf.length, off + len);
        while (end < max && buf[end] != 0) {
            end++;
        }
        return new String(buf, off, end - off, StandardCharsets.ISO_8859_1);
    }

    @Override
    public boolean checkLoadingPossible(ModfileInputStream inputStream) throws IOException {
        if (inputStream.getLength() < GDM_HEADER_SIZE) {
            return false;
        }
        byte[] header = new byte[GDM_HEADER_SIZE];
        int read = inputStream.read(header, 0, GDM_HEADER_SIZE);
        inputStream.seek(0);
        return read >= GDM_HEADER_SIZE && validateHeader(header);
    }

    /**
     * 157 bytes (GDMFileHeader)
     */
    @Override
    public boolean checkLoadingPossible(InputStream inputStream) throws IOException {
        DataInput di = new DataInputStream(inputStream);
        byte[] header = new byte[GDM_HEADER_SIZE];
        di.readFully(header);
        return validateHeader(header);
    }

    /**
     * Converts a ProTracker Exy extended effect into the corresponding S3M/IT effect.
     *
     * @return int[2] { cmd, param }
     */
    private static int[] extendedMODtoS3MEffect(int param) {
        int sub = (param >> 4) & 0x0F;
        int val = param & 0x0F;
        return switch (sub) {
            case 0x1 -> new int[] {CMD_PORTAMENTOUP, 0xF0 | val};
            case 0x2 -> new int[] {CMD_PORTAMENTODOWN, 0xF0 | val};
            case 0x3 -> new int[] {CMD_S3MCMDEX, 0x10 | val};
            case 0x4 -> new int[] {CMD_S3MCMDEX, 0x30 | val};
            case 0x5 -> new int[] {CMD_S3MCMDEX, 0x20 | val};
            case 0x6 -> new int[] {CMD_S3MCMDEX, 0xB0 | val};
            case 0x7 -> new int[] {CMD_S3MCMDEX, 0x40 | val};
            case 0x8 -> new int[] {CMD_PORTAMENTOUP, 0xE0 | val};
            case 0x9 -> new int[] {CMD_PORTAMENTODOWN, 0xE0 | val};
            case 0xA -> new int[] {CMD_VOLUMESLIDE, (val << 4) | 0x0F};
            case 0xB -> new int[] {CMD_VOLUMESLIDE, 0xF0 | val};
            case 0xC -> new int[] {CMD_S3MCMDEX, 0xC0 | val};
            case 0xD -> new int[] {CMD_S3MCMDEX, 0xD0 | val};
            case 0xE -> new int[] {CMD_S3MCMDEX, 0xE0 | val};
            case 0xF -> new int[] {CMD_S3MCMDEX, 0xF0 | val};
            default -> new int[] {CMD_NONE, 0};
        };
    }

    @Override
    protected void loadModFileInternal(RandomAccessInputStream inputStream) throws IOException {
        byte[] header = new byte[GDM_HEADER_SIZE];
        if (inputStream.read(header, 0, GDM_HEADER_SIZE) < GDM_HEADER_SIZE || !validateHeader(header)) {
            throw new IOException("Unsupported General Digital Music (GDM) MOD");
        }

        int numChannels = getNumChannels(header);
        int formatMinorVer = header[76] & 0xFF;
        int trackerMajorVer = header[79] & 0xFF;
        int masterVol = header[113] & 0xFF;
        int tempo = header[114] & 0xFF;
        int bpm = header[115] & 0xFF;
        int originalFormat = readU16LE(header, 116);
        long orderOffset = readU32LE(header, 118);
        int lastOrder = header[122] & 0xFF;
        long patternOffset = readU32LE(header, 123);
        int lastPattern = header[127] & 0xFF;
        long sampleHeaderOffset = readU32LE(header, 128);
        long sampleDataOffset = readU32LE(header, 132);
        int lastSample = header[136] & 0xFF;
        long messageTextOffset = readU32LE(header, 137);
        long messageTextLength = readU32LE(header, 141);

        // Initialize globals (converted internally to IT format)
        setModType(ModConstants.MODTYPE_IT);
        setModID("GDM");
        setNChannels(numChannels);
        setTrackerName("BWSB 2GDM " + trackerMajorVer + '.' + formatMinorVer + " (" + GDM_ORIGIN_FORMAT[originalFormat] + ")");
        setSongName(readNullTerminated(header, 4, 32));
        String artist = readNullTerminated(header, 36, 32);
        if (!artist.isEmpty() && !"Unknown".equals(artist)) {
            this.author = artist;
        }

        setBaseVolume(Math.min(masterVol * 2, ModConstants.MAXGLOBALVOLUME));
        setTempo(tempo);
        setBPMSpeed(bpm);
        setSongRestart(0);
        int preAmp = ModConstants.MAX_MIXING_PREAMP / numChannels;
        setMixingPreAmp((preAmp < ModConstants.MIN_MIXING_PREAMP) ? ModConstants.MIN_MIXING_PREAMP : Math.min(preAmp, 0x80));
        songFlags = ModConstants.SONG_ISSTEREO;

        // Read channel pan map (0..15 = panning, 16 = surround, 255 = unused)
        usePanningValues = true;
        panningValue = new int[numChannels];
        for (int i = 0; i < numChannels; i++) {
            int pan = header[81 + i] & 0xFF;
            if (pan < 16) {
                panningValue[i] = Math.min((pan * 16) + 8, 256);
            } else if (pan == 16) {
                panningValue[i] = ModConstants.CHANNEL_IS_SURROUND;
            } else {
                panningValue[i] = ModConstants.PANNING_CENTER;
            }
        }

        // Read order list
        int numOrders = lastOrder + 1;
        allocArrangement(numOrders);
        setSongLength(numOrders);
        int[] arrangement = getArrangement();
        if (orderOffset < inputStream.getLength()) {
            inputStream.seek(orderOffset);
            for (int i = 0; i < numOrders && inputStream.getFilePointer() < inputStream.getLength(); i++) {
                int ord = inputStream.read();
                if (ord == 0xFF) {
                    arrangement[i] = ModConstants.INVALID_PAT_INDEX;
                } else if (ord == 0xFE) {
                    arrangement[i] = ModConstants.IGNORE_PAT_INDEX;
                } else {
                    arrangement[i] = ord;
                }
            }
        }

        // Read sample headers (62 bytes each)
        if (sampleHeaderOffset >= inputStream.getLength()) {
            throw new IOException("Invalid sample header offset in GDM MOD");
        }
        inputStream.seek(sampleHeaderOffset);
        int numSamples = lastSample + 1;
        setNSamples(numSamples);
        setNInstruments(0);
        InstrumentsContainer instrumentContainer = new InstrumentsContainer(this, 0, numSamples);
        setInstrumentContainer(instrumentContainer);

        byte[] smpBuf = new byte[62];
        for (int smp = 0; smp < numSamples; smp++) {
            Sample current = new Sample();
            if (inputStream.read(smpBuf, 0, 62) < 62) {
                instrumentContainer.setSample(smp, current);
                break;
            }

            current.name = readNullTerminated(smpBuf, 0, 32);
            current.dosFileName = readNullTerminated(smpBuf, 32, 12);
            // smpBuf[44] is emsHandle (unused)
            long length = readU32LE(smpBuf, 45);
            long loopBegin = readU32LE(smpBuf, 49);
            long loopEnd = readU32LE(smpBuf, 53);
            int smpFlags = smpBuf[57] & 0xFF;
            int c4Hertz = readU16LE(smpBuf, 58);
            int vol = smpBuf[60] & 0xFF;
            int pan = smpBuf[61] & 0xFF;

            current.baseFrequency = (c4Hertz == 0) ? ModConstants.BASEFREQUENCY : Math.max(c4Hertz, 256);
            current.globalVolume = ModConstants.MAXSAMPLEVOLUME;
            current.isStereo = false;
            current.fineTune = 0;
            current.transpose = 0;

            int smType = ModConstants.SM_PCMU;
            if ((smpFlags & SMP_16BIT) != 0) {
                smType |= ModConstants.SM_16BIT;
                current.sampleLength = (int) (length / 2);
                current.byteLength = (int) length;
            } else {
                current.sampleLength = (int) length;
                current.byteLength = (int) length;
            }
            current.sampleType = smType;

            current.loopStart = (int) loopBegin;
            current.loopStop = (loopEnd > 0) ? (int) (loopEnd - 1) : 0;
            current.loopLength = Math.max(0, current.loopStop - current.loopStart);
            current.loopType = ((smpFlags & SMP_LOOP) != 0) ? ModConstants.LOOP_ON : 0;

            current.sustainLoopStart = 0;
            current.sustainLoopStop = 0;
            current.sustainLoopLength = 0;

            if ((smpFlags & SMP_VOLUME) != 0 && vol != 0xFF) {
                current.volume = Math.min(vol, ModConstants.MAXSAMPLEVOLUME);
            } else {
                current.volume = ModConstants.MAXSAMPLEVOLUME;
            }

            if ((smpFlags & SMP_PANNING) != 0) {
                current.setPanning = true;
                current.defaultPanning = (pan > 15) ? ModConstants.PANNING_CENTER : Math.min((pan * 16) + 8, 256);
            } else {
                current.setPanning = false;
                current.defaultPanning = ModConstants.PANNING_CENTER;
            }

            instrumentContainer.setSample(smp, current);
        }

        // Read sample data (unsigned PCM, mono, little-endian, 8-bit or 16-bit)
        if (sampleDataOffset < inputStream.getLength()) {
            inputStream.seek(sampleDataOffset);
            for (int smp = 0; smp < numSamples; smp++) {
                Sample current = instrumentContainer.getSample(smp);
                if (current != null && current.sampleLength > 0) {
                    readSampleData(current, inputStream);
                }
            }
        }

        // Read patterns
        int numPatterns = lastPattern + 1;
        setNPattern(numPatterns);
        PatternContainer patternContainer = new PatternContainer(this, numPatterns, 64, numChannels);
        setPatternContainer(patternContainer);
        for (int pat = 0; pat < numPatterns; pat++) {
            for (int r = 0; r < 64; r++) {
                for (int c = 0; c < numChannels; c++) {
                    patternContainer.createPatternElement(pat, r, c);
                }
            }
        }

        boolean onlyAmigaNotes = true;
        if (patternOffset < inputStream.getLength()) {
            inputStream.seek(patternOffset);
            for (int pat = 0; pat < numPatterns && inputStream.getFilePointer() + 2 <= inputStream.getLength(); pat++) {
                int patternLength = inputStream.readIntelUnsignedWord();
                if (patternLength <= 2) {
                    continue;
                }
                long chunkEnd = Math.min(inputStream.getFilePointer() + (patternLength - 2), inputStream.getLength());
                Pattern pattern = patternContainer.getPattern(pat);

                for (int row = 0; row < 64 && inputStream.getFilePointer() < chunkEnd; row++) {
                    while (inputStream.getFilePointer() < chunkEnd) {
                        int channelByte = inputStream.read();
                        if (channelByte == ROW_DONE) {
                            break;
                        }
                        int channel = channelByte & CHANNEL_MASK;
                        if (channel >= numChannels) {
                            break;
                        }
                        PatternElement pe = pattern.getPatternElement(row, channel);

                        if ((channelByte & NOTE_FLAG) != 0 && inputStream.getFilePointer() + 2 <= chunkEnd) {
                            int note = inputStream.read();
                            int instr = inputStream.read();
                            if (note != 0) {
                                int n = (note & 0x7F) - 1;
                                int rawNote = (n & 0x0F) + 12 * (n >> 4) + 12;
                                int noteIndex = rawNote + ModConstants.NOTE_MIN;
                                pe.setNoteIndex(noteIndex);
                                pe.setPeriod((rawNote >= 0 && rawNote < ModConstants.noteValues.length) ? ModConstants.noteValues[rawNote] : 1);
                                if (noteIndex < 37 || noteIndex > 72) {
                                    onlyAmigaNotes = false;
                                }
                            }
                            pe.setInstrument(instr);
                        }

                        if ((channelByte & EFFECT_FLAG) != 0) {
                            pe.setEffect(CMD_NONE);
                            pe.setEffectOp(0);
                            pe.setVolumeEffect(VOLCMD_NONE);
                            pe.setVolumeEffectOp(0);

                            while (inputStream.getFilePointer() + 2 <= chunkEnd) {
                                int oldCmd = pe.getEffect();
                                int oldParam = pe.getEffectOp();

                                int effByte = inputStream.read();
                                int param = inputStream.read();

                                int commandIdx = effByte & EFFECT_MASK;
                                int mappedCmd = (commandIdx < GDM_EFF_TRANS.length) ? GDM_EFF_TRANS[commandIdx] : CMD_NONE;

                                switch (mappedCmd) {
                                    case CMD_PORTAMENTOUP:
                                    case CMD_PORTAMENTODOWN:
                                        if (param >= 0xE0 && originalFormat != 1) {
                                            param = 0xDF; // Don't spill into fine slide territory
                                        }
                                        pe.setEffect(mappedCmd);
                                        pe.setEffectOp(param);
                                        break;

                                    case CMD_TONEPORTAVOL:
                                    case CMD_VIBRATOVOL:
                                        if ((param & 0xF0) != 0) {
                                            param &= 0xF0;
                                        }
                                        pe.setEffect(mappedCmd);
                                        pe.setEffectOp(param);
                                        break;

                                    case CMD_VOLUME:
                                        pe.setVolumeEffect(VOLCMD_VOLUME);
                                        pe.setVolumeEffectOp(Math.min(param, 64));
                                        // Preserve previous command if there was one
                                        pe.setEffect(oldCmd);
                                        pe.setEffectOp(oldParam);
                                        break;

                                    case CMD_MODCMDEX: {
                                        int[] s3mEff = extendedMODtoS3MEffect(param);
                                        pe.setEffect(s3mEff[0]);
                                        pe.setEffectOp(s3mEff[1]);
                                        break;
                                    }

                                    case CMD_S3MCMDEX:
                                        if (param == 0x01) {
                                            // Surround
                                            pe.setEffect(CMD_S3MCMDEX);
                                            pe.setEffectOp(0x91);
                                        } else if ((param & 0xF0) == 0x80) {
                                            // 4-bit panning -> move to volume column if free
                                            if (pe.getVolumeEffect() == VOLCMD_NONE) {
                                                pe.setVolumeEffect(VOLCMD_PANNING);
                                                pe.setVolumeEffectOp(((param & 0x0F) * 64 + 8) / 15);
                                                pe.setEffect(oldCmd);
                                                pe.setEffectOp(oldParam);
                                            } else {
                                                pe.setEffect(CMD_S3MCMDEX);
                                                pe.setEffectOp(param);
                                            }
                                        } else {
                                            pe.setEffect(CMD_NONE);
                                            pe.setEffectOp(0);
                                        }
                                        break;

                                    default:
                                        pe.setEffect(mappedCmd);
                                        pe.setEffectOp(param);
                                        break;
                                }

                                if ((effByte & EFFECT_MORE) == 0) {
                                    break;
                                }
                            }
                        }
                    }
                }
                inputStream.seek(chunkEnd);
            }
        }

        if (originalFormat == 1 && numChannels == 4 && onlyAmigaNotes) {
            songFlags |= ModConstants.SONG_AMIGALIMITS;
        }

        // Read song comments
        if (messageTextLength > 0 && messageTextOffset < inputStream.getLength()) {
            inputStream.seek(messageTextOffset);
            int toRead = (int) Math.min(messageTextLength, inputStream.getLength() - messageTextOffset);
            byte[] msgBuf = new byte[toRead];
            int read = inputStream.read(msgBuf, 0, toRead);
            if (read > 0) {
                songMessage = new String(msgBuf, 0, read, StandardCharsets.ISO_8859_1);
            }
        }

        removeEndOfArrangement();
    }
}
