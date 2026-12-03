package de.quippy.javamod.multimedia.mod.loader.tracker;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import de.quippy.javamod.io.ModfileInputStream;
import de.quippy.javamod.multimedia.mod.ModConstants;
import de.quippy.javamod.multimedia.mod.loader.Module;
import de.quippy.javamod.multimedia.mod.loader.ModuleFactory;
import de.quippy.javamod.multimedia.mod.loader.instrument.Instrument;
import de.quippy.javamod.multimedia.mod.loader.instrument.Sample;
import de.quippy.javamod.multimedia.mod.loader.pattern.Pattern;
import de.quippy.javamod.multimedia.mod.loader.pattern.PatternElement;
import de.quippy.javamod.multimedia.mod.mixer.BasicModMixer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class OctaMEDModTest {

    private static void writeU16BE(ByteArrayOutputStream out, int val) {
        out.write((val >> 8) & 0xFF);
        out.write(val & 0xFF);
    }

    private static void writeU32BE(ByteArrayOutputStream out, long val) {
        out.write((int) ((val >> 24) & 0xFF));
        out.write((int) ((val >> 16) & 0xFF));
        out.write((int) ((val >> 8) & 0xFF));
        out.write((int) (val & 0xFF));
    }

    private static void writeZeroes(ByteArrayOutputStream out, int count) {
        for (int i = 0; i < count; i++) out.write(0);
    }

    private static void writePaddedNull(ByteArrayOutputStream out, String text, int len) {
        byte[] src = text.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i < len; i++) {
            out.write(i < src.length ? src[i] : 0);
        }
    }

    /**
     * Builds a synthetic MMD0 (4-channel) module with 1 looped 8-bit sample and 1 pattern (16 rows).
     */
    private static byte[] buildMmd0Module() {
        int songOffset = 52;
        int blockArrOffset = songOffset + 63 * 8 + 284; // 52 + 504 + 284 = 840
        int block0Offset = blockArrOffset + 4;          // 844
        int block0Size = 2 + 16 * 4 * 3;                // 194 bytes
        int sampleArrOffset = block0Offset + block0Size; // 1038
        int sample0Offset = sampleArrOffset + 4;         // 1042
        int sample0Size = 6 + 32;                        // 38 bytes
        int totalLength = sample0Offset + sample0Size;   // 1080

        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // MMD0FileHeader (52 bytes)
        out.writeBytes("MMD0".getBytes(StandardCharsets.ISO_8859_1));
        writeU32BE(out, totalLength);
        writeU32BE(out, songOffset);
        writeZeroes(out, 4); // playerSettings1
        writeU32BE(out, blockArrOffset);
        writeZeroes(out, 4); // flags + reserved1
        writeU32BE(out, sampleArrOffset);
        writeZeroes(out, 4); // reserved2
        writeU32BE(out, 0);  // expDataOffset = 0
        writeZeroes(out, 4); // reserved3
        writeZeroes(out, 11); // playerSettings2
        out.write(0);        // extraSongs

        // 63 MMD0Sample headers (504 bytes)
        // Sample 0: loopStart=2 words (4 bytes), loopLen=8 words (16 bytes), vol=60, transpose=0
        writeU16BE(out, 2);
        writeU16BE(out, 8);
        out.write(0); // midiChannel
        out.write(0); // midiPreset
        out.write(60); // sampleVolume
        out.write(0);  // sampleTranspose
        writeZeroes(out, 62 * 8);

        // MMDSong (284 bytes)
        writeU16BE(out, 1); // numBlocks = 1
        writeU16BE(out, 1); // songLength = 1
        out.write(0);       // sequence[0] = pattern 0
        writeZeroes(out, 255);
        writeU16BE(out, 33); // defaultTempo (33 / 0.264 = 125 BPM)
        out.write(0);        // playTranspose
        out.write(0x10);     // flags: FLAG_VOLHEX
        out.write(0);        // flags2
        out.write(6);        // tempo2 (speed = 6)
        for (int i = 0; i < 16; i++) out.write(64); // trackVol
        out.write(64);       // masterVol
        out.write(1);        // numSamples = 1

        // blockArr (1 pointer)
        writeU32BE(out, block0Offset);

        // Block 0 (MMD0PatternHeader: numTracks=4, numRows=15 -> 16 rows)
        out.write(4);
        out.write(15);
        for (int row = 0; row < 16; row++) {
            for (int chn = 0; chn < 4; chn++) {
                if (row == 0 && chn == 0) {
                    // note 1 (Amiga C-1 -> XM note 37), instr 1, cmd 0x0C (volume hex 0x30 = 48)
                    out.write(1);
                    out.write((1 << 4) | 0x0C);
                    out.write(0x30);
                } else if (row == 1 && chn == 0) {
                    // cmd 0x04 (vibrato 0x43 -> doubled depth 0x46)
                    out.write(0);
                    out.write(0x04);
                    out.write(0x43);
                } else if (row == 2 && chn == 0) {
                    // cmd 0x0F param 0xF1 (play note twice -> E93)
                    out.write(0);
                    out.write(0x0F);
                    out.write(0xF1);
                } else {
                    out.write(0);
                    out.write(0);
                    out.write(0);
                }
            }
        }

        // sampleArr (1 pointer)
        writeU32BE(out, sample0Offset);

        // Sample 0 (MMDInstrHeader: length=32, type=0 SAMPLE)
        writeU32BE(out, 32);
        writeU16BE(out, 0);
        for (int i = 0; i < 32; i++) {
            out.write((byte) (Math.sin(i * Math.PI / 16.0) * 100));
        }

        return out.toByteArray();
    }

    /**
     * Builds a synthetic MMD1 module with ExpData (songName, annoText, InstrExt with hold/decay/pingpong, InstrInfo),
     * BlockInfo (pattern name), 16-bit big-endian sample, and MMD1 4-byte pattern cells.
     */
    private static byte[] buildMmd1Module() {
        int songOffset = 52;
        int blockArrOffset = songOffset + 63 * 8 + 284; // 840
        int block0Offset = blockArrOffset + 4;          // 844
        int block0DataSize = 8 + 8 * 4 * 4;             // 136 bytes (8 rows * 4 chn * 4 bytes)
        int blockInfoOffset = block0Offset + block0DataSize; // 980
        int patNameOffset = blockInfoOffset + 36;       // 1016
        byte[] patNameBytes = "Intro\0".getBytes(StandardCharsets.ISO_8859_1);
        int sampleArrOffset = patNameOffset + patNameBytes.length; // 1022
        int sample0Offset = sampleArrOffset + 4;        // 1026
        int sample0Size = 6 + 32;                       // 6 + 16 frames * 2 bytes = 38
        int expDataOffset = sample0Offset + sample0Size; // 1064
        int instrExtOffset = expDataOffset + 80;        // 1144
        int instrInfoOffset = instrExtOffset + 22;      // 1166
        int songNameOffset = instrInfoOffset + 40;      // 1206
        byte[] songNameBytes = "OctaMED Test\0".getBytes(StandardCharsets.ISO_8859_1);
        int annoOffset = songNameOffset + songNameBytes.length;
        byte[] annoBytes = "Hello MED\0".getBytes(StandardCharsets.ISO_8859_1);
        int totalLength = annoOffset + annoBytes.length;

        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // MMD0FileHeader (52 bytes)
        out.writeBytes("MMD1".getBytes(StandardCharsets.ISO_8859_1));
        writeU32BE(out, totalLength);
        writeU32BE(out, songOffset);
        writeZeroes(out, 4);
        writeU32BE(out, blockArrOffset);
        writeZeroes(out, 4);
        writeU32BE(out, sampleArrOffset);
        writeZeroes(out, 4);
        writeU32BE(out, expDataOffset);
        writeZeroes(out, 4);
        writeZeroes(out, 11);
        out.write(0);

        // 63 MMD0Sample headers
        writeU16BE(out, 0);
        writeU16BE(out, 0);
        out.write(0);
        out.write(0);
        out.write(64);
        out.write(0);
        writeZeroes(out, 62 * 8);

        // MMDSong (284 bytes)
        writeU16BE(out, 1); // numBlocks
        writeU16BE(out, 1); // songLength
        out.write(0);
        writeZeroes(out, 255);
        writeU16BE(out, 125); // defaultTempo = 125 BPM (in BPM mode)
        out.write(0);         // playTranspose
        out.write(0x10);      // FLAG_VOLHEX
        out.write(0x20 | 3);  // FLAG2_BPM | (rowsPerBeat - 1 = 3 -> 4 rows/beat)
        out.write(6);         // tempo2
        for (int i = 0; i < 16; i++) out.write(50);
        out.write(64);
        out.write(1);         // numSamples

        // blockArr
        writeU32BE(out, block0Offset);

        // Block 0 (MMD1PatternHeader: numTracks=4, numRows=7 -> 8 rows, blockInfoOffset)
        writeU16BE(out, 4);
        writeU16BE(out, 7);
        writeU32BE(out, blockInfoOffset);
        for (int row = 0; row < 8; row++) {
            for (int chn = 0; chn < 4; chn++) {
                if (row == 0 && chn == 0) {
                    // note 13 (C-2 -> XM 49), instr 1, cmd 0x19 (sample offset 0x04)
                    out.write(13);
                    out.write(1);
                    out.write(0x19);
                    out.write(0x04);
                } else if (row == 1 && chn == 0) {
                    // note 13, instr 1, cmd 0x20 (reverse sample -> X9F)
                    out.write(13);
                    out.write(1);
                    out.write(0x20);
                    out.write(0x00);
                } else if (row == 2 && chn == 0) {
                    // cmd 0x2E param 0x10 (panning right -> 255)
                    out.write(0);
                    out.write(0);
                    out.write(0x2E);
                    out.write(0x10);
                } else {
                    writeZeroes(out, 4);
                }
            }
        }

        // MMDBlockInfo (36 bytes)
        writeU32BE(out, 0); // highlightMaskOffset
        writeU32BE(out, patNameOffset);
        writeU32BE(out, patNameBytes.length);
        writeU32BE(out, 0); // pageTableOffset
        writeU32BE(out, 0); // cmdExtTableOffset
        writeZeroes(out, 16);

        // Pattern name
        out.writeBytes(patNameBytes);

        // sampleArr
        writeU32BE(out, sample0Offset);

        // Sample 0 (16-bit BigEndian signed PCM: 16 frames = 32 bytes)
        writeU32BE(out, 32);
        writeU16BE(out, 0x10); // S_16
        for (int i = 0; i < 16; i++) {
            short s = (short) (Math.sin(i * Math.PI / 8.0) * 16000);
            writeU16BE(out, s);
        }

        // MMD0Exp (80 bytes)
        writeU32BE(out, 0); // nextModOffset
        writeU32BE(out, instrExtOffset);
        writeU16BE(out, 1); // instrExtEntries
        writeU16BE(out, 22); // instrExtEntrySize
        writeU32BE(out, annoOffset);
        writeU32BE(out, annoBytes.length);
        writeU32BE(out, instrInfoOffset);
        writeU16BE(out, 1); // instrInfoEntries
        writeU16BE(out, 40); // instrInfoEntrySize
        writeZeroes(out, 16); // jumpMask, rgbTable, channelSplit, notationInfoOffset
        writeU32BE(out, songNameOffset);
        writeU32BE(out, songNameBytes.length);
        writeZeroes(out, 28); // midiDumpOffset..tagEnd

        // MMDInstrExt (22 bytes): hold=10, decay=4, finetune=2, flags=LOOP|PINGPONG, loopStart=2, loopLen=10
        out.write(10); // hold
        out.write(4);  // decay
        out.write(0);  // suppressMidiOff
        out.write(2);  // finetune (+2 -> +32)
        out.write(0);  // defaultPitch
        out.write(0x01 | 0x08); // SSFLG_LOOP | SSFLG_PINGPONG
        writeU16BE(out, 0); // longMidiPreset
        out.write(0);  // outputDevice
        out.write(0);  // reserved
        writeU32BE(out, 2);  // loopStart
        writeU32BE(out, 10); // loopLength
        out.write(127); // volume
        out.write(0);   // outputPort
        writeU16BE(out, 0); // midiBank

        // MMDInstrInfo (40 bytes)
        writePaddedNull(out, "Lead 16bit", 40);

        // Song name & annotation
        out.writeBytes(songNameBytes);
        out.writeBytes(annoBytes);

        return out.toByteArray();
    }

    @Test
    void testCheckLoadingPossibleAndSpiDiscovery(@TempDir Path tempDir) throws IOException {
        byte[] mmd0 = buildMmd0Module();
        byte[] mmd1 = buildMmd1Module();
        OctaMEDMod loader = new OctaMEDMod();

        assertTrue(loader.checkLoadingPossible(new ByteArrayInputStream(mmd0)));
        assertTrue(loader.checkLoadingPossible(new ByteArrayInputStream(mmd1)));

        byte[] badMagic = new byte[64];
        System.arraycopy("MMD9".getBytes(StandardCharsets.ISO_8859_1), 0, badMagic, 0, 4);
        assertFalse(loader.checkLoadingPossible(new ByteArrayInputStream(badMagic)));

        // SPI discovery via ModuleFactory
        assertInstanceOf(OctaMEDMod.class, ModuleFactory.getModuleFromExtension("med"));
        assertInstanceOf(OctaMEDMod.class, ModuleFactory.getModuleFromExtension("mmd1"));
        assertInstanceOf(OctaMEDMod.class, ModuleFactory.getModuleFromStream(new ByteArrayInputStream(mmd0)));

        Path file = tempDir.resolve("test.med");
        Files.write(file, mmd1);
        Module loaded = ModuleFactory.getInstance(file.toFile());
        assertInstanceOf(OctaMEDMod.class, loaded);
        assertEquals("OctaMED Test", loaded.getSongName());
    }

    @Test
    void testLoadMmd0Details(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("song.mmd0");
        Files.write(file, buildMmd0Module());

        OctaMEDMod mod = new OctaMEDMod();
        try (ModfileInputStream in = new ModfileInputStream(file.toFile())) {
            assertTrue(mod.checkLoadingPossible(in));
            mod.loadModFile(in);
        }

        assertEquals("MED v2 (MMD0)", mod.getTrackerName());
        assertEquals("MMD0", mod.getModID());
        assertEquals(4, mod.getNChannels());
        assertEquals(1, mod.getNPattern());
        assertEquals(1, mod.getNSamples());
        assertEquals(1, mod.getSongLength());
        assertEquals(6, mod.getTempo());
        assertEquals(125, mod.getBPMSpeed());
        assertTrue(mod.supportsAmigaFilter());

        // Amiga LRRL panning
        assertEquals(64, mod.getPanningValue(0));
        assertEquals(192, mod.getPanningValue(1));
        assertEquals(192, mod.getPanningValue(2));
        assertEquals(64, mod.getPanningValue(3));

        // Sample 0
        Sample s0 = mod.getInstrumentContainer().getSample(0);
        assertNotNull(s0);
        assertEquals(32, s0.sampleLength);
        assertEquals(60, s0.volume);
        assertEquals(4, s0.loopStart);
        assertEquals(20, s0.loopStop);
        assertEquals(ModConstants.LOOP_ON, s0.loopType);

        // Pattern 0 checks
        Pattern pat = mod.getPatternContainer().getPattern(0);
        assertEquals(16, pat.getRowCount());

        PatternElement r0c0 = pat.getPatternElement(0, 0);
        assertEquals(37, r0c0.getNoteIndex());
        assertEquals(1, r0c0.getInstrument());
        assertEquals(0x0C, r0c0.getEffect());
        assertEquals(0x30, r0c0.getEffectOp());

        PatternElement r1c0 = pat.getPatternElement(1, 0);
        assertEquals(0x04, r1c0.getEffect());
        assertEquals(0x46, r1c0.getEffectOp()); // doubled vibrato depth

        PatternElement r2c0 = pat.getPatternElement(2, 0);
        assertEquals(0x0E, r2c0.getEffect());
        assertEquals(0x93, r2c0.getEffectOp()); // play note twice

        // Verify mixer renders audio without error
        BasicModMixer mixer = mod.getModMixer(44100, ModConstants.INTERPOLATION_LINEAR, ModConstants.AMIGAEMULATION_NONE, ModConstants.PLAYER_LOOP_DEACTIVATED, 0);
        assertNotNull(mixer);
        long[] left = new long[512];
        long[] right = new long[512];
        assertTrue(mixer.mixIntoBuffer(left, right, 512) > 0);
    }

    @Test
    void testLoadMmd1ExpDataAndEffects(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("song.mmd1");
        Files.write(file, buildMmd1Module());

        OctaMEDMod mod = new OctaMEDMod();
        try (ModfileInputStream in = new ModfileInputStream(file.toFile())) {
            mod.loadModFile(in);
        }

        assertEquals("OctaMED Test", mod.getSongName());
        assertEquals("Hello MED", mod.getSongMessage());
        assertEquals("OctaMED v4 (MMD1)", mod.getTrackerName());
        assertEquals(125, mod.getBPMSpeed());
        assertEquals(50, mod.getChannelVolume(0));

        Instrument ins = mod.getInstrumentContainer().getInstrument(0);
        assertNotNull(ins);
        assertEquals("Lead 16bit", ins.name);
        assertNotNull(ins.volumeEnvelope);
        assertTrue(ins.volumeEnvelope.on);
        assertEquals(4 * 512, ins.volumeFadeOut);

        Sample s0 = mod.getInstrumentContainer().getSample(0);
        assertNotNull(s0);
        assertEquals("Lead 16bit", s0.name);
        assertEquals(16, s0.sampleLength);
        assertEquals(32, s0.fineTune);
        assertEquals(2, s0.loopStart);
        assertEquals(12, s0.loopStop);
        assertEquals(ModConstants.LOOP_ON | ModConstants.LOOP_IS_PINGPONG, s0.loopType);
        assertTrue((s0.sampleType & ModConstants.SM_16BIT) != 0);
        assertTrue((s0.sampleType & ModConstants.SM_BigEndian) != 0);

        Pattern pat = mod.getPatternContainer().getPattern(0);
        assertEquals("Intro", pat.getPatternName());
        assertEquals(8, pat.getRowCount());

        // Row 0, Ch 0: note 49, sample offset 0x04
        PatternElement r0c0 = pat.getPatternElement(0, 0);
        assertEquals(49, r0c0.getNoteIndex());
        assertEquals(0x09, r0c0.getEffect());
        assertEquals(0x04, r0c0.getEffectOp());

        // Row 1, Ch 0: reverse sample -> X9F (0x21, 0x9F)
        PatternElement r1c0 = pat.getPatternElement(1, 0);
        assertEquals(0x21, r1c0.getEffect());
        assertEquals(0x9F, r1c0.getEffectOp());

        // Row 2, Ch 0: panning 0x10 -> 255
        PatternElement r2c0 = pat.getPatternElement(2, 0);
        assertEquals(0x08, r2c0.getEffect());
        assertEquals(255, r2c0.getEffectOp());
    }

    @Test
    void testInvalidHeaderThrows(@TempDir Path tempDir) throws IOException {
        Path badFile = tempDir.resolve("bad.med");
        Files.write(badFile, new byte[64]);

        OctaMEDMod mod = new OctaMEDMod();
        try (ModfileInputStream in = new ModfileInputStream(badFile.toFile())) {
            assertThrows(IOException.class, () -> mod.loadModFile(in));
        }
    }
}
