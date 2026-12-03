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


class ImagoOrpheusModTest {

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

    private static void writeZeroes(ByteArrayOutputStream out, int count) {
        for (int i = 0; i < count; i++) out.write(0);
    }

    private static void writePaddedNull(ByteArrayOutputStream out, String text, int len) {
        byte[] src = text.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i < len; i++) {
            out.write(i < src.length ? src[i] : 0);
        }
    }

    private static byte[] buildImfModule() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // IMFFileHeader (576 bytes)
        writePaddedNull(out, "Test IMF Song", 32);
        writeU16LE(out, 2); // ordNum = 2 (pat 0, skip 0xFF)
        writeU16LE(out, 1); // patNum = 1
        writeU16LE(out, 1); // insNum = 1
        writeU16LE(out, 1); // flags = linearSlides
        writeZeroes(out, 8); // unused1
        out.write(6);   // tempo (speed)
        out.write(125); // bpm
        out.write(64);  // master
        out.write(64);  // amp
        writeZeroes(out, 8); // unused2
        out.writeBytes("IM10".getBytes(StandardCharsets.ISO_8859_1));

        // 32 IMFChannel entries (16 bytes each = 512 bytes)
        // Ch 0: enabled, pan 64
        writePaddedNull(out, "Lead", 12);
        out.write(0); out.write(0); out.write(64); out.write(0);
        // Ch 1: muted (status=1), pan 192
        writePaddedNull(out, "Bass", 12);
        out.write(0); out.write(0); out.write(192); out.write(1);
        // Ch 2..31: disabled (status=2)
        for (int chn = 2; chn < 32; chn++) {
            writeZeroes(out, 15);
            out.write(2);
        }

        // Order list (256 bytes)
        out.write(0);
        out.write(0xFF); // skip
        for (int i = 2; i < 256; i++) out.write(0xFF);

        // Pattern 0 (8 rows)
        ByteArrayOutputStream patBody = new ByteArrayOutputStream();
        // Row 0, Ch 0: note + 2 effects: note 0x40 (oct 4, C -> rawNote 60 -> noteIndex 61), instr 1,
        //              e1 = 0x0C (volume=48), e2 = 0x02 (BPM=140)
        patBody.write(0 | 0x20 | 0xC0);
        patBody.write(0x40);
        patBody.write(1);
        patBody.write(0x0C);
        patBody.write(48);
        patBody.write(0x02);
        patBody.write(140);
        patBody.write(0x00); // end row 0

        // Row 1, Ch 0: note 160 (KEY_OFF), instr 0, 1 effect: 0x0E (fine volslide up 0x30 -> 0x3F)
        patBody.write(0 | 0x20 | 0x40);
        patBody.write(160);
        patBody.write(0);
        patBody.write(0x0E);
        patBody.write(0x30);
        patBody.write(0x00); // end row 1

        // Row 2, Ch 0: 1 effect: 0x21 (Xxx) param 0xA2 (pattern loop -> 0xB2)
        patBody.write(0 | 0x40);
        patBody.write(0x21);
        patBody.write(0xA2);
        patBody.write(0x00); // end row 2

        // Rows 3..7 empty
        for (int r = 3; r < 8; r++) patBody.write(0x00);

        byte[] patBytes = patBody.toByteArray();
        writeU16LE(out, 4 + patBytes.length); // length including 4-byte header
        writeU16LE(out, 8);                   // numRows = 8
        out.writeBytes(patBytes);

        // Instrument 0 (IMFInstrument, 384 bytes)
        writePaddedNull(out, "Orpheus Synth", 32);
        // map[120]: map notes 0..59 to sample 0, 60..119 to sample 1
        for (int i = 0; i < 120; i++) out.write(i < 60 ? 0 : 1);
        writeZeroes(out, 8); // unused
        // nodes[3][16] (3 * 64 = 192 bytes)
        // Vol env: (0, 64), (10, 32), (20, 0)
        writeU16LE(out, 0); writeU16LE(out, 64);
        writeU16LE(out, 10); writeU16LE(out, 32);
        writeU16LE(out, 20); writeU16LE(out, 0);
        writeZeroes(out, 13 * 4);
        // Pan env: 2 default nodes
        writeU16LE(out, 0); writeU16LE(out, 128);
        writeU16LE(out, 10); writeU16LE(out, 128);
        writeZeroes(out, 14 * 4);
        // Filter env: (0, 0 -> mirrored 255 >> 2 = 63), (10, 128 -> mirrored 127 >> 2 = 31)
        writeU16LE(out, 0); writeU16LE(out, 0);
        writeU16LE(out, 10); writeU16LE(out, 128);
        writeZeroes(out, 14 * 4);
        // env[3] (3 * 8 = 24 bytes)
        // Vol env: 3 points, sustain=1, loopStart=0, loopEnd=2, flags=enabled|sustain (0x03)
        out.write(3); out.write(1); out.write(0); out.write(2); out.write(0x03); writeZeroes(out, 3);
        // Pan env: disabled
        out.write(2); out.write(0); out.write(0); out.write(0); out.write(0x00); writeZeroes(out, 3);
        // Filter env: enabled (0x01)
        out.write(2); out.write(0); out.write(0); out.write(0); out.write(0x01); writeZeroes(out, 3);
        writeU16LE(out, 512); // fadeout
        writeU16LE(out, 2);   // smpNum = 2
        out.writeBytes("II10".getBytes(StandardCharsets.ISO_8859_1));

        // Sample 0 (64-byte header + 16 bytes 8-bit signed PCM)
        writePaddedNull(out, "SMP0.WAV", 13);
        writeZeroes(out, 3);
        writeU32LE(out, 16);   // length
        writeU32LE(out, 4);    // loopStart
        writeU32LE(out, 12);   // loopEnd
        writeU32LE(out, 8363); // c5Speed
        out.write(60);         // volume
        out.write(128);        // panning
        writeZeroes(out, 14);
        out.write(0x01 | 0x08); // smpLoop | smpPanning
        writeZeroes(out, 5);
        writeU16LE(out, 0);
        writeU32LE(out, 0);
        out.writeBytes("IS10".getBytes(StandardCharsets.ISO_8859_1));
        for (int i = 0; i < 16; i++) out.write((byte) (Math.sin(i * Math.PI / 8.0) * 100));

        // Sample 1 (64-byte header + 32 bytes 16-bit signed PCM ping-pong)
        writePaddedNull(out, "SMP1.WAV", 13);
        writeZeroes(out, 3);
        writeU32LE(out, 32);    // length in bytes (16 frames)
        writeU32LE(out, 8);     // loopStart in bytes (4 frames)
        writeU32LE(out, 24);    // loopEnd in bytes (12 frames)
        writeU32LE(out, 11025); // c5Speed
        out.write(64);
        out.write(200);
        writeZeroes(out, 14);
        out.write(0x01 | 0x02 | 0x04); // smpLoop | smpPingPong | smp16Bit
        writeZeroes(out, 5);
        writeU16LE(out, 0);
        writeU32LE(out, 0);
        out.writeBytes("IS10".getBytes(StandardCharsets.ISO_8859_1));
        for (int i = 0; i < 16; i++) writeU16LE(out, (short) (Math.sin(i * Math.PI / 8.0) * 16000));

        return out.toByteArray();
    }

    @Test
    void testCheckLoadingPossibleAndSpiDiscovery(@TempDir Path tempDir) throws IOException {
        byte[] data = buildImfModule();
        ImagoOrpheusMod loader = new ImagoOrpheusMod();

        assertTrue(loader.checkLoadingPossible(new ByteArrayInputStream(data)));

        byte[] bad = data.clone();
        bad[60] = 'X';
        assertFalse(loader.checkLoadingPossible(new ByteArrayInputStream(bad)));

        assertInstanceOf(ImagoOrpheusMod.class, ModuleFactory.getModuleFromExtension("imf"));
        assertInstanceOf(ImagoOrpheusMod.class, ModuleFactory.getModuleFromStream(new ByteArrayInputStream(data)));

        Path file = tempDir.resolve("test.imf");
        Files.write(file, data);
        Module loaded = ModuleFactory.getInstance(file.toFile());
        assertInstanceOf(ImagoOrpheusMod.class, loaded);
        assertEquals("Test IMF Song", loaded.getSongName());
    }

    @Test
    void testLoadImfDetails(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("song.imf");
        Files.write(file, buildImfModule());

        ImagoOrpheusMod mod = new ImagoOrpheusMod();
        try (ModfileInputStream in = new ModfileInputStream(file.toFile())) {
            assertTrue(mod.checkLoadingPossible(in));
            mod.loadModFile(in);
        }

        assertEquals("Test IMF Song", mod.getSongName());
        assertEquals("Imago Orpheus", mod.getTrackerName());
        assertEquals("IMF", mod.getModID());
        assertEquals(2, mod.getNChannels());
        assertEquals(1, mod.getNPattern());
        assertEquals(1, mod.getNInstruments());
        assertEquals(2, mod.getNSamples());
        assertEquals(2, mod.getSongLength());
        assertEquals(0, mod.getArrangement()[0]);
        assertEquals(ModConstants.IGNORE_PAT_INDEX, mod.getArrangement()[1]);
        assertEquals(ModConstants.IT_LINEAR_TABLE, mod.getFrequencyTable());

        // Channel panning & mute
        assertEquals(64 * 256 / 255, mod.getPanningValue(0));
        assertTrue((mod.getPanningValue(1) & ModConstants.CHANNEL_IS_MUTED) != 0);
        assertEquals("Lead", mod.getPatternContainer().getChannelName(0));
        assertEquals("Bass", mod.getPatternContainer().getChannelName(1));

        // Instrument & envelopes
        Instrument ins = mod.getInstrumentContainer().getInstrument(0);
        assertNotNull(ins);
        assertEquals("Orpheus Synth", ins.name);
        assertEquals(512, ins.volumeFadeOut);
        assertTrue(ins.volumeEnvelope.on);
        assertTrue(ins.volumeEnvelope.sustain);
        assertEquals(3, ins.volumeEnvelope.nPoints);
        assertFalse(ins.panningEnvelope.on);
        assertTrue(ins.pitchEnvelope.on);
        assertTrue(ins.pitchEnvelope.filter);
        assertEquals(63, ins.pitchEnvelope.value[0]);
        assertEquals(31, ins.pitchEnvelope.value[1]);

        // Samples
        Sample s0 = mod.getInstrumentContainer().getSample(0);
        assertEquals("SMP0.WAV", s0.name);
        assertEquals(16, s0.sampleLength);
        assertEquals(4, s0.loopStart);
        assertEquals(12, s0.loopStop);
        assertEquals(ModConstants.LOOP_ON, s0.loopType);
        assertTrue(s0.setPanning);

        Sample s1 = mod.getInstrumentContainer().getSample(1);
        assertEquals("SMP1.WAV", s1.name);
        assertEquals(16, s1.sampleLength);
        assertEquals(4, s1.loopStart);
        assertEquals(12, s1.loopStop);
        assertEquals(ModConstants.LOOP_ON | ModConstants.LOOP_IS_PINGPONG, s1.loopType);
        assertTrue((s1.sampleType & ModConstants.SM_16BIT) != 0);

        // Pattern checks
        Pattern pat = mod.getPatternContainer().getPattern(0);
        assertEquals(8, pat.getRowCount());

        // Row 0, Ch 0: note C-5 (61), instr 1, vol 48, BPM 140
        PatternElement r0c0 = pat.getPatternElement(0, 0);
        assertEquals(61, r0c0.getNoteIndex());
        assertEquals(1, r0c0.getInstrument());
        assertEquals(0x01, r0c0.getVolumeEffect());
        assertEquals(48, r0c0.getVolumeEffectOp());
        assertEquals(0x14, r0c0.getEffect());
        assertEquals(140, r0c0.getEffectOp());

        // Row 1, Ch 0: KEY_OFF + fine volslide 0x3F
        PatternElement r1c0 = pat.getPatternElement(1, 0);
        assertEquals(ModConstants.KEY_OFF, r1c0.getNoteIndex());
        assertEquals(0x04, r1c0.getEffect());
        assertEquals(0x3F, r1c0.getEffectOp());

        // Row 2, Ch 0: XA2 -> SB2 (0x13, 0xB2)
        PatternElement r2c0 = pat.getPatternElement(2, 0);
        assertEquals(0x13, r2c0.getEffect());
        assertEquals(0xB2, r2c0.getEffectOp());

        // Verify mixer renders audio without error
        BasicModMixer mixer = mod.getModMixer(44100, ModConstants.INTERPOLATION_LINEAR, ModConstants.AMIGAEMULATION_NONE, ModConstants.PLAYER_LOOP_DEACTIVATED, 0);
        assertNotNull(mixer);
        long[] left = new long[512];
        long[] right = new long[512];
        assertTrue(mixer.mixIntoBuffer(left, right, 512) > 0);
    }

    @Test
    void testInvalidHeaderThrows(@TempDir Path tempDir) throws IOException {
        Path badFile = tempDir.resolve("bad.imf");
        Files.write(badFile, new byte[600]);

        ImagoOrpheusMod mod = new ImagoOrpheusMod();
        try (ModfileInputStream in = new ModfileInputStream(badFile.toFile())) {
            assertThrows(IOException.class, () -> mod.loadModFile(in));
        }
    }
}
