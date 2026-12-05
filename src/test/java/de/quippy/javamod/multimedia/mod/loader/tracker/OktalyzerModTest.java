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


class OktalyzerModTest {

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

    private static void writePaddedNull(ByteArrayOutputStream out, String text, int len) {
        byte[] src = text.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i < len; i++) {
            out.write(i < src.length ? src[i] : 0);
        }
    }

    private static void writeChunk(ByteArrayOutputStream out, String id, byte[] data) {
        out.writeBytes(id.getBytes(StandardCharsets.ISO_8859_1));
        writeU32BE(out, data.length);
        out.writeBytes(data);
    }

    /**
     * Builds a synthetic 6-channel OKT module (Paula ch0 paired -> ch0+ch1, ch1 raw -> ch2, ch2 paired -> ch3+ch4, ch3 raw -> ch5)
     * with 2 samples (sample 1 = type "B" looped, sample 2 = type "4" raw Paula).
     */
    private static byte[] buildOktModule() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("OKTASONG".getBytes(StandardCharsets.ISO_8859_1));

        // CMOD: [1, 0, 1, 0] -> 6 channels (ch0+ch1 paired L, ch2 raw R, ch3+ch4 paired R, ch5 raw L)
        ByteArrayOutputStream cmod = new ByteArrayOutputStream();
        writeU16BE(cmod, 1);
        writeU16BE(cmod, 0);
        writeU16BE(cmod, 1);
        writeU16BE(cmod, 0);
        writeChunk(out, "CMOD", cmod.toByteArray());

        // SAMP: 2 samples (32 bytes each)
        ByteArrayOutputStream samp = new ByteArrayOutputStream();
        // Sample 1: type 2 ("B", both), length 16, loop 4..12 (words: start=2, len=4), vol 50
        writePaddedNull(samp, "Bass Both", 20);
        writeU32BE(samp, 16);
        writeU16BE(samp, 2);
        writeU16BE(samp, 4);
        writeU16BE(samp, 50);
        writeU16BE(samp, 2);
        // Sample 2: type 1 ("4", raw Paula only), length 16, no loop, vol 64
        writePaddedNull(samp, "Raw Lead", 20);
        writeU32BE(samp, 16);
        writeU16BE(samp, 0);
        writeU16BE(samp, 0);
        writeU16BE(samp, 64);
        writeU16BE(samp, 1);
        writeChunk(out, "SAMP", samp.toByteArray());

        // SPEE: default speed = 5
        ByteArrayOutputStream spee = new ByteArrayOutputStream();
        writeU16BE(spee, 5);
        writeChunk(out, "SPEE", spee.toByteArray());

        // PLEN: 1 order
        ByteArrayOutputStream plen = new ByteArrayOutputStream();
        writeU16BE(plen, 1);
        writeChunk(out, "PLEN", plen.toByteArray());

        // PATT: order 0, followed by padding
        writeChunk(out, "PATT", new byte[] {0, 0, 0, 0});

        // PBOD: 1 pattern, 8 rows * 6 channels * 4 bytes
        ByteArrayOutputStream pbod = new ByteArrayOutputStream();
        writeU16BE(pbod, 8); // 8 rows
        for (int row = 0; row < 8; row++) {
            for (int chn = 0; chn < 6; chn++) {
                if (row == 0 && chn == 0) {
                    // Paired channel 0 with type "B" looped sample 1 -> remapped to 1 + 36 = 37, vol=64
                    // Effect 31 (V) param 0x30 -> CMD_CHANNELVOLUME 48 shared with ch 1
                    pbod.write(13); // note 13 -> NOTE_MIDDLEC (61)
                    pbod.write(0);  // instr 0 -> sample 1
                    pbod.write(31); // V Volume
                    pbod.write(0x30);
                } else if (row == 0 && chn == 2) {
                    // Raw Paula channel 2 with sample 2, effect 31 (V) param 0x28 -> VOLCMD_VOLUME 40
                    pbod.write(13);
                    pbod.write(1); // sample 2
                    pbod.write(31);
                    pbod.write(0x28);
                } else if (row == 1 && chn == 2) {
                    // Effect 27 (R Release sample) -> KEY_OFF
                    pbod.write(0);
                    pbod.write(0);
                    pbod.write(27);
                    pbod.write(0);
                } else if (row == 2 && chn == 2) {
                    // Effect 1 (Portamento Down period -> pitch up 0x06) param 0x08
                    pbod.write(0);
                    pbod.write(0);
                    pbod.write(1);
                    pbod.write(0x08);
                } else {
                    pbod.write(0); pbod.write(0); pbod.write(0); pbod.write(0);
                }
            }
        }
        writeChunk(out, "PBOD", pbod.toByteArray());

        // SBOD for sample 1 & sample 2
        byte[] pcm1 = new byte[16];
        byte[] pcm2 = new byte[16];
        for (int i = 0; i < 16; i++) {
            pcm1[i] = (byte) (Math.sin(i * Math.PI / 8.0) * 100);
            pcm2[i] = (byte) (Math.cos(i * Math.PI / 8.0) * 100);
        }
        writeChunk(out, "SBOD", pcm1);
        writeChunk(out, "SBOD", pcm2);

        return out.toByteArray();
    }

    @Test
    void testCheckLoadingPossibleAndSpiDiscovery(@TempDir Path tempDir) throws IOException {
        byte[] data = buildOktModule();
        OktalyzerMod loader = new OktalyzerMod();

        assertTrue(loader.checkLoadingPossible(new ByteArrayInputStream(data)));
        assertFalse(loader.checkLoadingPossible(new ByteArrayInputStream("NOTOKT!!".getBytes(StandardCharsets.ISO_8859_1))));

        assertInstanceOf(OktalyzerMod.class, ModuleFactory.getModuleFromExtension("okt"));
        assertInstanceOf(OktalyzerMod.class, ModuleFactory.getModuleFromStream(new ByteArrayInputStream(data)));

        Path file = tempDir.resolve("test.okt");
        Files.write(file, data);
        Module loaded = ModuleFactory.getInstance(file.toFile());
        assertInstanceOf(OktalyzerMod.class, loaded);
    }

    @Test
    void testLoadOktDetails(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("song.okt");
        Files.write(file, buildOktModule());

        OktalyzerMod mod = new OktalyzerMod();
        try (ModfileInputStream in = new ModfileInputStream(file.toFile())) {
            assertTrue(mod.checkLoadingPossible(in));
            mod.loadModFile(in);
        }

        assertEquals("Oktalyzer", mod.getTrackerName());
        assertEquals("OKT", mod.getModID());
        assertEquals(6, mod.getNChannels());
        assertEquals(1, mod.getNPattern());
        assertEquals(1, mod.getSongLength());
        assertEquals(5, mod.getTempo());
        assertEquals(125, mod.getBPMSpeed());
        assertTrue(mod.supportsAmigaFilter());

        // Panning: ch0/1 = 0x40 (L), ch2 = 0xC0 (R), ch3/4 = 0xC0 (R), ch5 = 0x40 (L)
        assertEquals(0x40, mod.getPanningValue(0));
        assertEquals(0x40, mod.getPanningValue(1));
        assertEquals(0xC0, mod.getPanningValue(2));
        assertEquals(0xC0, mod.getPanningValue(3));
        assertEquals(0xC0, mod.getPanningValue(4));
        assertEquals(0x40, mod.getPanningValue(5));

        // Sample 1 (sustain looped) + its unlooped copy at index 36 (1-based 37)
        assertEquals(37, mod.getNSamples());
        Sample s1 = mod.getInstrumentContainer().getSample(0);
        assertEquals("Bass Both", s1.name);
        assertEquals(16, s1.sampleLength);
        assertEquals(8287, s1.baseFrequency);
        assertEquals(ModConstants.LOOP_SUSTAIN_ON, s1.loopType);
        assertEquals(4, s1.sustainLoopStart);
        assertEquals(12, s1.sustainLoopStop);

        Sample s1Copy = mod.getInstrumentContainer().getSample(36);
        assertNotNull(s1Copy);
        assertEquals(0, s1Copy.loopType);
        assertEquals(16, s1Copy.sampleLength);

        // Pattern checks
        Pattern pat = mod.getPatternContainer().getPattern(0);
        assertEquals(8, pat.getRowCount());

        // Row 0, Ch 0: paired channel remapped to sample 37, vol=64, shared channel volume 48
        PatternElement r0c0 = pat.getPatternElement(0, 0);
        assertEquals(ModConstants.NOTE_MIDDLEC, r0c0.getNoteIndex());
        assertEquals(37, r0c0.getInstrument());
        assertEquals(0x01, r0c0.getVolumeEffect());
        assertEquals(64, r0c0.getVolumeEffectOp());
        assertEquals(0x0D, r0c0.getEffect()); // CMD_CHANNELVOLUME
        assertEquals(0x30, r0c0.getEffectOp());

        // Row 0, Ch 1: received shared channel volume from paired Ch 0
        PatternElement r0c1 = pat.getPatternElement(0, 1);
        assertEquals(0x0D, r0c1.getEffect());
        assertEquals(0x30, r0c1.getEffectOp());

        // Row 0, Ch 2: raw Paula channel, vol column 0x28 (40)
        PatternElement r0c2 = pat.getPatternElement(0, 2);
        assertEquals(2, r0c2.getInstrument());
        assertEquals(0x01, r0c2.getVolumeEffect());
        assertEquals(0x28, r0c2.getVolumeEffectOp());

        // Row 1, Ch 2: R Release -> KEY_OFF
        PatternElement r1c2 = pat.getPatternElement(1, 2);
        assertEquals(ModConstants.KEY_OFF, r1c2.getNoteIndex());

        // Row 2, Ch 2: Portamento up 0x08
        PatternElement r2c2 = pat.getPatternElement(2, 2);
        assertEquals(0x06, r2c2.getEffect());
        assertEquals(0x08, r2c2.getEffectOp());

        // Verify mixer renders audio without error
        BasicModMixer mixer = mod.getModMixer(44100, ModConstants.INTERPOLATION_LINEAR, ModConstants.AMIGAEMULATION_NONE, ModConstants.PLAYER_LOOP_DEACTIVATED, 0);
        assertNotNull(mixer);
        long[] left = new long[512];
        long[] right = new long[512];
        assertTrue(mixer.mixIntoBuffer(left, right, 512) > 0);
    }

    @Test
    void testInvalidHeaderThrows(@TempDir Path tempDir) throws IOException {
        Path badFile = tempDir.resolve("bad.okt");
        Files.write(badFile, new byte[64]);

        OktalyzerMod mod = new OktalyzerMod();
        try (ModfileInputStream in = new ModfileInputStream(badFile.toFile())) {
            assertThrows(IOException.class, () -> mod.loadModFile(in));
        }
    }
}
