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


class Composer669ModTest {

    private static void writePadded(ByteArrayOutputStream out, String text, int len, byte pad) {
        byte[] src = text.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i < len; i++) {
            out.write(i < src.length ? src[i] : pad);
        }
    }

    private static void writeU32LE(ByteArrayOutputStream out, long val) {
        out.write((int) (val & 0xFF));
        out.write((int) ((val >> 8) & 0xFF));
        out.write((int) ((val >> 16) & 0xFF));
        out.write((int) ((val >> 24) & 0xFF));
    }

    private static void writeCell(ByteArrayOutputStream out, int noteInstr, int instrVol, int effParam) {
        out.write(noteInstr & 0xFF);
        out.write(instrVol & 0xFF);
        out.write(effParam & 0xFF);
    }

    /**
     * Builds a synthetic 669 module ("if" or "JN") with 2 samples and 1 pattern.
     */
    private static byte[] build669Module(String magic, int patTempo, int patBreak) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // Header (497 bytes)
        out.writeBytes(magic.getBytes(StandardCharsets.ISO_8859_1));
        writePadded(out, "Test 669 Song", 36, (byte) ' ');
        writePadded(out, "Second Line", 36, (byte) ' ');
        writePadded(out, "Third Line", 36, (byte) ' ');
        out.write(2); // 2 samples
        out.write(1); // 1 pattern
        out.write(0); // restartPos = 0

        // orders[128]
        out.write(0);
        for (int i = 1; i < 128; i++) {
            out.write(0xFF);
        }

        // tempoList[128]
        out.write(patTempo);
        for (int i = 1; i < 128; i++) {
            out.write(4);
        }

        // breaks[128]
        out.write(patBreak);
        for (int i = 1; i < 128; i++) {
            out.write(63);
        }

        // Sample 1: 16 bytes, loop 4..12
        writePadded(out, "BASS.SMP", 13, (byte) 0);
        writeU32LE(out, 16);
        writeU32LE(out, 4);
        writeU32LE(out, 12);

        // Sample 2: 16 bytes, invalid loopStart=0 & loopEnd > length -> no loop
        writePadded(out, "SNARE.SMP", 13, (byte) 0);
        writeU32LE(out, 16);
        writeU32LE(out, 0);
        writeU32LE(out, 0xFFFFF);

        // Pattern 0: 64 rows * 8 channels * 3 bytes
        for (int row = 0; row < 64; row++) {
            for (int chn = 0; chn < 8; chn++) {
                if (row == 0 && chn == 0) {
                    // note 12 (C-4 -> rawNote 48 -> noteIndex 49), instr 0 (-> 1), vol 15 (-> 64), eff 0x04 (porta up 4)
                    int noteInstr = (12 << 2) | 0;
                    int instrVol = (0 << 4) | 15;
                    writeCell(out, noteInstr, instrVol, 0x04);
                } else if (row == 0 && chn == 1) {
                    // note 24 (C-5 -> noteIndex 61), instr 1 (-> 2), vol 8, eff 0x35 (freq adjust -> fine porta up 0xF5)
                    int noteInstr = (24 << 2) | 0;
                    int instrVol = (1 << 4) | 8;
                    writeCell(out, noteInstr, instrVol, 0x35);
                } else if (row == 0 && chn == 2) {
                    // note 12, instr 0, vol 10, eff 0x73 (retrig 3 - UNIS 669 only)
                    int noteInstr = (12 << 2) | 0;
                    int instrVol = (0 << 4) | 10;
                    writeCell(out, noteInstr, instrVol, 0x73);
                } else if (row == 1 && chn == 0) {
                    // volume-only (0xFE), vol 7, eff 0x43 (vibrato -> 0x33)
                    writeCell(out, 0xFE, 7, 0x43);
                } else if (row == 1 && chn == 1) {
                    // empty note/vol (0xFF), eff 0x60 (balance fine slide left -> 0x4F, persists to row 2!)
                    writeCell(out, 0xFF, 0x00, 0x60);
                } else {
                    // empty cell
                    writeCell(out, 0xFF, 0x00, 0xFF);
                }
            }
        }

        // Sample 1 data (16 bytes unsigned 8-bit)
        for (int i = 0; i < 16; i++) {
            out.write((int) (128 + Math.sin(i * Math.PI / 8.0) * 100));
        }
        // Sample 2 data (16 bytes unsigned 8-bit)
        for (int i = 0; i < 16; i++) {
            out.write((int) (128 + Math.cos(i * Math.PI / 8.0) * 100));
        }

        return out.toByteArray();
    }

    @Test
    void testCheckLoadingPossibleAndSpiDiscovery(@TempDir Path tempDir) throws IOException {
        byte[] dataIf = build669Module("if", 5, 31);
        byte[] dataJn = build669Module("JN", 5, 31);
        Composer669Mod loader = new Composer669Mod();

        assertTrue(loader.checkLoadingPossible(new ByteArrayInputStream(dataIf)));
        assertTrue(loader.checkLoadingPossible(new ByteArrayInputStream(dataJn)));

        // Reject plain text starting with "if"
        byte[] textFile = new byte[600];
        textFile[0] = 'i';
        textFile[1] = 'f';
        for (int i = 2; i < textFile.length; i++) {
            textFile[i] = 'a';
        }
        assertFalse(loader.checkLoadingPossible(new ByteArrayInputStream(textFile)));

        // SPI discovery via ModuleFactory
        Module fromExt = ModuleFactory.getModuleFromExtension("669");
        assertInstanceOf(Composer669Mod.class, fromExt);

        Module fromStream = ModuleFactory.getModuleFromStream(new ByteArrayInputStream(dataIf));
        assertInstanceOf(Composer669Mod.class, fromStream);

        Path file = tempDir.resolve("test.669");
        Files.write(file, dataIf);
        Module loaded = ModuleFactory.getInstance(file.toFile());
        assertInstanceOf(Composer669Mod.class, loaded);
        assertEquals("Test 669 Song", loaded.getSongName());
    }

    @Test
    void testLoadComposer669Details(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("composer.669");
        Files.write(file, build669Module("if", 6, 31));

        Composer669Mod mod = new Composer669Mod();
        try (ModfileInputStream in = new ModfileInputStream(file.toFile())) {
            assertTrue(mod.checkLoadingPossible(in));
            mod.loadModFile(in);
        }

        assertEquals("Test 669 Song", mod.getSongName());
        assertEquals("Composer 669", mod.getTrackerName());
        assertEquals("669", mod.getModID());
        assertEquals("Test 669 Song\nSecond Line\nThird Line", mod.getSongMessage());
        assertEquals(8, mod.getNChannels());
        assertEquals(1, mod.getNPattern());
        assertEquals(2, mod.getNSamples());
        assertEquals(1, mod.getSongLength());
        assertEquals(0, mod.getSongRestart());
        assertEquals(4, mod.getTempo());
        assertEquals(78, mod.getBPMSpeed());
        assertEquals(ModConstants.MODTYPE_S3M, mod.getModType());
        assertEquals(ModConstants.STM_S3M_TABLE, mod.getFrequencyTable());

        // Panning alternating 0x30 / 0xD0
        for (int chn = 0; chn < 8; chn++) {
            assertEquals(((chn & 1) != 0) ? 0xD0 : 0x30, mod.getPanningValue(chn));
        }

        // Sample 1: looped 4..12
        Sample s1 = mod.getInstrumentContainer().getSample(0);
        assertNotNull(s1);
        assertEquals("BASS.SMP", s1.name);
        assertEquals(16, s1.sampleLength);
        assertEquals(4, s1.loopStart);
        assertEquals(12, s1.loopStop);
        assertEquals(ModConstants.LOOP_ON, s1.loopType);
        assertEquals(ModConstants.SM_PCMU, s1.sampleType);

        // Sample 2: loopEnd > length with loopStart == 0 -> loop disabled
        Sample s2 = mod.getInstrumentContainer().getSample(1);
        assertNotNull(s2);
        assertEquals("SNARE.SMP", s2.name);
        assertEquals(0, s2.loopType);
        assertEquals(0, s2.loopStop);

        // Pattern checks
        Pattern pat = mod.getPatternContainer().getPattern(0);
        assertEquals(64, pat.getRowCount());

        // Row 0, Ch 0: note C-4 (49), instr 1, vol 64, porta up 0x04
        PatternElement r0c0 = pat.getPatternElement(0, 0);
        assertEquals(49, r0c0.getNoteIndex());
        assertEquals(1, r0c0.getInstrument());
        assertEquals(0x01, r0c0.getVolumeEffect());
        assertEquals(64, r0c0.getVolumeEffectOp());
        assertEquals(0x06, r0c0.getEffect());
        assertEquals(0x04, r0c0.getEffectOp());

        // Row 0, Ch 1: freq adjust 0x35 -> fine porta up (0x06, 0xF5)
        PatternElement r0c1 = pat.getPatternElement(0, 1);
        assertEquals(61, r0c1.getNoteIndex());
        assertEquals(2, r0c1.getInstrument());
        assertEquals(0x06, r0c1.getEffect());
        assertEquals(0xF5, r0c1.getEffectOp());

        // Row 0, Ch 2: retrig ignored in non-extended "if" 669; speed 6 written to first free channel (ch 2)
        PatternElement r0c2 = pat.getPatternElement(0, 2);
        assertEquals(0x01, r0c2.getEffect()); // CMD_SPEED from tempoList[0] = 6
        assertEquals(6, r0c2.getEffectOp());

        // Row 1, Ch 0: volume-only (0xFE) + vibrato 0x43 -> 0x08, 0x33
        PatternElement r1c0 = pat.getPatternElement(1, 0);
        assertEquals(0, r1c0.getNoteIndex());
        assertEquals(0x01, r1c0.getVolumeEffect());
        assertEquals((7 * 64 + 8) / 15, r1c0.getVolumeEffectOp());
        assertEquals(0x08, r1c0.getEffect());
        assertEquals(0x33, r1c0.getEffectOp());

        // Row 1 & Row 2, Ch 1: balance fine slide left (0x10, 0x4F) persists across rows
        PatternElement r1c1 = pat.getPatternElement(1, 1);
        assertEquals(0x10, r1c1.getEffect());
        assertEquals(0x4F, r1c1.getEffectOp());
        PatternElement r2c1 = pat.getPatternElement(2, 1);
        assertEquals(0x10, r2c1.getEffect());
        assertEquals(0x4F, r2c1.getEffectOp());

        // Row 31, Ch 0: pattern break from breaks[0] = 31
        PatternElement r31c0 = pat.getPatternElement(31, 0);
        assertEquals(0x03, r31c0.getEffect());
        assertEquals(0, r31c0.getEffectOp());

        // Verify mixer renders audio without error
        BasicModMixer mixer = mod.getModMixer(44100, ModConstants.INTERPOLATION_LINEAR, ModConstants.AMIGAEMULATION_NONE, ModConstants.PLAYER_LOOP_DEACTIVATED, 0);
        assertNotNull(mixer);
        long[] left = new long[512];
        long[] right = new long[512];
        int count = mixer.mixIntoBuffer(left, right, 512);
        assertTrue(count > 0);
    }

    @Test
    void testLoadUnis669ExtendedRetrig(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("unis.669");
        Files.write(file, build669Module("JN", 5, 63));

        Composer669Mod mod = new Composer669Mod();
        try (ModfileInputStream in = new ModfileInputStream(file.toFile())) {
            mod.loadModFile(in);
        }

        assertEquals("UNIS 669", mod.getTrackerName());
        Pattern pat = mod.getPatternContainer().getPattern(0);

        // In UNIS 669 ("JN"), retrig on row 0 ch 2 is kept
        PatternElement r0c2 = pat.getPatternElement(0, 2);
        assertEquals(0x11, r0c2.getEffect()); // CMD_RETRIG
        assertEquals(3, r0c2.getEffectOp());

        // Speed 5 is written to ch 3 (first free channel)
        PatternElement r0c3 = pat.getPatternElement(0, 3);
        assertEquals(0x01, r0c3.getEffect());
        assertEquals(5, r0c3.getEffectOp());
    }

    @Test
    void testInvalidHeaderThrows(@TempDir Path tempDir) throws IOException {
        Path badFile = tempDir.resolve("bad.669");
        Files.write(badFile, new byte[512]);

        Composer669Mod mod = new Composer669Mod();
        try (ModfileInputStream in = new ModfileInputStream(badFile.toFile())) {
            assertThrows(IOException.class, () -> mod.loadModFile(in));
        }
    }
}
