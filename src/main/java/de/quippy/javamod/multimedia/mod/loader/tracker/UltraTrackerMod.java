/*
 * @(#) UltraTrackerMod.java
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
import de.quippy.javamod.multimedia.mod.loader.pattern.PatternRow;
import de.quippy.javamod.multimedia.mod.midi.MidiMacros;
import de.quippy.javamod.multimedia.mod.mixer.BasicModMixer;
import de.quippy.javamod.multimedia.mod.mixer.ScreamTrackerMixer;


/**
 * UltraTracker (ULT) module loader, ported from OpenMPT's Load_ult.cpp.
 * <p>
 * ULT modules are converted internally to IT format, matching OpenMPT.
 */
public class UltraTrackerMod extends ScreamTrackerMod {

    private static final String[] MODFILEEXTENSION = {
            "ult"
    };

    private static final String ULT_SIGNATURE = "MAS_UTrack_V00";
    private static final String[] ULT_VERSIONS = {
            "<1.4", "1.4", "1.5", "1.6"
    };

    private static final int MAX_CHANNELS = 127;

    // ULT sample flags
    private static final int ULT_16BIT = 4;
    private static final int ULT_LOOP = 8;
    private static final int ULT_PINGPONGLOOP = 16;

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
    private static final int CMD_ARPEGGIO = 0x0A;
    private static final int CMD_VIBRATOVOL = 0x0B;
    private static final int CMD_TONEPORTAVOL = 0x0C;
    private static final int CMD_OFFSET = 0x0F;
    private static final int CMD_RETRIG = 0x11;
    private static final int CMD_TREMOLO = 0x12;
    private static final int CMD_S3MCMDEX = 0x13;
    private static final int CMD_TEMPO = 0x14;
    private static final int CMD_PANNING8 = 0x18;
    // Internal sentinel commands resolved before writing to PatternElementIT
    private static final int CMD_VOLUME8 = 0x100;
    private static final int CMD_KEYOFF = 0x101;

    // IT volume column command codes used in JavaMod's PatternElementIT / ScreamTrackerMixer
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

    // Effect translation table for ULT commands 0x0..0xF
    private static final int[] ULT_EFF_TRANS = {
            CMD_ARPEGGIO,
            CMD_PORTAMENTOUP,
            CMD_PORTAMENTODOWN,
            CMD_TONEPORTAMENTO,
            CMD_VIBRATO,
            CMD_NONE,
            CMD_NONE,
            CMD_TREMOLO,
            CMD_NONE,
            CMD_OFFSET,
            CMD_VOLUMESLIDE,
            CMD_PANNING8,
            CMD_VOLUME8,
            CMD_PATTERNBREAK,
            CMD_NONE, // extended effects, processed separately
            CMD_SPEED
    };

    // Effect weights, sorted from lowest to highest weight (from OpenMPT ModCommand::GetEffectWeight)
    private static final int[] EFFECT_WEIGHTS = {
            CMD_NONE,
            CMD_KEYOFF,
            CMD_TREMOLO,
            CMD_VIBRATO,
            CMD_S3MCMDEX,
            CMD_PANNING8,
            CMD_PORTAMENTOUP,
            CMD_PORTAMENTODOWN,
            CMD_VOLUMESLIDE,
            CMD_VIBRATOVOL,
            CMD_VOLUME8,
            CMD_OFFSET,
            CMD_RETRIG,
            CMD_ARPEGGIO,
            CMD_TONEPORTAMENTO,
            CMD_TONEPORTAVOL,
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
        String sig = inputStream.readString(14);
        int ver = inputStream.read();
        inputStream.seek(0);
        return ULT_SIGNATURE.equals(sig) && ver >= '1' && ver <= '4';
    }

    /**
     * 15 bytes ("MAS_UTrack_V00" + version '1'..'4')
     */
    @Override
    public boolean checkLoadingPossible(InputStream inputStream) throws IOException {
        DataInput di = new DataInputStream(inputStream);
        byte[] buf = new byte[15];
        di.readFully(buf);
        String sig = new String(buf, 0, 14, StandardCharsets.ISO_8859_1);
        int ver = buf[14] & 0xFF;
        return ULT_SIGNATURE.equals(sig) && ver >= '1' && ver <= '4';
    }

    /**
     * Trims trailing spaces and NUL characters from space-padded strings.
     */
    private static String trimSpacePadded(String s) {
        if (s == null) return "";
        int end = s.length();
        while (end > 0 && (s.charAt(end - 1) == ' ' || s.charAt(end - 1) == '\0')) {
            end--;
        }
        return s.substring(0, end);
    }

    private static int getEffectWeight(int cmd) {
        for (int i = 0; i < EFFECT_WEIGHTS.length; i++) {
            if (EFFECT_WEIGHTS[i] == cmd) {
                return i;
            }
        }
        return 0;
    }

    private static boolean isGlobalCommand(int command, int param) {
        return switch (command) {
            case CMD_POSITIONJUMP, CMD_PATTERNBREAK, CMD_SPEED, CMD_TEMPO -> true;
            case CMD_S3MCMDEX -> switch (param & 0xF0) {
                case 0x60, 0x90, 0xB0, 0xE0 -> true;
                default -> false;
            };
            default -> false;
        };
    }

    /**
     * Translates a single ULT command/param pair into an IT command/param pair.
     *
     * @return int[2] { effect, param }
     */
    private static int[] translateULTCommands(int e, int param, int ultVersion) {
        int effNibble = e & 0x0F;
        int effect = ULT_EFF_TRANS[effNibble];
        param &= 0xFF;

        switch (effNibble) {
            case 0x00:
                if (param == 0 || ultVersion < '3') {
                    effect = CMD_NONE;
                }
                break;
            case 0x05:
                // play backwards
                if ((param & 0x0F) == 0x02 || (param & 0xF0) == 0x20) {
                    effect = CMD_S3MCMDEX;
                    param = 0x9F;
                }
                if (((param & 0x0F) == 0x0C || (param & 0xF0) == 0xC0) && ultVersion >= '3') {
                    effect = CMD_KEYOFF;
                    param = 0;
                }
                break;
            case 0x07:
                if (ultVersion < '4') {
                    effect = CMD_NONE;
                }
                break;
            case 0x0A:
                if ((param & 0xF0) != 0) {
                    param &= 0xF0;
                }
                break;
            case 0x0B:
                param = (param & 0x0F) * 0x11;
                break;
            case 0x0D: // pattern break
                param = (10 * (param >> 4) + (param & 0x0F)) & 0xFF;
                break;
            case 0x0E: // special
                switch (param >> 4) {
                    case 0x01:
                        effect = CMD_PORTAMENTOUP;
                        param = 0xF0 | (param & 0x0F);
                        break;
                    case 0x02:
                        effect = CMD_PORTAMENTODOWN;
                        param = 0xF0 | (param & 0x0F);
                        break;
                    case 0x08:
                        if (ultVersion >= '4') {
                            effect = CMD_S3MCMDEX;
                            param = 0x60 | (param & 0x0F);
                        }
                        break;
                    case 0x09:
                        effect = CMD_RETRIG;
                        param &= 0x0F;
                        break;
                    case 0x0A:
                        effect = CMD_VOLUMESLIDE;
                        param = ((param & 0x0F) << 4) | 0x0F;
                        break;
                    case 0x0B:
                        effect = CMD_VOLUMESLIDE;
                        param = 0xF0 | (param & 0x0F);
                        break;
                    case 0x0C:
                    case 0x0D:
                        effect = CMD_S3MCMDEX;
                        break;
                    default:
                        break;
                }
                break;
            case 0x0F:
                if (param > 0x2F) {
                    effect = CMD_TEMPO;
                }
                break;
            default:
                break;
        }
        return new int[] {effect, param};
    }

    /**
     * Tries to convert an effect column command into a volume column command.
     *
     * @return int[2] { volCmd, volParam }
     */
    private static int[] convertToVolCommand(int effect, int param, boolean force) {
        switch (effect) {
            case CMD_NONE:
                break;
            case CMD_VOLUME8:
                if (!force && (param & 3) != 0) {
                    break;
                }
                return new int[] {VOLCMD_VOLUME, Math.min((param + 3) / 4, 64)};
            case CMD_PORTAMENTOUP:
                if (!force && ((param & 3) != 0 || param >= 0xE0)) {
                    break;
                }
                return new int[] {VOLCMD_PORTAUP, param / 4};
            case CMD_PORTAMENTODOWN:
                if (!force && ((param & 3) != 0 || param >= 0xE0)) {
                    break;
                }
                return new int[] {VOLCMD_PORTADOWN, param / 4};
            case CMD_TONEPORTAMENTO:
                if (param >= 0xF0) {
                    return new int[] {VOLCMD_TONEPORTAMENTO, 9};
                }
                for (int n = 0; n < ModConstants.IT_VolColumnPortaNoteSpeedTranslation.length; n++) {
                    if (force
                            ? (param <= ModConstants.IT_VolColumnPortaNoteSpeedTranslation[n])
                            : (param == ModConstants.IT_VolColumnPortaNoteSpeedTranslation[n])) {
                        return new int[] {VOLCMD_TONEPORTAMENTO, n};
                    }
                }
                break;
            case CMD_VIBRATO:
                if (force) {
                    param = Math.min(param & 0x0F, 9);
                } else if ((param & 0x0F) > 9 || (param & 0xF0) != 0) {
                    break;
                }
                return new int[] {VOLCMD_VIBRATODEPTH, param & 0x0F};
            case CMD_PANNING8:
                return new int[] {VOLCMD_PANNING, (param == 255) ? 64 : (param / 4)};
            case CMD_VOLUMESLIDE:
                if (param == 0) {
                    break;
                }
                if ((param & 0x0F) == 0) {
                    return new int[] {VOLCMD_VOLSLIDEUP, param >> 4};
                } else if ((param & 0xF0) == 0) {
                    return new int[] {VOLCMD_VOLSLIDEDOWN, param};
                } else if ((param & 0x0F) == 0x0F) {
                    return new int[] {VOLCMD_FINEVOLUP, param >> 4};
                } else if ((param & 0xF0) == 0xF0) {
                    return new int[] {VOLCMD_FINEVOLDOWN, param & 0x0F};
                }
                break;
            case CMD_S3MCMDEX:
                if ((param & 0xF0) == 0x80) {
                    return new int[] {VOLCMD_PANNING, ((param & 0x0F) << 2) + 2};
                }
                break;
            default:
                break;
        }
        return new int[] {VOLCMD_NONE, 0};
    }

    /**
     * Mutable container representing a decoded ULT pattern event.
     */
    private static final class ULTEvent {
        int noteIndex;
        int period;
        int instrument;
        int volumeEffect;
        int volumeEffectOp;
        int effect;
        int effectOp;
        int repeat;
        int lostCommand;
        int lostParam;

        void reset() {
            noteIndex = 0;
            period = 0;
            instrument = 0;
            volumeEffect = 0;
            volumeEffectOp = 0;
            effect = 0;
            effectOp = 0;
            repeat = 1;
            lostCommand = CMD_NONE;
            lostParam = 0;
        }

        void setEffectCommand(int cmd, int param) {
            if (cmd == CMD_VOLUME8) {
                // ScreamTrackerMixer has no 8-bit volume effect in the effect column;
                // promote to the volume column if free.
                if (this.volumeEffect == VOLCMD_NONE) {
                    this.volumeEffect = VOLCMD_VOLUME;
                    this.volumeEffectOp = Math.min((param + 3) / 4, 64);
                }
                this.effect = CMD_NONE;
                this.effectOp = 0;
            } else if (cmd == CMD_KEYOFF) {
                // ScreamTrackerMixer handles KeyOff via noteIndex == ModConstants.KEY_OFF.
                if (this.noteIndex == ModConstants.NO_NOTE) {
                    this.noteIndex = ModConstants.KEY_OFF;
                    this.period = ModConstants.KEY_OFF;
                }
                this.effect = CMD_NONE;
                this.effectOp = 0;
            } else {
                this.effect = cmd;
                this.effectOp = param & 0xFF;
            }
        }

        void copyTo(PatternElement pe) {
            pe.setNoteIndex(noteIndex);
            pe.setPeriod(period);
            pe.setInstrument(instrument);
            pe.setVolumeEffect(volumeEffect);
            pe.setVolumeEffectOp(volumeEffectOp);
            pe.setEffect(effect);
            pe.setEffectOp(effectOp);
        }
    }

    /**
     * Reads one ULT event (handling 0xFC RLE repeat and dual effect columns) into {@code ev}.
     */
    private static void readULTEvent(ULTEvent ev, RandomAccessInputStream inputStream, int ultVersion) throws IOException {
        ev.reset();

        int repeat = 1;
        int b = inputStream.read();
        if (b == 0xFC) { // repeat event
            repeat = inputStream.read();
            b = inputStream.read();
        }
        ev.repeat = repeat;

        if (b > 0 && b < 97) {
            int rawNote = b + 23; // 24..119 (0-based C-2..B-9)
            ev.noteIndex = rawNote + ModConstants.NOTE_MIN; // 25..120
            ev.period = (rawNote < ModConstants.noteValues.length) ? ModConstants.noteValues[rawNote] : 1;
        }

        int instr = inputStream.read();
        int cmd = inputStream.read();
        int para1 = inputStream.read();
        int para2 = inputStream.read();

        ev.instrument = instr;

        int[] c1 = translateULTCommands(cmd & 0x0F, para1, ultVersion);
        int[] c2 = translateULTCommands(cmd >> 4, para2, ultVersion);
        int cmd1 = c1[0], param1 = c1[1];
        int cmd2 = c2[0], param2 = c2[1];

        // sample offset -- this is even more special than digitrakker's
        if (cmd1 == CMD_OFFSET && cmd2 == CMD_OFFSET) {
            int offset = ((param2 << 8) | param1) >> 6;
            ev.setEffectCommand(CMD_OFFSET, offset & 0xFF);
            if (offset > 0xFF) {
                ev.volumeEffect = VOLCMD_OFFSET;
                ev.volumeEffectOp = (offset >> 8) & 0xFF;
            }
            return;
        } else if (cmd1 == CMD_OFFSET) {
            int offset = param1 * 4;
            param1 = Math.min(offset, 0xFF);
            if (offset > 0xFF && getEffectWeight(cmd2) < getEffectWeight(CMD_OFFSET)) {
                ev.setEffectCommand(CMD_OFFSET, offset & 0xFF);
                ev.volumeEffect = VOLCMD_OFFSET;
                ev.volumeEffectOp = (offset >> 8) & 0xFF;
                return;
            }
        } else if (cmd2 == CMD_OFFSET) {
            int offset = param2 * 4;
            param2 = Math.min(offset, 0xFF);
            if (offset > 0xFF && getEffectWeight(cmd1) < getEffectWeight(CMD_OFFSET)) {
                ev.setEffectCommand(CMD_OFFSET, offset & 0xFF);
                ev.volumeEffect = VOLCMD_OFFSET;
                ev.volumeEffectOp = (offset >> 8) & 0xFF;
                return;
            }
        } else if (cmd1 == cmd2) {
            // don't try to figure out how ultratracker does this, it's quite random
            cmd2 = CMD_NONE;
        }

        if (cmd2 == CMD_VOLUME8 || (cmd2 == CMD_NONE && cmd1 != CMD_VOLUME8)) {
            // swap commands
            int tmpCmd = cmd1; cmd1 = cmd2; cmd2 = tmpCmd;
            int tmpParam = param1; param1 = param2; param2 = tmpParam;
        }

        // Combine slide commands, if possible (OpenMPT ModCommand::CombineEffects(cmd2, param2, cmd1, param1))
        if (cmd2 == CMD_VOLUMESLIDE && (cmd1 == CMD_VIBRATO || cmd1 == CMD_TONEPORTAMENTO || cmd1 == CMD_TONEPORTAVOL) && param1 == 0) {
            cmd2 = (cmd1 == CMD_VIBRATO) ? CMD_VIBRATOVOL : CMD_TONEPORTAVOL;
            cmd1 = CMD_NONE;
        } else if (cmd1 == CMD_VOLUMESLIDE && (cmd2 == CMD_VIBRATO || cmd2 == CMD_TONEPORTAMENTO || cmd2 == CMD_TONEPORTAVOL) && param2 == 0) {
            cmd2 = (cmd2 == CMD_VIBRATO) ? CMD_VIBRATOVOL : CMD_TONEPORTAVOL;
            param2 = param1;
            cmd1 = CMD_NONE;
        }

        // FillInTwoCommands(cmd1, param1, cmd2, param2)
        fillInTwoCommands(ev, cmd1, param1, cmd2, param2);
    }

    private static void fillInTwoCommands(ULTEvent ev, int effect1, int param1, int effect2, int param2) {
        if (effect1 == effect2) {
            switch (effect1) {
                case CMD_ARPEGGIO:
                case CMD_PANNING8:
                case CMD_OFFSET:
                case CMD_POSITIONJUMP:
                case CMD_PATTERNBREAK:
                case CMD_SPEED:
                case CMD_TEMPO:
                case CMD_KEYOFF:
                case CMD_VOLUME8:
                    effect2 = CMD_NONE;
                    break;
                default:
                    break;
            }
        }

        for (int n = 0; n < 4; n++) {
            int[] volCmd = convertToVolCommand(effect1, param1, n > 1);
            if (effect1 == CMD_NONE || volCmd[0] != VOLCMD_NONE) {
                ev.volumeEffect = volCmd[0];
                ev.volumeEffectOp = volCmd[1];
                ev.setEffectCommand(effect2, param2);
                return;
            }
            int tmpEff = effect1; effect1 = effect2; effect2 = tmpEff;
            int tmpPar = param1; param1 = param2; param2 = tmpPar;
        }

        // Can only keep one command
        if (getEffectWeight(effect1) > getEffectWeight(effect2)) {
            int tmpEff = effect1; effect1 = effect2; effect2 = tmpEff;
            int tmpPar = param1; param1 = param2; param2 = tmpPar;
        }
        if (effect2 == CMD_OFFSET && param2 == 0) {
            ev.volumeEffect = VOLCMD_OFFSET;
            ev.volumeEffectOp = 0;
            ev.setEffectCommand(effect1, param1);
            return;
        }
        ev.volumeEffect = VOLCMD_NONE;
        ev.volumeEffectOp = 0;
        ev.setEffectCommand(effect2, param2);
        ev.lostCommand = effect1;
        ev.lostParam = param1;
    }

    /**
     * Writes an effect to the first free channel on {@code startRow}, retrying subsequent rows if needed.
     * Matches OpenMPT's {@code Pattern::WriteEffect(EffectWriter(...).Row(row).RetryNextRow())}.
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
        // Read 48-byte UltFileHeader
        String signature = inputStream.readString(14);
        int ultVersion = inputStream.read();
        if (!ULT_SIGNATURE.equals(signature) || ultVersion < '1' || ultVersion > '4') {
            throw new IOException("Unsupported UltraTracker MOD");
        }

        String rawSongName = inputStream.readString(32);
        int messageLength = inputStream.read();

        long minAdditionalSize = (messageLength * 32L) + 3L + 256L;
        if (inputStream.getLength() - inputStream.getFilePointer() < minAdditionalSize) {
            throw new IOException("Truncated UltraTracker MOD");
        }

        // Initialize globals (converted internally to IT format, matching OpenMPT)
        setModType(ModConstants.MODTYPE_IT);
        setModID("ULT");
        version = ultVersion;
        setSongName(trimSpacePadded(rawSongName));
        setTrackerName("UltraTracker " + ULT_VERSIONS[ultVersion - '1']);
        setTempo(6);
        setBPMSpeed(125);
        setSongRestart(0);
        setBaseVolume(ModConstants.MAXGLOBALVOLUME);
        songFlags = ModConstants.SONG_ISSTEREO | ModConstants.SONG_ITCOMPATMODE | ModConstants.SONG_ITOLDEFFECTS;

        // Read "messageLength" lines, each containing 32 characters
        if (messageLength > 0) {
            StringBuilder sb = new StringBuilder(messageLength * 33);
            for (int i = 0; i < messageLength; i++) {
                sb.append(trimSpacePadded(inputStream.readString(32)));
                if (i + 1 < messageLength) {
                    sb.append('\n');
                }
            }
            songMessage = sb.toString();
        } else {
            songMessage = null;
        }

        // Read sample headers
        int numSamples = inputStream.read();
        setNSamples(numSamples);
        setNInstruments(0);

        InstrumentsContainer instrumentContainer = new InstrumentsContainer(this, 0, numSamples);
        setInstrumentContainer(instrumentContainer);

        for (int smp = 0; smp < numSamples; smp++) {
            Sample current = new Sample();

            String smpName = trimSpacePadded(inputStream.readString(32));
            String smpFilename = trimSpacePadded(inputStream.readString(12));
            long loopStart = Integer.toUnsignedLong(inputStream.readIntelDWord());
            long loopEnd = Integer.toUnsignedLong(inputStream.readIntelDWord());
            long sizeStart = Integer.toUnsignedLong(inputStream.readIntelDWord());
            long sizeEnd = Integer.toUnsignedLong(inputStream.readIntelDWord());
            int vol = inputStream.read(); // 0..255
            int smpFlags = inputStream.read();

            // Annoying: v4 added a speed field before finetune
            int speed;
            int finetune;
            if (ultVersion >= '4') {
                speed = inputStream.readIntelUnsignedWord();
                finetune = inputStream.readIntelWord();
            } else {
                finetune = inputStream.readIntelWord();
                speed = ModConstants.BASEFREQUENCY;
            }

            current.name = smpName;
            current.dosFileName = smpFilename;
            current.isStereo = false;
            current.globalVolume = ModConstants.MAXSAMPLEVOLUME;
            current.fineTune = 0;
            current.transpose = 0;
            current.setPanning = false;
            current.defaultPanning = 128;
            current.ITPingPongCorrection = 1;
            current.loopStart = 0;
            current.loopStop = 0;
            current.loopLength = 0;
            current.sustainLoopStart = 0;
            current.sustainLoopStop = 0;
            current.sustainLoopLength = 0;
            current.loopType = 0;
            current.sampleType = ModConstants.SM_PCMS;

            if (sizeEnd > sizeStart) {
                int length = (int) (sizeEnd - sizeStart);
                current.sampleLength = length;
                current.byteLength = ((smpFlags & ULT_16BIT) != 0) ? (length << 1) : length;
                current.sustainLoopStart = (int) loopStart;
                current.sustainLoopStop = (int) loopEnd;
                current.volume = Math.min((vol + 3) >> 2, ModConstants.MAXSAMPLEVOLUME);

                int c5Speed = speed * 2; // Doubled to fit the note range
                if (finetune != 0) {
                    c5Speed = (int) Math.round(c5Speed * Math.pow(2.0, finetune / (12.0 * 32768.0)));
                }
                current.baseFrequency = (c5Speed <= 0) ? ModConstants.BASEFREQUENCY : Math.max(c5Speed, 256);

                if ((smpFlags & ULT_LOOP) != 0) {
                    current.loopType |= ModConstants.LOOP_SUSTAIN_ON;
                }
                if ((smpFlags & ULT_PINGPONGLOOP) != 0) {
                    current.loopType |= ModConstants.LOOP_SUSTAIN_IS_PINGPONG;
                }
                if ((smpFlags & ULT_16BIT) != 0) {
                    current.sampleType |= ModConstants.SM_16BIT;
                    current.sustainLoopStart >>= 1;
                    current.sustainLoopStop >>= 1;
                }
                current.sustainLoopLength = Math.max(0, current.sustainLoopStop - current.sustainLoopStart);

                // Set16BitCuePoints()
                int[] cues = new int[Sample.MAX_CUES];
                for (int c = 0; c < cues.length; c++) {
                    int defaultPoint = (c + 1) << 16;
                    cues[c] = Math.min(defaultPoint, current.sampleLength);
                }
                current.setCues(cues);
            } else {
                current.sampleLength = 0;
                current.byteLength = 0;
                current.volume = 0;
                current.baseFrequency = ModConstants.BASEFREQUENCY;
            }

            instrumentContainer.setSample(smp, current);
        }

        // Order list (256 bytes, 0xFF = end, 0xFE = ignore)
        allocArrangement(256);
        setSongLength(256);
        int[] arrangement = getArrangement();
        for (int i = 0; i < 256; i++) {
            int ord = inputStream.read();
            if (ord == 0xFF) {
                arrangement[i] = ModConstants.INVALID_PAT_INDEX;
            } else if (ord == 0xFE) {
                arrangement[i] = ModConstants.IGNORE_PAT_INDEX;
            } else {
                arrangement[i] = ord;
            }
        }

        // Number of channels and patterns
        int numChannels = inputStream.read() + 1;
        if (numChannels > MAX_CHANNELS) {
            throw new IOException("Unsupported channel count in UltraTracker MOD: " + numChannels);
        }
        setNChannels(numChannels);
        int preAmp = ModConstants.MAX_MIXING_PREAMP / numChannels;
        setMixingPreAmp((preAmp < ModConstants.MIN_MIXING_PREAMP) ? ModConstants.MIN_MIXING_PREAMP : Math.min(preAmp, 0x80));

        int numPats = inputStream.read() + 1;
        setNPattern(numPats);

        // Channel panning
        usePanningValues = true;
        panningValue = new int[numChannels];
        for (int chn = 0; chn < numChannels; chn++) {
            if (ultVersion >= '3') {
                panningValue[chn] = ((inputStream.read() & 0x0F) << 4) + 8;
            } else {
                panningValue[chn] = ((chn & 1) != 0) ? 192 : 64;
            }
        }

        // Pre-allocate all patterns, rows, and empty pattern elements
        PatternContainer patternContainer = new PatternContainer(this, numPats, 64, numChannels);
        setPatternContainer(patternContainer);
        for (int pat = 0; pat < numPats; pat++) {
            for (int row = 0; row < 64; row++) {
                for (int chn = 0; chn < numChannels; chn++) {
                    patternContainer.createPatternElement(pat, row, chn);
                }
            }
        }

        // Read pattern data (channel-major order)
        boolean postFixSpeedCommands = false;
        ULTEvent ev = new ULTEvent();
        for (int chn = 0; chn < numChannels; chn++) {
            for (int pat = 0; pat < numPats && (inputStream.getLength() - inputStream.getFilePointer()) >= 5; pat++) {
                Pattern pattern = patternContainer.getPattern(pat);
                int row = 0;
                while (row < 64) {
                    readULTEvent(ev, inputStream, ultVersion);
                    if (ev.lostCommand != CMD_NONE && isGlobalCommand(ev.lostCommand, ev.lostParam)) {
                        writeEffect(pattern, row, ev.lostCommand, ev.lostParam);
                    }
                    int repeat = ev.repeat;
                    if (repeat + row > 64) {
                        repeat = 64 - row;
                    }
                    if (repeat == 0) {
                        break;
                    }
                    if (ev.effect == CMD_SPEED && ev.effectOp == 0) {
                        postFixSpeedCommands = true;
                    }
                    while (repeat-- > 0) {
                        PatternElement pe = pattern.getPatternElement(row, chn);
                        ev.copyTo(pe);
                        row++;
                    }
                }
            }
        }

        // Post-fix speed 0 commands: set speed to 6 and tempo to 125
        if (postFixSpeedCommands) {
            for (int pat = 0; pat < numPats; pat++) {
                Pattern pattern = patternContainer.getPattern(pat);
                int rowCount = pattern.getRowCount();
                for (int row = 0; row < rowCount; row++) {
                    PatternRow patternRow = pattern.getPatternRow(row);
                    for (int chn = 0; chn < numChannels; chn++) {
                        PatternElement pe = patternRow.getPatternElement(chn);
                        if (pe.getEffect() == CMD_SPEED && pe.getEffectOp() == 0) {
                            pe.setEffectOp(6);
                            writeEffect(pattern, row, CMD_TEMPO, 125);
                        }
                    }
                }
            }
        }

        // Read sample data (signed PCM, mono, little-endian, 8-bit or 16-bit)
        for (int smp = 0; smp < numSamples; smp++) {
            Sample current = instrumentContainer.getSample(smp);
            readSampleData(current, inputStream);
        }

        removeEndOfArrangement();
    }
}
