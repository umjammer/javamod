/*
 * @(#) ImagoOrpheusMod.java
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
 * Imago Orpheus (IMF) module loader, ported from OpenMPT's Load_imf.cpp.
 * <p>
 * IMF modules are converted internally to IT format.
 */
public class ImagoOrpheusMod extends ScreamTrackerMod {

    private static final String[] MODFILEEXTENSION = {
            "imf"
    };

    private static final int IMF_HEADER_SIZE = 576;
    private static final int IMF_INSTRUMENT_SIZE = 384;
    private static final int IMF_SAMPLE_SIZE = 64;
    private static final int MAX_INSTRUMENTS = 256;

    // IMF header flags
    private static final int FLAG_LINEAR_SLIDES = 0x01;

    // IMF sample flags
    private static final int SMP_LOOP = 0x01;
    private static final int SMP_PINGPONG = 0x02;
    private static final int SMP_16BIT = 0x04;
    private static final int SMP_PANNING = 0x08;

    // IMF envelope types
    private static final int ENV_VOL = 0;
    private static final int ENV_PAN = 1;
    private static final int ENV_FILTER = 2;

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
    private static final int CMD_FINEVIBRATO = 0x15;
    private static final int CMD_GLOBALVOLUME = 0x16;
    private static final int CMD_GLOBALVOLSLIDE = 0x17;
    private static final int CMD_PANNING8 = 0x18;
    private static final int CMD_MIDI = 0x1A;
    private static final int CMD_FINETUNE = 0x1E;
    // Internal sentinel commands resolved before storing in PatternElementIT
    private static final int CMD_VOLUME = 0x100;
    private static final int CMD_KEYOFF = 0x101;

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

    private static final int[] IMF_EFFECTS = {
            CMD_NONE,
            CMD_SPEED,           // 0x01 1xx Set Tempo
            CMD_TEMPO,           // 0x02 2xx Set BPM
            CMD_TONEPORTAMENTO,  // 0x03 3xx Tone Portamento
            CMD_TONEPORTAVOL,    // 0x04 4xy Tone Portamento + Volume Slide
            CMD_VIBRATO,         // 0x05 5xy Vibrato
            CMD_VIBRATOVOL,      // 0x06 6xy Vibrato + Volume Slide
            CMD_FINEVIBRATO,     // 0x07 7xy Fine Vibrato
            CMD_TREMOLO,         // 0x08 8xy Tremolo
            CMD_ARPEGGIO,        // 0x09 9xy Arpeggio
            CMD_PANNING8,        // 0x0A Axx Set Pan Position
            CMD_PANNINGSLIDE,    // 0x0B Bxy Pan Slide
            CMD_VOLUME,          // 0x0C Cxx Set Volume
            CMD_VOLUMESLIDE,     // 0x0D Dxy Volume Slide
            CMD_VOLUMESLIDE,     // 0x0E Exy Fine Volume Slide
            CMD_FINETUNE,        // 0x0F Fxx Set Finetune
            CMD_NONE,            // 0x10 Gxy Note Slide Up (unsupported)
            CMD_NONE,            // 0x11 Hxy Note Slide Down (unsupported)
            CMD_PORTAMENTOUP,    // 0x12 Ixx Slide Up
            CMD_PORTAMENTODOWN,  // 0x13 Jxx Slide Down
            CMD_PORTAMENTOUP,    // 0x14 Kxx Fine Slide Up
            CMD_PORTAMENTODOWN,  // 0x15 Lxx Fine Slide Down
            CMD_MIDI,            // 0x16 Mxx Set Filter Cutoff
            CMD_MIDI,            // 0x17 Nxy Filter Slide + Resonance
            CMD_OFFSET,          // 0x18 Oxx Set Sample Offset
            CMD_NONE,            // 0x19 Pxx Set Fine Sample Offset
            CMD_KEYOFF,          // 0x1A Qxx Key Off
            CMD_RETRIG,          // 0x1B Rxy Retrig
            CMD_TREMOR,          // 0x1C Sxy Tremor
            CMD_POSITIONJUMP,    // 0x1D Txx Position Jump
            CMD_PATTERNBREAK,    // 0x1E Uxx Pattern Break
            CMD_GLOBALVOLUME,    // 0x1F Vxx Set Mastervolume
            CMD_GLOBALVOLSLIDE,  // 0x20 Wxy Mastervolume Slide
            CMD_S3MCMDEX,        // 0x21 Xxx Extended Effect
            CMD_NONE,            // 0x22 Yxx Chorus
            CMD_NONE             // 0x23 Zxx Reverb
    };

    private static final int[] EFFECT_WEIGHTS = {
            CMD_NONE,
            CMD_KEYOFF,
            CMD_TREMOLO,
            CMD_FINEVIBRATO,
            CMD_VIBRATO,
            CMD_FINETUNE,
            CMD_S3MCMDEX,
            CMD_MIDI,
            CMD_PANNINGSLIDE,
            CMD_PANNING8,
            CMD_PORTAMENTOUP,
            CMD_PORTAMENTODOWN,
            CMD_VOLUMESLIDE,
            CMD_VIBRATOVOL,
            CMD_VOLUME,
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
        return ((songFlags & ModConstants.SONG_LINEARSLIDES) != 0) ? ModConstants.IT_LINEAR_TABLE : ModConstants.IT_AMIGA_TABLE;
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

    private static String readNullTerminated(byte[] buf, int off, int len) {
        int end = off;
        int max = Math.min(buf.length, off + len);
        while (end < max && buf[end] != 0) {
            end++;
        }
        return new String(buf, off, end - off, StandardCharsets.ISO_8859_1);
    }

    private static int getNumChannels(byte[] header) {
        int detected = 0;
        for (int chn = 0; chn < 32; chn++) {
            int status = header[64 + chn * 16 + 15] & 0xFF;
            if (status < 2) {
                detected = chn + 1;
            } else if (status > 2) {
                return 0;
            }
        }
        return detected;
    }

    private static boolean validateHeader(byte[] header) {
        if (header == null || header.length < IMF_HEADER_SIZE) {
            return false;
        }
        if (header[60] != 'I' || header[61] != 'M' || header[62] != '1' || header[63] != '0') {
            return false;
        }
        int ordNum = readU16LE(header, 32);
        int insNum = readU16LE(header, 36);
        int bpm = header[49] & 0xFF;
        int master = header[50] & 0xFF;
        int amp = header[51] & 0xFF;
        if (ordNum > 256 || insNum >= MAX_INSTRUMENTS || bpm < 32 || master > 64 || amp < 4 || amp > 127
                || getNumChannels(header) == 0) {
            return false;
        }
        return true;
    }

    private static long getHeaderMinimumAdditionalSize(byte[] header) {
        int patNum = readU16LE(header, 34);
        int insNum = readU16LE(header, 36);
        return 256L + (patNum * 4L) + ((long) insNum * IMF_INSTRUMENT_SIZE);
    }

    @Override
    public boolean checkLoadingPossible(ModfileInputStream inputStream) throws IOException {
        if (inputStream.getLength() < IMF_HEADER_SIZE) {
            return false;
        }
        byte[] header = new byte[IMF_HEADER_SIZE];
        int read = inputStream.read(header, 0, IMF_HEADER_SIZE);
        inputStream.seek(0);
        if (read < IMF_HEADER_SIZE || !validateHeader(header)) {
            return false;
        }
        return inputStream.getLength() >= IMF_HEADER_SIZE + getHeaderMinimumAdditionalSize(header);
    }

    /**
     * 576 bytes (IMFFileHeader)
     */
    @Override
    public boolean checkLoadingPossible(InputStream inputStream) throws IOException {
        DataInput di = new DataInputStream(inputStream);
        byte[] header = new byte[IMF_HEADER_SIZE];
        di.readFully(header);
        return validateHeader(header);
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
            case CMD_POSITIONJUMP, CMD_PATTERNBREAK, CMD_SPEED, CMD_TEMPO, CMD_GLOBALVOLUME, CMD_GLOBALVOLSLIDE, CMD_MIDI -> true;
            case CMD_S3MCMDEX -> switch (param & 0xF0) {
                case 0x60, 0x90, 0xB0, 0xE0 -> true;
                default -> false;
            };
            default -> false;
        };
    }

    private static int[] translateIMFEffect(int command, int param) {
        param &= 0xFF;
        switch (command) {
            case 0x0E: // fine volslide
                if (param == 0) {
                    // nothing
                } else if (param == 0xF0) {
                    param = 0xEF;
                } else if (param == 0x0F) {
                    param = 0xFE;
                } else if ((param & 0xF0) != 0) {
                    param |= 0x0F;
                } else {
                    param |= 0xF0;
                }
                break;
            case 0x0F: // set finetune
                param ^= 0x80;
                break;
            case 0x14: // fine slide up
            case 0x15: // fine slide down
                if ((param >> 4) != 0) {
                    param = 0xF0 | (param >> 4);
                } else {
                    param |= 0xE0;
                }
                break;
            case 0x16: // cutoff
                param = (0xFF - param) / 2;
                break;
            case 0x17: // cutoff slide + resonance
                param = 0x80 | (param & 0x0F);
                break;
            case 0x18: // sample offset (O00 doesn't pick up previous value)
                if (param == 0) {
                    command = 0;
                }
                break;
            case 0x1F: // set global volume
                param = Math.min(param * 2, 0xFF);
                break;
            case 0x21: {
                int n = 0;
                switch (param >> 4) {
                    case 0x0:
                        break;
                    case 0x3: // glissando
                        n = 0x20;
                        break;
                    case 0x5: // vibrato waveform
                        n = 0x30;
                        break;
                    case 0x8: // tremolo waveform
                        n = 0x40;
                        break;
                    case 0xA: // pattern loop
                        n = 0xB0;
                        break;
                    case 0xB: // pattern delay
                        n = 0xE0;
                        break;
                    case 0xC: // note cut
                    case 0xD: // note delay
                        if ((param & 0x0F) == 0) {
                            command = 0;
                        }
                        break;
                    case 0xE: // ignore envelope
                        switch (param & 0x0F) {
                            case 0, 1 -> param = 0x77; // All / Volume
                            case 2 -> param = 0x79;    // Panning
                            case 3 -> param = 0x7B;    // Filter
                            default -> command = 0;
                        }
                        break;
                    default:
                        command = 0;
                        break;
                }
                if (n != 0) {
                    param = n | (param & 0x0F);
                }
                break;
            }
            default:
                break;
        }
        int mapped = (command >= 0 && command < IMF_EFFECTS.length) ? IMF_EFFECTS[command] : CMD_NONE;
        return new int[] {mapped, param};
    }

    private static int[] convertToVolCommand(int effect, int param, boolean force) {
        switch (effect) {
            case CMD_VOLUME:
                return new int[] {VOLCMD_VOLUME, Math.min(param, 64)};
            case CMD_PORTAMENTOUP:
                if (!force && ((param & 3) != 0 || param >= 0xE0)) break;
                return new int[] {VOLCMD_PORTAUP, param / 4};
            case CMD_PORTAMENTODOWN:
                if (!force && ((param & 3) != 0 || param >= 0xE0)) break;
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
            case CMD_FINEVIBRATO:
                if (force) param = 0;
                else if (param != 0) break;
                return new int[] {VOLCMD_VIBRATODEPTH, param};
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
                if ((param & 0xF0) == 0x80) {
                    return new int[] {VOLCMD_PANNING, ((param & 0x0F) << 2) + 2};
                }
                break;
            default:
                break;
        }
        return new int[] {VOLCMD_NONE, 0};
    }

    private static void applyEffectCommand(PatternElement pe, int cmd, int param) {
        if (cmd == CMD_VOLUME) {
            if (pe.getVolumeEffect() == VOLCMD_NONE) {
                pe.setVolumeEffect(VOLCMD_VOLUME);
                pe.setVolumeEffectOp(Math.min(param, 64));
            }
            pe.setEffect(CMD_NONE);
            pe.setEffectOp(0);
        } else if (cmd == CMD_KEYOFF) {
            if (pe.getNoteIndex() == ModConstants.NO_NOTE) {
                pe.setNoteIndex(ModConstants.KEY_OFF);
                pe.setPeriod(ModConstants.KEY_OFF);
            }
            pe.setEffect(CMD_NONE);
            pe.setEffectOp(0);
        } else {
            pe.setEffect(cmd);
            pe.setEffectOp(param & 0xFF);
        }
    }

    private static void fillInTwoCommands(PatternElement pe, int effect1, int param1, int effect2, int param2) {
        if (effect1 == effect2) {
            switch (effect1) {
                case CMD_ARPEGGIO, CMD_PANNING8, CMD_OFFSET, CMD_POSITIONJUMP, CMD_VOLUME,
                     CMD_PATTERNBREAK, CMD_SPEED, CMD_TEMPO, CMD_GLOBALVOLUME, CMD_KEYOFF,
                     CMD_MIDI, CMD_FINETUNE -> effect2 = CMD_NONE;
                default -> { }
            }
        }

        for (int n = 0; n < 4; n++) {
            int[] volCmd = convertToVolCommand(effect1, param1, n > 1);
            if (effect1 == CMD_NONE || volCmd[0] != VOLCMD_NONE) {
                pe.setVolumeEffect(volCmd[0]);
                pe.setVolumeEffectOp(volCmd[1]);
                applyEffectCommand(pe, effect2, param2);
                return;
            }
            int tmpEff = effect1; effect1 = effect2; effect2 = tmpEff;
            int tmpPar = param1; param1 = param2; param2 = tmpPar;
        }

        if (getEffectWeight(effect1) > getEffectWeight(effect2)) {
            int tmpEff = effect1; effect1 = effect2; effect2 = tmpEff;
            int tmpPar = param1; param1 = param2; param2 = tmpPar;
        }
        if (effect2 == CMD_OFFSET) {
            pe.setVolumeEffect(VOLCMD_OFFSET);
            pe.setVolumeEffectOp(param2 != 0 ? Math.max(param2 * 9 / 255, 1) : 0);
            applyEffectCommand(pe, effect1, param1);
            return;
        }
        pe.setVolumeEffect(VOLCMD_NONE);
        pe.setVolumeEffectOp(0);
        applyEffectCommand(pe, effect2, param2);
    }

    private static Envelope convertEnvelope(byte[] insBuf, int envType) {
        // nodes[3][16] starts at offset 160 (32 name + 120 map + 8 unused); each env has 16 * 4 = 64 bytes
        int nodesOff = 160 + envType * 64;
        // env[3] starts at offset 160 + 192 = 352; each IMFEnvelope is 8 bytes
        int envOff = 352 + envType * 8;

        int rawPoints = insBuf[envOff] & 0xFF;
        int sustain = insBuf[envOff + 1] & 0xFF;
        int loopStart = insBuf[envOff + 2] & 0xFF;
        int loopEnd = insBuf[envOff + 3] & 0xFF;
        int flags = insBuf[envOff + 4] & 0xFF;

        int nPoints = Math.max(2, Math.min(16, rawPoints));
        int shift = (envType == ENV_VOL) ? 0 : 2;
        int mirror = (envType == ENV_FILTER) ? 0xFF : 0x00;

        EnvelopeType type = switch (envType) {
            case ENV_VOL -> EnvelopeType.volume;
            case ENV_PAN -> EnvelopeType.panning;
            default -> EnvelopeType.pitch;
        };
        Envelope env = new Envelope(type);
        env.setNumberOfPoints(nPoints);
        env.loopStartPoint = loopStart;
        env.loopEndPoint = loopEnd;
        env.sustainStartPoint = sustain;
        env.sustainEndPoint = sustain;

        int itFlags = 0;
        if ((flags & 0x01) != 0) itFlags |= 0x01; // on
        if ((flags & 0x04) != 0) itFlags |= 0x02; // loop
        if ((flags & 0x02) != 0) itFlags |= 0x04; // sustain
        if (envType == ENV_FILTER && (flags & 0x01) != 0) itFlags |= 0x80; // filter
        env.setITType(itFlags);

        int[] positions = new int[nPoints];
        int[] values = new int[nPoints];
        int minTick = 0;
        for (int n = 0; n < nPoints; n++) {
            int tick = readU16LE(insBuf, nodesOff + n * 4);
            int rawVal = readU16LE(insBuf, nodesOff + n * 4 + 2);
            minTick = Math.max(minTick, tick);
            positions[n] = minTick;
            minTick++;
            int val = ((rawVal & 0xFF) ^ mirror) >> shift;
            values[n] = Math.min(val, 64);
        }
        env.positions = positions;
        env.value = values;
        env.sanitize(64);
        return env;
    }

    @Override
    protected void loadModFileInternal(RandomAccessInputStream inputStream) throws IOException {
        byte[] header = new byte[IMF_HEADER_SIZE];
        if (inputStream.read(header, 0, IMF_HEADER_SIZE) < IMF_HEADER_SIZE || !validateHeader(header)) {
            throw new IOException("Unsupported Imago Orpheus (IMF) MOD");
        }
        if (inputStream.getLength() - inputStream.getFilePointer() < getHeaderMinimumAdditionalSize(header)) {
            throw new IOException("Truncated Imago Orpheus (IMF) MOD");
        }

        int numChannels = getNumChannels(header);
        int ordNum = readU16LE(header, 32);
        int patNum = readU16LE(header, 34);
        int insNum = readU16LE(header, 36);
        int hdrFlags = readU16LE(header, 38);
        int defaultTempo = header[48] & 0xFF;
        int defaultBpm = header[49] & 0xFF;
        int masterVol = header[50] & 0xFF;
        int amp = header[51] & 0xFF;

        // Initialize globals (converted internally to IT format)
        setModType(ModConstants.MODTYPE_IT);
        setModID("IMF");
        setTrackerName("Imago Orpheus");
        setSongName(readNullTerminated(header, 0, 32));
        setNChannels(numChannels);
        setTempo(defaultTempo);
        setBPMSpeed(defaultBpm);
        setBaseVolume(Math.min(masterVol * 2, ModConstants.MAXGLOBALVOLUME));
        setMixingPreAmp(Math.max(ModConstants.MIN_MIXING_PREAMP, Math.min(amp, 0x80)));
        setSongRestart(0);
        songFlags = ModConstants.SONG_ISSTEREO | ModConstants.SONG_USEINSTRUMENTS;
        if ((hdrFlags & FLAG_LINEAR_SLIDES) != 0) {
            songFlags |= ModConstants.SONG_LINEARSLIDES;
        }

        // Channel configuration
        usePanningValues = true;
        panningValue = new int[numChannels];
        String[] channelNames = new String[numChannels];
        boolean[] ignoreChannels = new boolean[32];
        long channelMuteStatus = 0;

        for (int chn = 0; chn < numChannels; chn++) {
            int off = 64 + chn * 16;
            channelNames[chn] = readNullTerminated(header, off, 12);
            int pan = (header[off + 14] & 0xFF) * 256 / 255;
            int status = header[off + 15] & 0xFF;
            channelMuteStatus |= ((long) status) << (chn * 2);

            panningValue[chn] = pan;
            if (status == 1) {
                panningValue[chn] |= ModConstants.CHANNEL_IS_MUTED;
            } else if (status == 2) {
                panningValue[chn] |= ModConstants.CHANNEL_IS_MUTED;
                ignoreChannels[chn] = true;
            }
        }
        // BEHIND.IMF quirk: all channels except first muted
        if (numChannels == 16 && channelMuteStatus == 0x5555_5554L) {
            for (int chn = 1; chn < numChannels; chn++) {
                panningValue[chn] &= ~ModConstants.CHANNEL_IS_MUTED;
            }
        }

        // Order list (always 256 bytes stored, ordNum used; 0xFF = skip)
        byte[] rawOrders = new byte[256];
        inputStream.read(rawOrders, 0, 256);
        allocArrangement(Math.max(1, ordNum));
        setSongLength(ordNum);
        int[] arrangement = getArrangement();
        for (int i = 0; i < ordNum; i++) {
            int ord = rawOrders[i] & 0xFF;
            arrangement[i] = (ord == 0xFF) ? ModConstants.IGNORE_PAT_INDEX : ord;
        }

        // Patterns
        setNPattern(patNum);
        PatternContainer patternContainer = new PatternContainer(this, patNum);
        setPatternContainer(patternContainer);

        for (int pat = 0; pat < patNum; pat++) {
            int length = inputStream.readIntelUnsignedWord();
            int numRows = inputStream.readIntelUnsignedWord();
            long chunkEnd = Math.min(inputStream.getFilePointer() + Math.max(0, length - 4), inputStream.getLength());

            patternContainer.createPattern(pat, numRows, numChannels);
            for (int r = 0; r < numRows; r++) {
                for (int c = 0; c < numChannels; c++) {
                    patternContainer.createPatternElement(pat, r, c);
                }
            }
            Pattern pattern = patternContainer.getPattern(pat);

            int row = 0;
            while (row < numRows && inputStream.getFilePointer() < chunkEnd) {
                int mask = inputStream.read();
                if (mask == 0) {
                    row++;
                    continue;
                }

                int channel = mask & 0x1F;
                PatternElement pe = (channel < numChannels) ? pattern.getPatternElement(row, channel) : null;

                if ((mask & 0x20) != 0 && inputStream.getFilePointer() + 2 <= chunkEnd) {
                    int note = inputStream.read();
                    int instr = inputStream.read();
                    if (pe != null) {
                        pe.setInstrument(instr);
                        if (note == 160) {
                            pe.setNoteIndex(ModConstants.KEY_OFF);
                            pe.setPeriod(ModConstants.KEY_OFF);
                        } else if (note != 255) {
                            int rawNote = (note >> 4) * 12 + (note & 0x0F) + 12;
                            int noteIndex = rawNote + ModConstants.NOTE_MIN;
                            if (noteIndex >= ModConstants.NOTE_MIN && noteIndex <= ModConstants.NOTE_MAX) {
                                pe.setNoteIndex(noteIndex);
                                pe.setPeriod((rawNote < ModConstants.noteValues.length) ? ModConstants.noteValues[rawNote] : 1);
                            }
                        }
                    }
                }

                if ((mask & 0xC0) == 0xC0 && inputStream.getFilePointer() + 4 <= chunkEnd) {
                    int e1c = inputStream.read();
                    int e1d = inputStream.read();
                    int e2c = inputStream.read();
                    int e2d = inputStream.read();
                    if (pe != null) {
                        int[] c1 = translateIMFEffect(e1c, e1d);
                        int[] c2 = translateIMFEffect(e2c, e2d);
                        fillInTwoCommands(pe, c1[0], c1[1], c2[0], c2[1]);
                    }
                } else if ((mask & 0xC0) != 0 && inputStream.getFilePointer() + 2 <= chunkEnd) {
                    int e1c = inputStream.read();
                    int e1d = inputStream.read();
                    if (pe != null) {
                        int[] c1 = translateIMFEffect(e1c, e1d);
                        if (c1[0] == CMD_VOLUME) {
                            pe.setVolumeEffect(VOLCMD_VOLUME);
                            pe.setVolumeEffectOp(Math.min(c1[1], 64));
                        } else {
                            applyEffectCommand(pe, c1[0], c1[1]);
                        }
                    }
                }

                if (pe != null && ignoreChannels[channel] && isGlobalCommand(pe.getEffect(), pe.getEffectOp())) {
                    pe.setEffect(CMD_NONE);
                    pe.setEffectOp(0);
                }
            }
            inputStream.seek(chunkEnd);
        }

        if (patNum > 0) {
            patternContainer.setChannelNames(channelNames);
        }

        // Read instruments and their samples
        List<Instrument> instrumentList = new ArrayList<>(insNum);
        List<Sample> sampleList = new ArrayList<>();

        byte[] insBuf = new byte[IMF_INSTRUMENT_SIZE];
        byte[] smpBuf = new byte[IMF_SAMPLE_SIZE];

        for (int ins = 0; ins < insNum; ins++) {
            Instrument instr = new Instrument();
            instr.sampleIndex = new int[120];
            instr.noteIndex = new int[120];
            for (int n = 0; n < 120; n++) {
                instr.noteIndex[n] = n;
            }
            instr.NNA = ModConstants.NNA_CUT;
            instr.duplicateNoteCheck = ModConstants.DCT_NONE;
            instr.duplicateNoteAction = ModConstants.DNA_CUT;
            instr.globalVolume = 128;
            instr.pitchWheelDepth = 1;

            if (inputStream.read(insBuf, 0, IMF_INSTRUMENT_SIZE) < IMF_INSTRUMENT_SIZE) {
                instrumentList.add(instr);
                break;
            }

            instr.name = readNullTerminated(insBuf, 0, 32);
            int fadeout = readU16LE(insBuf, 376);
            int smpNum = readU16LE(insBuf, 378);

            int firstSample = sampleList.size(); // 0-based
            if (smpNum > 0) {
                for (int note = 0; note < 108; note++) {
                    int mapIdx = insBuf[32 + note] & 0xFF;
                    instr.sampleIndex[note + 12] = firstSample + mapIdx + 1; // 1-based
                }
            }

            instr.volumeEnvelope = convertEnvelope(insBuf, ENV_VOL);
            instr.panningEnvelope = convertEnvelope(insBuf, ENV_PAN);
            instr.pitchEnvelope = convertEnvelope(insBuf, ENV_FILTER);
            instr.volumeFadeOut = (!instr.volumeEnvelope.on && fadeout == 0) ? 32767 : fadeout;

            instrumentList.add(instr);

            // Read this instrument's samples
            for (int s = 0; s < smpNum; s++) {
                if (inputStream.read(smpBuf, 0, IMF_SAMPLE_SIZE) < IMF_SAMPLE_SIZE) {
                    break;
                }
                Sample current = new Sample();
                String filename = readNullTerminated(smpBuf, 0, 13);
                long length = readU32LE(smpBuf, 16);
                long loopStart = readU32LE(smpBuf, 20);
                long loopEnd = readU32LE(smpBuf, 24);
                long c5Speed = readU32LE(smpBuf, 28);
                int vol = smpBuf[32] & 0xFF;
                int pan = smpBuf[33] & 0xFF;
                int smpFlags = smpBuf[48] & 0xFF;

                current.name = filename;
                current.dosFileName = filename;
                current.baseFrequency = (c5Speed == 0) ? ModConstants.BASEFREQUENCY : (int) Math.max(c5Speed, 256);
                current.volume = Math.min(vol, ModConstants.MAXSAMPLEVOLUME);
                current.globalVolume = ModConstants.MAXSAMPLEVOLUME;
                current.isStereo = false;
                current.fineTune = 0;
                current.transpose = 0;
                current.ITPingPongCorrection = 1;
                current.setPanning = (smpFlags & SMP_PANNING) != 0;
                current.defaultPanning = pan;

                int smType = ModConstants.SM_PCMS;
                boolean is16 = (smpFlags & SMP_16BIT) != 0;
                if (is16) {
                    smType |= ModConstants.SM_16BIT;
                    current.sampleLength = (int) (length / 2);
                    current.byteLength = (int) length;
                    current.loopStart = (int) (loopStart / 2);
                    current.loopStop = (int) (loopEnd / 2);
                } else {
                    current.sampleLength = (int) length;
                    current.byteLength = (int) length;
                    current.loopStart = (int) loopStart;
                    current.loopStop = (int) loopEnd;
                }
                current.sampleType = smType;
                current.loopLength = Math.max(0, current.loopStop - current.loopStart);
                current.loopType = 0;
                if ((smpFlags & SMP_LOOP) != 0) current.loopType |= ModConstants.LOOP_ON;
                if ((smpFlags & SMP_PINGPONG) != 0) current.loopType |= ModConstants.LOOP_IS_PINGPONG;
                current.sustainLoopStart = 0;
                current.sustainLoopStop = 0;
                current.sustainLoopLength = 0;

                if (length > 0 && inputStream.getFilePointer() + length <= inputStream.getLength()) {
                    long afterSample = inputStream.getFilePointer() + length;
                    readSampleData(current, inputStream);
                    inputStream.seek(afterSample);
                }

                sampleList.add(current);
            }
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

        removeEndOfArrangement();
    }
}
