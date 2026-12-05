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


class GeneralDigitalMusicModTest {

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

    private static void writePaddedNull(ByteArrayOutputStream out, String text, int len) {
        byte[] src = text.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i < len; i++) {
            out.write(i < src.length ? src[i] : 0);
        }
    }

    private static byte[] buildGdmModule() {
        // Build pattern 0 data first to know its length
        ByteArrayOutputStream pat0 = new ByteArrayOutputStream();
        // Row 0:
        // Ch 0: note + effect: note = (4<<4)|0 + 1 = 0x41 (C-5 -> rawNote=60, noteIndex=61), instr 1;
        //       effect1 = 0x0C | 0x20 (CMD_VOLUME + MORE), param 50; effect2 = 0x1F (CMD_TEMPO), param 140
        pat0.write(0 | 0x20 | 0x40);
        pat0.write(0x41); // note C-5
        pat0.write(1);    // instr 1
        pat0.write(0x0C | 0x20);
        pat0.write(50);
        pat0.write(0x1F);
        pat0.write(140);
        // Ch 1: effect only: 0x0E (CMD_MODCMDEX) param 0x83 -> extra fine porta up (0x06, 0xE3)
        pat0.write(1 | 0x40);
        pat0.write(0x0E);
        pat0.write(0x83);
        // Ch 2: effect only: 0x1E (CMD_S3MCMDEX) param 0x01 -> surround (0x13, 0x91)
        pat0.write(2 | 0x40);
        pat0.write(0x1E);
        pat0.write(0x01);
        // End of row 0
        pat0.write(0x00);

        // Row 1:
        // Ch 0: effect1 = 0x1E | 0x20 (4-bit pan 0x88 -> vol pan), effect2 = 0x01 (porta up 0xF0 -> clamped 0xDF)
        pat0.write(0 | 0x40);
        pat0.write(0x1E | 0x20);
        pat0.write(0x88);
        pat0.write(0x01);
        pat0.write(0xF0);
        // End of row 1
        pat0.write(0x00);

        // Remaining 62 empty rows
        for (int r = 2; r < 64; r++) {
            pat0.write(0x00);
        }
        byte[] pat0Bytes = pat0.toByteArray();
        int pat0BlockSize = 2 + pat0Bytes.length;

        byte[] messageBytes = "GDM Comment Line".getBytes(StandardCharsets.ISO_8859_1);

        int orderOffset = 157;
        int orderSize = 2; // lastOrder = 1 (pat 0, 0xFF end)
        int patternOffset = orderOffset + orderSize;
        int sampleHeaderOffset = patternOffset + pat0BlockSize;
        int sampleDataOffset = sampleHeaderOffset + 2 * 62; // 2 samples
        int sampleDataSize = 16 + 32; // 16 bytes (8-bit) + 32 bytes (16 frames 16-bit)
        int messageOffset = sampleDataOffset + sampleDataSize;

        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // GDMFileHeader (157 bytes)
        out.write('G'); out.write('D'); out.write('M'); out.write(0xFE);
        writePaddedNull(out, "Test GDM Song", 32);
        writePaddedNull(out, "Test Composer", 32);
        out.write(13); out.write(10); out.write(26);
        out.writeBytes("GMFS".getBytes(StandardCharsets.ISO_8859_1));
        out.write(1); // formatMajorVer
        out.write(0); // formatMinorVer
        writeU16LE(out, 0); // trackerID (2GDM)
        out.write(1); // trackerMajorVer
        out.write(15); // trackerMinorVer
        // panMap[32]: 3 channels (0=left, 15=right, 16=surround), rest 0xFF
        out.write(0);
        out.write(15);
        out.write(16);
        for (int i = 3; i < 32; i++) out.write(0xFF);
        out.write(64);  // masterVol
        out.write(6);   // tempo (speed)
        out.write(125); // bpm
        writeU16LE(out, 3); // originalFormat = 3 (S3M)
        writeU32LE(out, orderOffset);
        out.write(1); // lastOrder = 1
        writeU32LE(out, patternOffset);
        out.write(0); // lastPattern = 0
        writeU32LE(out, sampleHeaderOffset);
        writeU32LE(out, sampleDataOffset);
        out.write(1); // lastSample = 1 (2 samples)
        writeU32LE(out, messageOffset);
        writeU32LE(out, messageBytes.length);
        writeU32LE(out, 0); // scrollyScriptOffset
        writeU16LE(out, 0); // scrollyScriptLength
        writeU32LE(out, 0); // textGraphicOffset
        writeU16LE(out, 0); // textGraphicLength

        // Orders
        out.write(0);
        out.write(0xFF);

        // Pattern 0
        writeU16LE(out, pat0BlockSize);
        out.writeBytes(pat0Bytes);

        // Sample 1 header (62 bytes): 8-bit unsigned, loop 4..13 (-> loopEnd 12), vol 55, pan 12
        writePaddedNull(out, "Kick 8bit", 32);
        writePaddedNull(out, "KICK.SMP", 12);
        out.write(0); // emsHandle
        writeU32LE(out, 16); // length
        writeU32LE(out, 4);  // loopBegin
        writeU32LE(out, 13); // loopEnd (+1)
        out.write(0x01 | 0x04 | 0x08); // loop | vol | pan
        writeU16LE(out, 8363); // c4Hertz
        out.write(55); // volume
        out.write(12); // panning -> 12*16+8 = 200

        // Sample 2 header (62 bytes): 16-bit unsigned, no loop, default vol 64
        writePaddedNull(out, "Lead 16bit", 32);
        writePaddedNull(out, "LEAD.SMP", 12);
        out.write(0);
        writeU32LE(out, 32); // 32 bytes = 16 frames
        writeU32LE(out, 0);
        writeU32LE(out, 0);
        out.write(0x02 | 0x04); // 16bit | vol
        writeU16LE(out, 11025);
        out.write(64);
        out.write(0xFF);

        // Sample 1 data (16 bytes unsigned 8-bit)
        for (int i = 0; i < 16; i++) {
            out.write((int) (128 + Math.sin(i * Math.PI / 8.0) * 100));
        }
        // Sample 2 data (16 frames * 2 bytes unsigned 16-bit LE)
        for (int i = 0; i < 16; i++) {
            int s = (int) (32768 + Math.sin(i * Math.PI / 8.0) * 16000);
            writeU16LE(out, s);
        }

        // Message
        out.writeBytes(messageBytes);

        return out.toByteArray();
    }

    @Test
    void testCheckLoadingPossibleAndSpiDiscovery(@TempDir Path tempDir) throws IOException {
        byte[] data = buildGdmModule();
        GeneralDigitalMusicMod loader = new GeneralDigitalMusicMod();

        assertTrue(loader.checkLoadingPossible(new ByteArrayInputStream(data)));

        byte[] bad = data.clone();
        bad[71] = 'X';
        assertFalse(loader.checkLoadingPossible(new ByteArrayInputStream(bad)));

        // SPI discovery via ModuleFactory
        assertInstanceOf(GeneralDigitalMusicMod.class, ModuleFactory.getModuleFromExtension("gdm"));
        assertInstanceOf(GeneralDigitalMusicMod.class, ModuleFactory.getModuleFromStream(new ByteArrayInputStream(data)));

        Path file = tempDir.resolve("test.gdm");
        Files.write(file, data);
        Module loaded = ModuleFactory.getInstance(file.toFile());
        assertInstanceOf(GeneralDigitalMusicMod.class, loaded);
        assertEquals("Test GDM Song", loaded.getSongName());
    }

    @Test
    void testLoadGdmDetails(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("song.gdm");
        Files.write(file, buildGdmModule());

        GeneralDigitalMusicMod mod = new GeneralDigitalMusicMod();
        try (ModfileInputStream in = new ModfileInputStream(file.toFile())) {
            assertTrue(mod.checkLoadingPossible(in));
            mod.loadModFile(in);
        }

        assertEquals("Test GDM Song", mod.getSongName());
        assertEquals("Test Composer", mod.getAuthor());
        assertEquals("GDM", mod.getModID());
        assertEquals("BWSB 2GDM 1.0 (Scream Tracker 3)", mod.getTrackerName());
        assertEquals("GDM Comment Line", mod.getSongMessage());
        assertEquals(3, mod.getNChannels());
        assertEquals(1, mod.getNPattern());
        assertEquals(2, mod.getNSamples());
        assertEquals(1, mod.getSongLength());
        assertEquals(6, mod.getTempo());
        assertEquals(125, mod.getBPMSpeed());

        // Panning map: 0 -> 8, 15 -> 248, 16 -> CHANNEL_IS_SURROUND
        assertEquals(8, mod.getPanningValue(0));
        assertEquals(248, mod.getPanningValue(1));
        assertEquals(ModConstants.CHANNEL_IS_SURROUND, mod.getPanningValue(2));

        // Sample 1
        Sample s1 = mod.getInstrumentContainer().getSample(0);
        assertNotNull(s1);
        assertEquals("Kick 8bit", s1.name);
        assertEquals("KICK.SMP", s1.dosFileName);
        assertEquals(16, s1.sampleLength);
        assertEquals(4, s1.loopStart);
        assertEquals(12, s1.loopStop);
        assertEquals(ModConstants.LOOP_ON, s1.loopType);
        assertEquals(55, s1.volume);
        assertTrue(s1.setPanning);
        assertEquals(200, s1.defaultPanning);
        assertEquals(8363, s1.baseFrequency);

        // Sample 2
        Sample s2 = mod.getInstrumentContainer().getSample(1);
        assertNotNull(s2);
        assertEquals("Lead 16bit", s2.name);
        assertEquals(16, s2.sampleLength);
        assertEquals(11025, s2.baseFrequency);
        assertTrue((s2.sampleType & ModConstants.SM_16BIT) != 0);
        assertTrue((s2.sampleType & ModConstants.SM_PCMU) != 0);

        // Pattern checks
        Pattern pat = mod.getPatternContainer().getPattern(0);
        assertEquals(64, pat.getRowCount());

        // Row 0, Ch 0: note C-5 (61), instr 1, vol 50 in vol column, tempo 140 in effect column
        PatternElement r0c0 = pat.getPatternElement(0, 0);
        assertEquals(61, r0c0.getNoteIndex());
        assertEquals(1, r0c0.getInstrument());
        assertEquals(0x01, r0c0.getVolumeEffect());
        assertEquals(50, r0c0.getVolumeEffectOp());
        assertEquals(0x14, r0c0.getEffect());
        assertEquals(140, r0c0.getEffectOp());

        // Row 0, Ch 1: E83 -> extra fine porta up (0x06, 0xE3)
        PatternElement r0c1 = pat.getPatternElement(0, 1);
        assertEquals(0x06, r0c1.getEffect());
        assertEquals(0xE3, r0c1.getEffectOp());

        // Row 0, Ch 2: S01 -> surround S91 (0x13, 0x91)
        PatternElement r0c2 = pat.getPatternElement(0, 2);
        assertEquals(0x13, r0c2.getEffect());
        assertEquals(0x91, r0c2.getEffectOp());

        // Row 1, Ch 0: 4-bit pan 0x88 moved to vol column, porta up 0xF0 clamped to 0xDF
        PatternElement r1c0 = pat.getPatternElement(1, 0);
        assertEquals(0x08, r1c0.getVolumeEffect());
        assertEquals((8 * 64 + 8) / 15, r1c0.getVolumeEffectOp());
        assertEquals(0x06, r1c0.getEffect());
        assertEquals(0xDF, r1c0.getEffectOp());

        // Verify mixer renders audio without error
        BasicModMixer mixer = mod.getModMixer(44100, ModConstants.INTERPOLATION_LINEAR, ModConstants.AMIGAEMULATION_NONE, ModConstants.PLAYER_LOOP_DEACTIVATED, 0);
        assertNotNull(mixer);
        long[] left = new long[512];
        long[] right = new long[512];
        assertTrue(mixer.mixIntoBuffer(left, right, 512) > 0);
    }

    @Test
    void testInvalidHeaderThrows(@TempDir Path tempDir) throws IOException {
        Path badFile = tempDir.resolve("bad.gdm");
        Files.write(badFile, new byte[200]);

        GeneralDigitalMusicMod mod = new GeneralDigitalMusicMod();
        try (ModfileInputStream in = new ModfileInputStream(badFile.toFile())) {
            assertThrows(IOException.class, () -> mod.loadModFile(in));
        }
    }
}
