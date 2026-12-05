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


class DigiTrakkerModTest {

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

    private static void writePaddedSpace(ByteArrayOutputStream out, String text, int len) {
        byte[] src = text.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i < len; i++) {
            out.write(i < src.length ? src[i] : ' ');
        }
    }

    private static void writeChunk(ByteArrayOutputStream out, String id, byte[] data) {
        out.write(id.charAt(0));
        out.write(id.charAt(1));
        writeU32LE(out, data.length);
        out.writeBytes(data);
    }

    /**
     * Encodes an 8-bit signed PCM array using MDL Huffman delta compression (LSB-first).
     */
    private static byte[] encodeMdl8BitHuffman(byte[] pcm) {
        ByteArrayOutputStream bitsOut = new ByteArrayOutputStream();
        int bitBuf = 0;
        int bitCount = 0;
        int prev = 0;
        for (byte b : pcm) {
            int cur = b & 0xFF;
            int diff = (cur - prev) & 0xFF;
            prev = cur;

            int sign = 0;
            int mag = diff;
            if (diff >= 128) {
                sign = 1;
                mag = (~diff) & 0xFF;
            }
            // Write sign bit
            bitBuf |= (sign << bitCount++);
            if (mag < 8) {
                // mode = 1, 3-bit mag
                bitBuf |= (1 << bitCount++);
                bitBuf |= (mag << bitCount);
                bitCount += 3;
            } else {
                // mode = 0, unary 0s for (mag - 8) / 16, then 1, then 4-bit rem
                bitBuf |= (0 << bitCount++);
                int rem = mag - 8;
                while (rem >= 16) {
                    bitBuf |= (0 << bitCount++);
                    rem -= 16;
                }
                bitBuf |= (1 << bitCount++);
                bitBuf |= (rem << bitCount);
                bitCount += 4;
            }
            while (bitCount >= 8) {
                bitsOut.write(bitBuf & 0xFF);
                bitBuf >>>= 8;
                bitCount -= 8;
            }
        }
        if (bitCount > 0) {
            bitsOut.write(bitBuf & 0xFF);
        }
        // Pad to at least 4 bytes (SampleIO requires packedSize >= 4)
        while (bitsOut.size() < 4) {
            bitsOut.write(0);
        }
        byte[] payload = bitsOut.toByteArray();
        ByteArrayOutputStream res = new ByteArrayOutputStream();
        writeU32LE(res, payload.length);
        res.writeBytes(payload);
        return res.toByteArray();
    }

    private static byte[] buildMdlV11Module() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // MDLFileHeader (5 bytes): "DMDL" + version 0x11 (Digitrakker 3)
        out.writeBytes("DMDL".getBytes(StandardCharsets.ISO_8859_1));
        out.write(0x11);

        // IN chunk: MDLInfoBlock (91 bytes) + 1 order + 2*8 channel names
        ByteArrayOutputStream in = new ByteArrayOutputStream();
        writePaddedSpace(in, "Test MDL Song", 32);
        writePaddedSpace(in, "MDL Author", 20);
        writeU16LE(in, 1); // numOrders
        writeU16LE(in, 0); // restartPos
        in.write(255); // globalVol
        in.write(6);   // speed
        in.write(125); // tempo
        // chnSetup[32]: ch0 pan 32 (64), ch1 pan 96 (192), ch2..31 muted (0x80)
        in.write(32);
        in.write(96);
        for (int c = 2; c < 32; c++) in.write(0x80);
        // Orders
        in.write(0);
        // Channel names (2 * 8 bytes)
        writePaddedSpace(in, "Lead", 8);
        writePaddedSpace(in, "Bass", 8);
        writeChunk(out, "IN", in.toByteArray());

        // ME chunk (CR line endings)
        writeChunk(out, "ME", "Line 1\rLine 2".getBytes(StandardCharsets.ISO_8859_1));

        // Prepare sample 1 (uncompressed 8-bit) and sample 2 (Huffman-compressed 8-bit)
        byte[] smp1Pcm = new byte[16];
        byte[] smp2Pcm = new byte[16];
        for (int i = 0; i < 16; i++) {
            smp1Pcm[i] = (byte) (Math.sin(i * Math.PI / 8.0) * 100);
            smp2Pcm[i] = (byte) (i * 5 - 35);
        }
        byte[] smp2Packed = encodeMdl8BitHuffman(smp2Pcm);

        // IS chunk (2 samples)
        ByteArrayOutputStream is = new ByteArrayOutputStream();
        is.write(2); // numSamples
        // Sample 1: uncompressed 8-bit, looped 4..12 (loopLen = 8)
        is.write(1); // sampleIndex = 1
        writePaddedSpace(is, "Uncomp 8bit", 32);
        writePaddedSpace(is, "SMP1", 8);
        writeU32LE(is, 8363); // c4speed (-> c5Speed 16726)
        writeU32LE(is, 16);   // length
        writeU32LE(is, 4);    // loopStart
        writeU32LE(is, 8);    // loopLen
        is.write(255);        // volume (unused in v1)
        is.write(0x00);       // flags: 8-bit uncompressed
        // Sample 2: Huffman-compressed 8-bit, ping-pong loop 2..10
        is.write(2); // sampleIndex = 2
        writePaddedSpace(is, "Packed 8bit", 32);
        writePaddedSpace(is, "SMP2", 8);
        writeU32LE(is, 11025);
        writeU32LE(is, 16);
        writeU32LE(is, 2);
        writeU32LE(is, 8);
        is.write(255);
        is.write(0x02 | 0x04); // ping-pong | MDL compressed
        writeChunk(out, "IS", is.toByteArray());

        // SA chunk
        ByteArrayOutputStream sa = new ByteArrayOutputStream();
        sa.writeBytes(smp1Pcm);
        sa.writeBytes(smp2Packed);
        writeChunk(out, "SA", sa.toByteArray());

        // VE chunk (1 volume envelope #0)
        ByteArrayOutputStream ve = new ByteArrayOutputStream();
        ve.write(1); // 1 envelope
        ve.write(0); // envNum = 0
        // nodes[15]: (1, 64), (10, 32), (10, 0), rest 0
        ve.write(1); ve.write(64);
        ve.write(10); ve.write(32);
        ve.write(10); ve.write(0);
        for (int n = 3; n < 15; n++) { ve.write(0); ve.write(0); }
        ve.write(0x11); // flags: sustain enabled (0x10) at node 1
        ve.write(0x00); // loop
        writeChunk(out, "VE", ve.toByteArray());

        // II chunk (1 instrument #1 mapping notes 0..119 to sample 1, volume 200, env #0 enabled)
        ByteArrayOutputStream ii = new ByteArrayOutputStream();
        ii.write(1); // numInstruments
        ii.write(1); // ins = 1
        ii.write(1); // numSamples = 1
        writePaddedSpace(ii, "Digi Lead", 32);
        // MDLSampleHeader (14 bytes)
        ii.write(1);   // smpNum = 1
        ii.write(119); // lastNote
        ii.write(200); // volume -> (200+2)/4 = 50
        ii.write(0x80 | 0x40 | 0); // volEnvFlags: env enabled | default vol enabled | env #0
        ii.write(80);  // panning -> 160
        ii.write(0x40); // panEnvFlags: default pan enabled
        writeU16LE(ii, 1024); // fadeout -> (1024+1)/2 = 512
        ii.write(4);   // vibSpeed
        ii.write(8);   // vibDepth -> (8+3)/4 = 2
        ii.write(0);   // vibSweep -> 255
        ii.write(2);   // vibType (square)
        ii.write(0);   // reserved
        ii.write(0);   // freqEnvFlags
        writeChunk(out, "II", ii.toByteArray());

        // TR chunk (1 track)
        ByteArrayOutputStream trk1 = new ByteArrayOutputStream();
        // Row 0: new note (y=3), x = NOTE | SAMPLE | VOLUME | EFFECTS | PARAM1 | PARAM2 (0x3F)
        // note=61 (C-5), instr=1, vol=240 (-> 60), e1=0x07 (TEMPO), e2=0x00, p1=140, p2=0
        trk1.write((0x3F << 2) | 3);
        trk1.write(61);
        trk1.write(1);
        trk1.write(240);
        trk1.write(0x07); // e1=7, e2=0
        trk1.write(140);
        trk1.write(0);
        // Row 1: repeat previous note once (y=1, x=0)
        trk1.write((0 << 2) | 1);
        // Row 2: skip 1 empty row (y=0, x=0) -> jumps to row 3
        trk1.write((0 << 2) | 0);
        // Row 3: new note with KEY_OFF (note=255) + pattern break BCD 0x12 (-> 12)
        trk1.write(((0x01 | 0x08 | 0x10) << 2) | 3);
        trk1.write(255); // KEY_OFF
        trk1.write(0x0D); // e1=0x0D (pattern break)
        trk1.write(0x12); // BCD 12
        // Row 4: copy row 0 (y=2, x=0)
        trk1.write((0 << 2) | 2);

        ByteArrayOutputStream tr = new ByteArrayOutputStream();
        writeU16LE(tr, 1); // numTracks = 1
        byte[] trk1Bytes = trk1.toByteArray();
        writeU16LE(tr, trk1Bytes.length);
        tr.writeBytes(trk1Bytes);
        writeChunk(out, "TR", tr.toByteArray());

        // PA chunk (1 pattern, 2 channels, 8 rows)
        ByteArrayOutputStream pa = new ByteArrayOutputStream();
        pa.write(1); // numPats = 1
        pa.write(2); // channels = 2
        pa.write(7); // lastRow = 7 (8 rows)
        writePaddedSpace(pa, "Main Pat", 16);
        writeU16LE(pa, 1); // ch 0 -> track 1
        writeU16LE(pa, 0); // ch 1 -> empty
        writeChunk(out, "PA", pa.toByteArray());

        return out.toByteArray();
    }

    @Test
    void testCheckLoadingPossibleAndSpiDiscovery(@TempDir Path tempDir) throws IOException {
        byte[] data = buildMdlV11Module();
        DigiTrakkerMod loader = new DigiTrakkerMod();

        assertTrue(loader.checkLoadingPossible(new ByteArrayInputStream(data)));

        byte[] bad = data.clone();
        bad[4] = 0x20;
        assertFalse(loader.checkLoadingPossible(new ByteArrayInputStream(bad)));

        assertInstanceOf(DigiTrakkerMod.class, ModuleFactory.getModuleFromExtension("mdl"));
        assertInstanceOf(DigiTrakkerMod.class, ModuleFactory.getModuleFromStream(new ByteArrayInputStream(data)));

        Path file = tempDir.resolve("test.mdl");
        Files.write(file, data);
        Module loaded = ModuleFactory.getInstance(file.toFile());
        assertInstanceOf(DigiTrakkerMod.class, loaded);
        assertEquals("Test MDL Song", loaded.getSongName());
    }

    @Test
    void testLoadMdlDetailsAndHuffmanDecompression(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("song.mdl");
        Files.write(file, buildMdlV11Module());

        DigiTrakkerMod mod = new DigiTrakkerMod();
        try (ModfileInputStream in = new ModfileInputStream(file.toFile())) {
            assertTrue(mod.checkLoadingPossible(in));
            mod.loadModFile(in);
        }

        assertEquals("Test MDL Song", mod.getSongName());
        assertEquals("MDL Author", mod.getAuthor());
        assertEquals("Digitrakker 3", mod.getTrackerName());
        assertEquals("MDL", mod.getModID());
        assertEquals("Line 1\nLine 2", mod.getSongMessage());
        assertEquals(2, mod.getNChannels());
        assertEquals(1, mod.getNPattern());
        assertEquals(1, mod.getNInstruments());
        assertEquals(2, mod.getNSamples());
        assertEquals(1, mod.getSongLength());
        assertEquals(64, mod.getPanningValue(0));
        assertEquals(192, mod.getPanningValue(1));
        assertEquals("Lead", mod.getPatternContainer().getChannelName(0));
        assertEquals("Bass", mod.getPatternContainer().getChannelName(1));

        // Instrument & volume envelope
        Instrument ins = mod.getInstrumentContainer().getInstrument(0);
        assertNotNull(ins);
        assertEquals("Digi Lead", ins.name);
        assertEquals(512, ins.volumeFadeOut);
        assertNotNull(ins.volumeEnvelope);
        assertTrue(ins.volumeEnvelope.on);
        assertTrue(ins.volumeEnvelope.sustain);
        assertTrue(ins.volumeEnvelope.loop); // fake loop at end for key-off fadeout

        // Sample 1 (uncompressed)
        Sample s1 = mod.getInstrumentContainer().getSample(0);
        assertEquals("Uncomp 8bit", s1.name);
        assertEquals(16, s1.sampleLength);
        assertEquals(8363 * 2, s1.baseFrequency);
        assertEquals(50, s1.volume);
        assertTrue(s1.setPanning);
        assertEquals(160, s1.defaultPanning);
        assertEquals(4, s1.loopStart);
        assertEquals(12, s1.loopStop);
        assertEquals(ModConstants.LOOP_ON, s1.loopType);

        // Sample 2 (Huffman-compressed 8-bit) - verify exact decoded PCM values!
        Sample s2 = mod.getInstrumentContainer().getSample(1);
        assertEquals("Packed 8bit", s2.name);
        assertEquals(16, s2.sampleLength);
        assertEquals(ModConstants.LOOP_ON | ModConstants.LOOP_IS_PINGPONG, s2.loopType);
        for (int i = 0; i < 16; i++) {
            long expected = ModConstants.promoteSigned8BitToSigned32Bit((byte) (i * 5 - 35));
            assertEquals(expected, s2.sampleL[Sample.INTERPOLATION_LOOK_AHEAD + i], "Decoded Huffman sample mismatch at " + i);
        }

        // Pattern checks
        Pattern pat = mod.getPatternContainer().getPattern(0);
        assertEquals("Main Pat", pat.getPatternName());
        assertEquals(8, pat.getRowCount());

        // Row 0 & Row 1 (repeated) & Row 4 (copied from row 0)
        for (int r : new int[] {0, 1, 4}) {
            PatternElement pe = pat.getPatternElement(r, 0);
            assertEquals(61, pe.getNoteIndex());
            assertEquals(1, pe.getInstrument());
            assertEquals(0x01, pe.getVolumeEffect());
            assertEquals(60, pe.getVolumeEffectOp());
            assertEquals(0x14, pe.getEffect()); // CMD_TEMPO
            assertEquals(140, pe.getEffectOp());
        }

        // Row 2: skipped empty
        assertEquals(0, pat.getPatternElement(2, 0).getNoteIndex());

        // Row 3: KEY_OFF + pattern break 12
        PatternElement r3 = pat.getPatternElement(3, 0);
        assertEquals(ModConstants.KEY_OFF, r3.getNoteIndex());
        assertEquals(0x03, r3.getEffect());
        assertEquals(12, r3.getEffectOp());

        // Verify mixer renders audio without error
        BasicModMixer mixer = mod.getModMixer(44100, ModConstants.INTERPOLATION_LINEAR, ModConstants.AMIGAEMULATION_NONE, ModConstants.PLAYER_LOOP_DEACTIVATED, 0);
        assertNotNull(mixer);
        long[] left = new long[512];
        long[] right = new long[512];
        assertTrue(mixer.mixIntoBuffer(left, right, 512) > 0);
    }

    @Test
    void testInvalidHeaderThrows(@TempDir Path tempDir) throws IOException {
        Path badFile = tempDir.resolve("bad.mdl");
        Files.write(badFile, new byte[64]);

        DigiTrakkerMod mod = new DigiTrakkerMod();
        try (ModfileInputStream in = new ModfileInputStream(badFile.toFile())) {
            assertThrows(IOException.class, () -> mod.loadModFile(in));
        }
    }
}
