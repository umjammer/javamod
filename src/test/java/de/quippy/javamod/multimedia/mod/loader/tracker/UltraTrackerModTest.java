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


class UltraTrackerModTest {

    private static void writePadded(ByteArrayOutputStream out, String text, int len) {
        byte[] src = text.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i < len; i++) {
            out.write(i < src.length ? src[i] : ' ');
        }
    }

    private static void writeU16LE(ByteArrayOutputStream out, int val) {
        out.write(val & 0xFF);
        out.write((val >> 8) & 0xFF);
    }

    private static void writeU32LE(ByteArrayOutputStream out, long val) {
        out.write((int) (val & 0xFF));
        out.write((int) ((val >> 8) & 0xFF));
        out.write((int) ((val >> 16) & 0xFF));
        out.write((int) ((val >> 24) & 0xFF));
    }

    private static void writeEvent(ByteArrayOutputStream out, int note, int instr, int cmd1, int cmd2, int para1, int para2) {
        out.write(note & 0xFF);
        out.write(instr & 0xFF);
        out.write(((cmd2 & 0x0F) << 4) | (cmd1 & 0x0F));
        out.write(para1 & 0xFF);
        out.write(para2 & 0xFF);
    }

    private static void writeRepeatEvent(ByteArrayOutputStream out, int repeat, int note, int instr, int cmd1, int cmd2, int para1, int para2) {
        out.write(0xFC);
        out.write(repeat & 0xFF);
        writeEvent(out, note, instr, cmd1, cmd2, para1, para2);
    }

    /**
     * Builds a synthetic ULT v4 module with 2 samples (8-bit sustain loop & 16-bit ping-pong sustain loop),
     * 2 channels, 1 pattern, song message, and various ULT effects.
     */
    private static byte[] buildUltV4Module() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // Header (48 bytes)
        out.writeBytes("MAS_UTrack_V00".getBytes(StandardCharsets.ISO_8859_1));
        out.write('4'); // v1.6
        writePadded(out, "Test ULT Song", 32);
        out.write(2); // 2 lines of message

        // Song message (2 * 32 bytes)
        writePadded(out, "Line One", 32);
        writePadded(out, "Line Two", 32);

        // Number of samples
        out.write(2);

        // Sample 1: 8-bit signed, sustain loop, speed 8363, finetune 0, volume 255
        writePadded(out, "Kick 8bit", 32);
        writePadded(out, "KICK.SMP", 12);
        writeU32LE(out, 4);   // loopStart
        writeU32LE(out, 12);  // loopEnd
        writeU32LE(out, 0);   // sizeStart
        writeU32LE(out, 16);  // sizeEnd (16 frames)
        out.write(255);       // volume
        out.write(8);         // ULT_LOOP
        writeU16LE(out, 8363); // speed
        writeU16LE(out, 0);    // finetune

        // Sample 2: 16-bit signed, ping-pong sustain loop, speed 11025, finetune +16384
        writePadded(out, "Lead 16bit", 32);
        writePadded(out, "LEAD.SMP", 12);
        writeU32LE(out, 8);   // loopStart (byte offset -> 4 frames)
        writeU32LE(out, 24);  // loopEnd (byte offset -> 12 frames)
        writeU32LE(out, 100); // sizeStart
        writeU32LE(out, 116); // sizeEnd (16 frames)
        out.write(128);       // volume -> ~32
        out.write(4 | 8 | 16); // ULT_16BIT | ULT_LOOP | ULT_PINGPONGLOOP
        writeU16LE(out, 11025); // speed
        writeU16LE(out, 0);     // finetune

        // Order list (256 bytes): pattern 0, then 0xFF end marker
        out.write(0);
        for (int i = 1; i < 256; i++) {
            out.write(0xFF);
        }

        // numChannels - 1 = 1 (2 channels), numPats - 1 = 0 (1 pattern)
        out.write(1);
        out.write(0);

        // Channel panning (v3+): ch0 = 0x02, ch1 = 0x0D
        out.write(0x02);
        out.write(0x0D);

        // Pattern 0, Channel 0 (64 rows)
        // Row 0: note 37 (C-5 -> noteIndex 61), instr 1, cmd1=0xC (volume8=200), cmd2=0xF (tempo=140)
        writeEvent(out, 37, 1, 0x0C, 0x0F, 200, 140);
        // Row 1: no note, instr 0, cmd1=0x5 (param=0x0C -> keyoff), cmd2=0x0 (none)
        writeEvent(out, 0, 0, 0x05, 0x00, 0x0C, 0x00);
        // Row 2: note 25 (C-4 -> noteIndex 49), instr 2, cmd1=0xB (panning=0x08 -> 0x88), cmd2=0xD (pattern break BCD 0x12 -> 12)
        writeEvent(out, 25, 2, 0x0B, 0x0D, 0x08, 0x12);
        // Row 3: speed 0 (triggers post-fix -> speed 6 + tempo 125)
        writeEvent(out, 0, 0, 0x0F, 0x00, 0x00, 0x00);
        // Row 4: dual sample offset (cmd1=0x9, cmd2=0x9) -> ((0x04<<8)|0x40)>>6 = 0x11
        writeEvent(out, 37, 1, 0x09, 0x09, 0x40, 0x04);
        // Row 5: extended E8x -> S6x (pattern delay frame) in v4
        writeEvent(out, 0, 0, 0x0E, 0x00, 0x83, 0x00);
        // Rows 6..63: 58 empty rows via RLE repeat
        writeRepeatEvent(out, 58, 0, 0, 0, 0, 0, 0);

        // Pattern 0, Channel 1 (64 rows)
        // Row 0: vibrato(0) + volslide(0x02) -> combined VIBRATOVOL (0x0B, 0x02)
        writeEvent(out, 37, 2, 0x04, 0x0A, 0x00, 0x02);
        // Row 1: play backwards 5x2 -> S9F
        writeEvent(out, 0, 0, 0x05, 0x00, 0x02, 0x00);
        // Rows 2..63: 62 empty rows via RLE repeat
        writeRepeatEvent(out, 62, 0, 0, 0, 0, 0, 0);

        // Sample 1 data: 16 bytes signed 8-bit
        for (int i = 0; i < 16; i++) {
            out.write((byte) (Math.sin(i * Math.PI / 8.0) * 100));
        }

        // Sample 2 data: 16 frames * 2 bytes signed 16-bit LE
        for (int i = 0; i < 16; i++) {
            short s = (short) (Math.sin(i * Math.PI / 8.0) * 16000);
            writeU16LE(out, s);
        }

        return out.toByteArray();
    }

    /**
     * Builds a minimal ULT v2 module (<1.4 / 1.4 without speed field or v3+ panning).
     */
    private static byte[] buildUltV2Module() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("MAS_UTrack_V00".getBytes(StandardCharsets.ISO_8859_1));
        out.write('2'); // v1.4
        writePadded(out, "Old ULT", 32);
        out.write(0); // no message

        out.write(1); // 1 sample (64 bytes, no speed field)
        writePadded(out, "OldSample", 32);
        writePadded(out, "OLD.SMP", 12);
        writeU32LE(out, 0);
        writeU32LE(out, 0);
        writeU32LE(out, 0);
        writeU32LE(out, 8);
        out.write(255);
        out.write(0);
        writeU16LE(out, 0); // finetune only (64 bytes total)

        out.write(0);
        for (int i = 1; i < 256; i++) {
            out.write(0xFF);
        }

        out.write(1); // 2 channels
        out.write(0); // 1 pattern
        // No panning bytes in v2!

        // Ch 0: 64 empty rows
        writeRepeatEvent(out, 64, 0, 0, 0, 0, 0, 0);
        // Ch 1: 64 empty rows
        writeRepeatEvent(out, 64, 0, 0, 0, 0, 0, 0);

        // 8 bytes of sample data
        for (int i = 0; i < 8; i++) {
            out.write(i * 10);
        }
        return out.toByteArray();
    }

    @Test
    void testCheckLoadingPossibleAndSpiDiscovery(@TempDir Path tempDir) throws IOException {
        byte[] data = buildUltV4Module();
        UltraTrackerMod loader = new UltraTrackerMod();

        assertTrue(loader.checkLoadingPossible(new ByteArrayInputStream(data)));

        byte[] badVersion = data.clone();
        badVersion[14] = '5';
        assertFalse(loader.checkLoadingPossible(new ByteArrayInputStream(badVersion)));

        byte[] badMagic = "NOT_A_ULT_FILE!".getBytes(StandardCharsets.ISO_8859_1);
        assertFalse(loader.checkLoadingPossible(new ByteArrayInputStream(badMagic)));

        // SPI discovery via ModuleFactory
        Module fromExt = ModuleFactory.getModuleFromExtension("ult");
        assertInstanceOf(UltraTrackerMod.class, fromExt);

        Module fromStream = ModuleFactory.getModuleFromStream(new ByteArrayInputStream(data));
        assertInstanceOf(UltraTrackerMod.class, fromStream);

        Path ultFile = tempDir.resolve("test.ult");
        Files.write(ultFile, data);
        Module loaded = ModuleFactory.getInstance(ultFile.toFile());
        assertInstanceOf(UltraTrackerMod.class, loaded);
        assertEquals("Test ULT Song", loaded.getSongName());
    }

    @Test
    void testLoadUltV4Details(@TempDir Path tempDir) throws IOException {
        Path ultFile = tempDir.resolve("v4.ult");
        Files.write(ultFile, buildUltV4Module());

        UltraTrackerMod mod = new UltraTrackerMod();
        try (ModfileInputStream in = new ModfileInputStream(ultFile.toFile())) {
            assertTrue(mod.checkLoadingPossible(in));
            mod.loadModFile(in);
        }

        assertEquals("Test ULT Song", mod.getSongName());
        assertEquals("UltraTracker 1.6", mod.getTrackerName());
        assertEquals("ULT", mod.getModID());
        assertEquals("Line One\nLine Two", mod.getSongMessage());
        assertEquals(2, mod.getNChannels());
        assertEquals(1, mod.getNPattern());
        assertEquals(2, mod.getNSamples());
        assertEquals(1, mod.getSongLength());
        assertEquals(0, mod.getArrangement()[0]);
        assertEquals(ModConstants.MODTYPE_IT, mod.getModType());
        assertEquals(ModConstants.IT_AMIGA_TABLE, mod.getFrequencyTable());

        // Panning
        assertEquals((0x02 << 4) + 8, mod.getPanningValue(0));
        assertEquals((0x0D << 4) + 8, mod.getPanningValue(1));

        // Sample 1 (8-bit sustain loop)
        Sample s1 = mod.getInstrumentContainer().getSample(0);
        assertNotNull(s1);
        assertEquals("Kick 8bit", s1.name);
        assertEquals("KICK.SMP", s1.dosFileName);
        assertEquals(16, s1.sampleLength);
        assertEquals(64, s1.volume);
        assertEquals(8363 * 2, s1.baseFrequency);
        assertEquals(4, s1.sustainLoopStart);
        assertEquals(12, s1.sustainLoopStop);
        assertEquals(ModConstants.LOOP_SUSTAIN_ON, s1.loopType);
        assertNotNull(s1.sampleL);

        // Sample 2 (16-bit ping-pong sustain loop)
        Sample s2 = mod.getInstrumentContainer().getSample(1);
        assertNotNull(s2);
        assertEquals("Lead 16bit", s2.name);
        assertEquals(16, s2.sampleLength);
        assertEquals(32, s2.volume);
        assertEquals(11025 * 2, s2.baseFrequency);
        assertEquals(4, s2.sustainLoopStart);
        assertEquals(12, s2.sustainLoopStop);
        assertEquals(ModConstants.LOOP_SUSTAIN_ON | ModConstants.LOOP_SUSTAIN_IS_PINGPONG, s2.loopType);
        assertTrue((s2.sampleType & ModConstants.SM_16BIT) != 0);

        // Pattern checks
        Pattern pat = mod.getPatternContainer().getPattern(0);
        assertEquals(64, pat.getRowCount());

        // Row 0, Ch 0: note C-5 (61), instr 1, vol=50 (200/4), tempo=140
        PatternElement r0c0 = pat.getPatternElement(0, 0);
        assertEquals(61, r0c0.getNoteIndex());
        assertEquals(1, r0c0.getInstrument());
        assertEquals(0x01, r0c0.getVolumeEffect()); // VOLCMD_VOLUME
        assertEquals(50, r0c0.getVolumeEffectOp());
        assertEquals(0x14, r0c0.getEffect()); // CMD_TEMPO
        assertEquals(140, r0c0.getEffectOp());

        // Row 1, Ch 0: 5xC -> KEY_OFF
        PatternElement r1c0 = pat.getPatternElement(1, 0);
        assertEquals(ModConstants.KEY_OFF, r1c0.getNoteIndex());
        assertEquals(0, r1c0.getEffect());

        // Row 2, Ch 0: panning in vol column (0x88 / 4 = 34), pattern break 12 in effect column
        PatternElement r2c0 = pat.getPatternElement(2, 0);
        assertEquals(49, r2c0.getNoteIndex());
        assertEquals(2, r2c0.getInstrument());
        assertEquals(0x08, r2c0.getVolumeEffect()); // VOLCMD_PANNING
        assertEquals(34, r2c0.getVolumeEffectOp());
        assertEquals(0x03, r2c0.getEffect()); // CMD_PATTERNBREAK
        assertEquals(12, r2c0.getEffectOp());

        // Row 3: speed 0 post-fixed to speed 6 on ch0 and tempo 125 written to ch1
        PatternElement r3c0 = pat.getPatternElement(3, 0);
        assertEquals(0x01, r3c0.getEffect()); // CMD_SPEED
        assertEquals(6, r3c0.getEffectOp());
        PatternElement r3c1 = pat.getPatternElement(3, 1);
        assertEquals(0x14, r3c1.getEffect()); // CMD_TEMPO
        assertEquals(125, r3c1.getEffectOp());

        // Row 4, Ch 0: dual offset -> 0x11
        PatternElement r4c0 = pat.getPatternElement(4, 0);
        assertEquals(0x0F, r4c0.getEffect());
        assertEquals(0x11, r4c0.getEffectOp());

        // Row 5, Ch 0: E83 -> S63
        PatternElement r5c0 = pat.getPatternElement(5, 0);
        assertEquals(0x13, r5c0.getEffect());
        assertEquals(0x63, r5c0.getEffectOp());

        // Row 0, Ch 1: vibrato(0) + volslide(0x02) -> VIBRATOVOL (0x0B, 0x02)
        PatternElement r0c1 = pat.getPatternElement(0, 1);
        assertEquals(0x0B, r0c1.getEffect());
        assertEquals(0x02, r0c1.getEffectOp());

        // Row 1, Ch 1: 5x2 -> S9F (play backwards)
        PatternElement r1c1 = pat.getPatternElement(1, 1);
        assertEquals(0x13, r1c1.getEffect());
        assertEquals(0x9F, r1c1.getEffectOp());

        // Verify mixer renders audio frames without error
        BasicModMixer mixer = mod.getModMixer(44100, ModConstants.INTERPOLATION_LINEAR, ModConstants.AMIGAEMULATION_NONE, ModConstants.PLAYER_LOOP_DEACTIVATED, 0);
        assertNotNull(mixer);
        long[] left = new long[512];
        long[] right = new long[512];
        int count = mixer.mixIntoBuffer(left, right, 512);
        assertTrue(count > 0);
    }

    @Test
    void testLoadUltV2DefaultPanningAndSpeed(@TempDir Path tempDir) throws IOException {
        Path ultFile = tempDir.resolve("v2.ult");
        Files.write(ultFile, buildUltV2Module());

        UltraTrackerMod mod = new UltraTrackerMod();
        try (ModfileInputStream in = new ModfileInputStream(ultFile.toFile())) {
            mod.loadModFile(in);
        }

        assertEquals("Old ULT", mod.getSongName());
        assertEquals("UltraTracker 1.4", mod.getTrackerName());
        assertEquals(64, mod.getPanningValue(0));
        assertEquals(192, mod.getPanningValue(1));
        assertEquals(ModConstants.BASEFREQUENCY * 2, mod.getInstrumentContainer().getSample(0).baseFrequency);
        assertEquals(8, mod.getInstrumentContainer().getSample(0).sampleLength);
    }

    @Test
    void testInvalidHeaderThrows(@TempDir Path tempDir) throws IOException {
        Path badFile = tempDir.resolve("bad.ult");
        Files.write(badFile, new byte[64]);

        UltraTrackerMod mod = new UltraTrackerMod();
        try (ModfileInputStream in = new ModfileInputStream(badFile.toFile())) {
            assertThrows(IOException.class, () -> mod.loadModFile(in));
        }
    }
}
