/*
 * @(#) Composer669Mod.java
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
import java.util.Arrays;

import de.quippy.javamod.io.ModfileInputStream;
import de.quippy.javamod.io.RandomAccessInputStream;
import de.quippy.javamod.multimedia.mod.ModConstants;
import de.quippy.javamod.multimedia.mod.loader.instrument.InstrumentsContainer;
import de.quippy.javamod.multimedia.mod.loader.instrument.Sample;
import de.quippy.javamod.multimedia.mod.loader.pattern.Pattern;
import de.quippy.javamod.multimedia.mod.loader.pattern.PatternContainer;
import de.quippy.javamod.multimedia.mod.loader.pattern.PatternElement;
import de.quippy.javamod.multimedia.mod.loader.pattern.PatternRow;
import de.quippy.javamod.multimedia.mod.midi.MidiMacros;
import de.quippy.javamod.multimedia.mod.mixer.BasicModMixer;
import de.quippy.javamod.multimedia.mod.mixer.ScreamTrackerMixer;


/**
 * Composer 669 / UNIS 669 module loader, ported from OpenMPT's Load_669.cpp.
 * <p>
 * 669 modules are converted internally to S3M format.
 */
public class Composer669Mod extends ScreamTrackerMod {

    private static final String[] MODFILEEXTENSION = {
            "669"
    };

    private static final int HEADER_SIZE = 497;
    private static final int SAMPLE_HEADER_SIZE = 25;
    private static final int PATTERN_DATA_SIZE = 64 * 8 * 3; // 1536 bytes
    private static final long MAX_SAMPLE_LENGTH = 0x4000000L;

    // S3M effect command codes used in JavaMod's PatternElementIT / ScreamTrackerMixer
    private static final int CMD_NONE = 0x00;
    private static final int CMD_SPEED = 0x01;
    private static final int CMD_PATTERNBREAK = 0x03;
    private static final int CMD_PORTAMENTODOWN = 0x05;
    private static final int CMD_PORTAMENTOUP = 0x06;
    private static final int CMD_TONEPORTAMENTO = 0x07;
    private static final int CMD_VIBRATO = 0x08;
    private static final int CMD_PANNINGSLIDE = 0x10;
    private static final int CMD_RETRIG = 0x11;
    private static final int CMD_S3MCMDEX = 0x13;

    private static final int VOLCMD_VOLUME = 0x01;

    private static final int[] EFF_TRANS = {
            CMD_PORTAMENTOUP,    // A - Slide up (param * 80) Hz on every tick
            CMD_PORTAMENTODOWN,  // B - Slide down (param * 80) Hz on every tick
            CMD_TONEPORTAMENTO,  // C - Slide to note by (param * 40) Hz on every tick
            CMD_S3MCMDEX,        // D - Frequency adjust
            CMD_VIBRATO,         // E - Frequency vibrato
            CMD_SPEED,           // F - Set ticks per row
            CMD_PANNINGSLIDE,    // G - Extended UNIS 669 balance slide
            CMD_RETRIG           // H - Extended UNIS 669 slot retrig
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
        return ModConstants.STM_S3M_TABLE;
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

    /**
     * Validates a raw 497-byte 669 file header, matching OpenMPT's ValidateHeader.
     */
    private static boolean validateHeader(byte[] header) {
        if (header == null || header.length < HEADER_SIZE) {
            return false;
        }
        boolean isIf = (header[0] == 'i' && header[1] == 'f');
        boolean isJn = (header[0] == 'J' && header[1] == 'N');
        if (!isIf && !isJn) {
            return false;
        }

        int samples = header[110] & 0xFF;
        int patterns = header[111] & 0xFF;
        int restartPos = header[112] & 0xFF;
        if (samples > 64 || restartPos >= 128 || patterns > 128) {
            return false;
        }

        int invalidCharCount = 0;
        for (int i = 2; i < 110; i++) {
            int c = header[i] & 0xFF;
            if (c > 0 && c <= 31 && ++invalidCharCount > 40) {
                return false;
            }
        }

        for (int i = 0; i < 128; i++) {
            int order = header[113 + i] & 0xFF;
            int tempo = header[241 + i] & 0xFF;
            int brk = header[369 + i] & 0xFF;
            if (order >= 128 && order < 0xFE) {
                return false;
            }
            if (order < 128 && tempo == 0) {
                return false;
            }
            if (tempo > 15) {
                return false;
            }
            if (brk >= 64) {
                return false;
            }
        }

        return true;
    }

    private static long getHeaderMinimumAdditionalSize(byte[] header) {
        int samples = header[110] & 0xFF;
        int patterns = header[111] & 0xFF;
        return (samples * (long) SAMPLE_HEADER_SIZE) + (patterns * (long) PATTERN_DATA_SIZE);
    }

    private static String trimSpacePadded(String s) {
        if (s == null) return "";
        int end = s.length();
        while (end > 0 && (s.charAt(end - 1) == ' ' || s.charAt(end - 1) == '\0')) {
            end--;
        }
        return s.substring(0, end);
    }

    private static String readNullTerminated(byte[] buf, int off, int len) {
        int end = off;
        int max = off + len;
        while (end < max && buf[end] != 0) {
            end++;
        }
        return new String(buf, off, end - off, StandardCharsets.ISO_8859_1);
    }

    @Override
    public boolean checkLoadingPossible(ModfileInputStream inputStream) throws IOException {
        if (inputStream.getLength() < HEADER_SIZE) {
            return false;
        }
        byte[] header = new byte[HEADER_SIZE];
        int read = inputStream.read(header, 0, HEADER_SIZE);
        inputStream.seek(0);
        if (read < HEADER_SIZE || !validateHeader(header)) {
            return false;
        }
        return inputStream.getLength() >= HEADER_SIZE + getHeaderMinimumAdditionalSize(header);
    }

    /**
     * 497 bytes (full 669 header validated to avoid false positives on "if" magic)
     */
    @Override
    public boolean checkLoadingPossible(InputStream inputStream) throws IOException {
        DataInput di = new DataInputStream(inputStream);
        byte[] header = new byte[HEADER_SIZE];
        di.readFully(header);
        return validateHeader(header);
    }

    /**
     * Writes an effect to the first free channel on {@code startRow}, retrying subsequent rows if needed.
     */
    private static void writeEffect(Pattern pattern, int startRow, int cmd, int param) {
        int rowCount = pattern.getRowCount();
        for (int row = startRow; row < rowCount; row++) {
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

    @Override
    protected void loadModFileInternal(RandomAccessInputStream inputStream) throws IOException {
        byte[] header = new byte[HEADER_SIZE];
        int read = inputStream.read(header, 0, HEADER_SIZE);
        if (read < HEADER_SIZE || !validateHeader(header)) {
            throw new IOException("Unsupported Composer 669 MOD");
        }
        if (inputStream.getLength() - inputStream.getFilePointer() < getHeaderMinimumAdditionalSize(header)) {
            throw new IOException("Truncated Composer 669 MOD");
        }

        boolean isExtended = (header[0] == 'J' && header[1] == 'N');
        int numSamples = header[110] & 0xFF;
        int numPatterns = header[111] & 0xFF;
        int restartPos = header[112] & 0xFF;

        // Initialize globals (converted internally to S3M format)
        setModType(ModConstants.MODTYPE_S3M);
        setModID("669");
        setTrackerName(isExtended ? "UNIS 669" : "Composer 669");
        setNChannels(8);
        setTempo(4);
        setBPMSpeed(78);
        setBaseVolume(ModConstants.MAXGLOBALVOLUME);
        int preAmp = ModConstants.MAX_MIXING_PREAMP / 8;
        setMixingPreAmp((preAmp < ModConstants.MIN_MIXING_PREAMP) ? ModConstants.MIN_MIXING_PREAMP : Math.min(preAmp, 0x80));
        songFlags = ModConstants.SONG_ISSTEREO;

        // Song title (first 36-char line of message) and 3-line song message (108 bytes total)
        String line1 = trimSpacePadded(new String(header, 2, 36, StandardCharsets.ISO_8859_1));
        String line2 = trimSpacePadded(new String(header, 38, 36, StandardCharsets.ISO_8859_1));
        String line3 = trimSpacePadded(new String(header, 74, 36, StandardCharsets.ISO_8859_1));
        setSongName(line1);
        songMessage = line1 + '\n' + line2 + '\n' + line3;

        // Read sample headers (25 bytes each)
        setNSamples(numSamples);
        setNInstruments(0);
        InstrumentsContainer instrumentContainer = new InstrumentsContainer(this, 0, numSamples);
        setInstrumentContainer(instrumentContainer);

        byte[] smpNameBuf = new byte[13];
        for (int smp = 0; smp < numSamples; smp++) {
            inputStream.read(smpNameBuf, 0, 13);
            long length = Integer.toUnsignedLong(inputStream.readIntelDWord());
            long loopStart = Integer.toUnsignedLong(inputStream.readIntelDWord());
            long loopEnd = Integer.toUnsignedLong(inputStream.readIntelDWord());

            // Since 669 files have very unfortunate magic bytes ("if") and can
            // hardly be validated, reject any file with far too big samples.
            if (length >= MAX_SAMPLE_LENGTH) {
                throw new IOException("Invalid sample length in Composer 669 MOD: " + length);
            }

            Sample current = new Sample();
            String filename = readNullTerminated(smpNameBuf, 0, 13);
            current.name = filename;
            current.dosFileName = filename;
            current.baseFrequency = ModConstants.BASEFREQUENCY;
            current.sampleLength = (int) length;
            current.byteLength = (int) length;
            current.volume = ModConstants.MAXSAMPLEVOLUME;
            current.globalVolume = ModConstants.MAXSAMPLEVOLUME;
            current.isStereo = false;
            current.fineTune = 0;
            current.transpose = 0;
            current.setPanning = false;
            current.defaultPanning = 128;

            current.loopStart = (int) loopStart;
            current.loopStop = (int) loopEnd;
            current.loopType = 0;
            if (loopEnd > length && loopStart == 0) {
                current.loopStop = 0;
            } else if (loopEnd != 0) {
                current.loopType = ModConstants.LOOP_ON;
            }
            current.loopLength = Math.max(0, current.loopStop - current.loopStart);

            current.sustainLoopStart = 0;
            current.sustainLoopStop = 0;
            current.sustainLoopLength = 0;

            current.sampleType = ModConstants.SM_PCMU;

            instrumentContainer.setSample(smp, current);
        }

        // Reading orders (128 bytes)
        allocArrangement(128);
        setSongLength(128);
        int[] arrangement = getArrangement();
        for (int i = 0; i < 128; i++) {
            int ord = header[113 + i] & 0xFF;
            if (ord == 0xFF) {
                arrangement[i] = ModConstants.INVALID_PAT_INDEX;
            } else if (ord == 0xFE) {
                arrangement[i] = ModConstants.IGNORE_PAT_INDEX;
            } else {
                arrangement[i] = ord;
            }
        }
        if (arrangement[restartPos] < numPatterns) {
            setSongRestart(restartPos);
        } else {
            setSongRestart(0);
        }

        // Set up panning (8 channels)
        usePanningValues = true;
        panningValue = new int[8];
        for (int chn = 0; chn < 8; chn++) {
            panningValue[chn] = ((chn & 1) != 0) ? 0xD0 : 0x30;
        }

        // Reading patterns (64 rows x 8 channels x 3 bytes each)
        setNPattern(numPatterns);
        PatternContainer patternContainer = new PatternContainer(this, numPatterns, 64, 8);
        setPatternContainer(patternContainer);

        int[] effect = new int[8];
        for (int pat = 0; pat < numPatterns; pat++) {
            Pattern pattern = patternContainer.getPattern(pat);
            Arrays.fill(effect, 0xFF);

            for (int row = 0; row < 64; row++) {
                for (int chn = 0; chn < 8; chn++) {
                    PatternElement pe = patternContainer.createPatternElement(pat, row, chn);

                    int noteInstr = inputStream.read();
                    int instrVol = inputStream.read();
                    int effParam = inputStream.read();

                    int note = noteInstr >> 2;
                    int instr = ((noteInstr & 0x03) << 4) | (instrVol >> 4);
                    int vol = instrVol & 0x0F;
                    boolean hasNote = false;

                    if (noteInstr < 0xFE) {
                        int rawNote = note + 36; // 0-based C-3..
                        int noteIndex = rawNote + ModConstants.NOTE_MIN;
                        int period = (rawNote < ModConstants.noteValues.length) ? ModConstants.noteValues[rawNote] : 1;
                        pe.setNoteIndex(noteIndex);
                        pe.setPeriod(period);
                        pe.setInstrument(instr + 1);
                        effect[chn] = 0xFF;
                        hasNote = true;
                    }
                    if (noteInstr <= 0xFE) {
                        pe.setVolumeEffect(VOLCMD_VOLUME);
                        pe.setVolumeEffectOp((vol * 64 + 8) / 15);
                    }

                    if (effParam != 0xFF) {
                        effect[chn] = effParam;
                    }
                    if (effect[chn] == 0xFF) {
                        continue;
                    }

                    int command = effect[chn] >> 4;
                    if (command >= EFF_TRANS.length) {
                        continue;
                    }

                    int mappedCmd = EFF_TRANS[command];
                    int param = effect[chn] & 0x0F;

                    // Currently not implemented as auto-slides
                    if (mappedCmd != CMD_PANNINGSLIDE) {
                        effect[chn] = 0xFF;
                    }

                    // Fix some commands
                    switch (command) {
                        case 3:
                            // D - frequency adjust (approximated as fine porta up in S3M)
                            mappedCmd = CMD_PORTAMENTOUP;
                            param |= 0xF0;
                            break;
                        case 4:
                            // E - frequency vibrato
                            param |= (param << 4);
                            break;
                        case 5:
                            // F - set tempo (ticks per row)
                            break;
                        case 6:
                            // G - subcommands (extended UNIS 669 balance slide)
                            if (param == 0) {
                                param = 0x4F; // balance fine slide left
                            } else if (param == 1) {
                                param = 0xF4; // balance fine slide right
                            } else {
                                mappedCmd = CMD_NONE;
                                param = 0;
                            }
                            break;
                        case 7:
                            // H - slot retrig (UNIS 669 only, requires note)
                            if (!hasNote || !isExtended) {
                                mappedCmd = CMD_NONE;
                                param = 0;
                            }
                            break;
                        default:
                            break;
                    }

                    if (mappedCmd != CMD_NONE) {
                        pe.setEffect(mappedCmd);
                        pe.setEffectOp(param);
                    }
                }
            }

            // Write pattern break
            int brk = header[369 + pat] & 0xFF;
            if (brk < 63) {
                writeEffect(pattern, brk, CMD_PATTERNBREAK, 0);
            }
            // Write pattern speed
            int patTempo = header[241 + pat] & 0xFF;
            writeEffect(pattern, 0, CMD_SPEED, patTempo);
        }

        // Read sample data (8-bit unsigned mono PCM)
        for (int smp = 0; smp < numSamples; smp++) {
            Sample current = instrumentContainer.getSample(smp);
            readSampleData(current, inputStream);
        }

        removeEndOfArrangement();
    }
}
