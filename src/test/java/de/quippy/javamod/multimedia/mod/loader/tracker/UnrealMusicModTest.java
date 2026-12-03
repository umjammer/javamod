package de.quippy.javamod.multimedia.mod.loader.tracker;

import java.io.BufferedInputStream;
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
import de.quippy.javamod.multimedia.mod.mixer.BasicModMixer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class UnrealMusicModTest {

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

    /**
     * Encodes a signed integer into Unreal compact index format.
     */
    private static void writeCompactIndex(ByteArrayOutputStream out, int value) {
        boolean negative = value < 0;
        long v = negative ? -(long) value : value;
        int b0 = (int) (v & 0x3F);
        v >>>= 6;
        if (negative) b0 |= 0x80;
        if (v != 0) b0 |= 0x40;
        out.write(b0);
        while (v != 0) {
            int b = (int) (v & 0x7F);
            v >>>= 7;
            if (v != 0) b |= 0x80;
            out.write(b);
        }
    }

    private static void writeNameEntry(ByteArrayOutputStream out, String name, int packageVersion) {
        byte[] bytes = name.getBytes(StandardCharsets.ISO_8859_1);
        if (packageVersion >= 64) {
            writeCompactIndex(out, bytes.length + 1);
        }
        out.writeBytes(bytes);
        out.write(0); // NUL terminator
        writeU32LE(out, 0); // object flags
    }

    /**
     * Wraps raw embedded module bytes inside a valid Unreal Music Package (UMX).
     */
    private static byte[] wrapInUmx(byte[] embeddedMod, int packageVersion, String trackName) {
        // 1. Name table: [0]="None", [1]="Music", [2]="Core", [3]="Class", [4]=trackName
        ByteArrayOutputStream nameTable = new ByteArrayOutputStream();
        writeNameEntry(nameTable, "None", packageVersion);
        writeNameEntry(nameTable, "Music", packageVersion);
        writeNameEntry(nameTable, "Core", packageVersion);
        writeNameEntry(nameTable, "Class", packageVersion);
        writeNameEntry(nameTable, trackName, packageVersion);
        byte[] nameBytes = nameTable.toByteArray();

        // 2. Import table: 1 entry representing class "Music" (name index 1)
        ByteArrayOutputStream importTable = new ByteArrayOutputStream();
        writeCompactIndex(importTable, 2); // class package ("Core")
        writeCompactIndex(importTable, 3); // class name ("Class")
        if (packageVersion >= 60) {
            writeU32LE(importTable, 0); // package
        } else {
            writeCompactIndex(importTable, 0);
        }
        writeCompactIndex(importTable, 1); // object name ("Music")
        byte[] importBytes = importTable.toByteArray();

        // 3. Export object payload (properties + format header + compact size + embeddedMod)
        ByteArrayOutputStream objPayload = new ByteArrayOutputStream();
        writeCompactIndex(objPayload, 0); // property name = "None"
        if (packageVersion >= 62) {
            writeCompactIndex(objPayload, 1); // format index
            writeU32LE(objPayload, 0);        // unknown/end offset
        } else {
            writeCompactIndex(objPayload, 1); // format index
        }
        writeCompactIndex(objPayload, embeddedMod.length);
        objPayload.writeBytes(embeddedMod);
        byte[] objBytes = objPayload.toByteArray();

        int nameOffset = 36;
        int importOffset = nameOffset + nameBytes.length;
        int objOffset = importOffset + importBytes.length;
        int exportOffset = objOffset + objBytes.length;

        // 4. Export table: 1 entry pointing to objOffset, objClass = ~0 = -1 (import index 0 = "Music")
        ByteArrayOutputStream exportTable = new ByteArrayOutputStream();
        writeCompactIndex(exportTable, -1); // ~(-1) == 0 -> classes[0] == "music"
        writeCompactIndex(exportTable, 0);  // parent
        if (packageVersion >= 60) {
            writeU32LE(exportTable, 0); // group
        }
        writeCompactIndex(exportTable, 4); // object name (trackName)
        writeU32LE(exportTable, 0); // flags
        writeCompactIndex(exportTable, objBytes.length);
        writeCompactIndex(exportTable, objOffset);
        byte[] exportBytes = exportTable.toByteArray();

        // 5. Assemble UMX file
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xC1); out.write(0x83); out.write(0x2A); out.write(0x9E); // magic
        writeU16LE(out, packageVersion);
        writeU16LE(out, 0); // licenseMode
        writeU32LE(out, 0); // flags
        writeU32LE(out, 5); // nameCount
        writeU32LE(out, nameOffset);
        writeU32LE(out, 1); // exportCount
        writeU32LE(out, exportOffset);
        writeU32LE(out, 1); // importCount
        writeU32LE(out, importOffset);

        out.writeBytes(nameBytes);
        out.writeBytes(importBytes);
        out.writeBytes(objBytes);
        out.writeBytes(exportBytes);
        return out.toByteArray();
    }

    @Test
    void testCheckLoadingPossibleAndSpiDiscovery(@TempDir Path tempDir) throws IOException {
        byte[] innerMod = Files.readAllBytes(Path.of("src/test/resources/test.mod"));
        byte[] umxData = wrapInUmx(innerMod, 68, "TestTrack");

        UnrealMusicMod loader = new UnrealMusicMod();
        assertTrue(loader.checkLoadingPossible(new ByteArrayInputStream(umxData)));

        byte[] bad = umxData.clone();
        bad[0] = 0x00;
        assertFalse(loader.checkLoadingPossible(new ByteArrayInputStream(bad)));

        assertInstanceOf(UnrealMusicMod.class, ModuleFactory.getModuleFromExtension("umx"));
        assertInstanceOf(UnrealMusicMod.class, ModuleFactory.getModuleFromStream(new ByteArrayInputStream(umxData)));

        Path file = tempDir.resolve("test.umx");
        Files.write(file, umxData);
        Module loaded = ModuleFactory.getInstance(file.toFile());
        assertInstanceOf(UnrealMusicMod.class, loaded);
        assertEquals("UMX", loaded.getModID());
        assertTrue(loaded.getTrackerName().startsWith("Unreal Music Package ("));
        assertTrue(loaded.getNChannels() > 0);
    }

    @Test
    void testLoadUmxV61AndV68AndMixAudio(@TempDir Path tempDir) throws IOException {
        byte[] innerMod = Files.readAllBytes(Path.of("src/test/resources/test.mod"));

        for (int pkgVer : new int[] {61, 68}) {
            Path file = tempDir.resolve("track_v" + pkgVer + ".umx");
            Files.write(file, wrapInUmx(innerMod, pkgVer, "Foregone"));

            UnrealMusicMod mod = new UnrealMusicMod();
            try (ModfileInputStream in = new ModfileInputStream(file.toFile())) {
                assertTrue(mod.checkLoadingPossible(in));
                mod.loadModFile(in);
            }

            assertEquals("UMX", mod.getModID());
            assertEquals(4, mod.getNChannels());
            assertTrue(mod.getSongLength() > 0);
            assertNotNull(mod.getInstrumentContainer());
            assertNotNull(mod.getPatternContainer());

            BasicModMixer mixer = mod.getModMixer(44100, ModConstants.INTERPOLATION_LINEAR, ModConstants.AMIGAEMULATION_NONE, ModConstants.PLAYER_LOOP_DEACTIVATED, 0);
            assertNotNull(mixer);
            long[] left = new long[512];
            long[] right = new long[512];
            assertTrue(mixer.mixIntoBuffer(left, right, 512) > 0);
        }
    }

    @Test
    void testLoadViaBufferedSpiStream(@TempDir Path tempDir) throws IOException {
        byte[] innerMod = Files.readAllBytes(Path.of("src/test/resources/test.mod"));
        Path file = tempDir.resolve("buffered.umx");
        Files.write(file, wrapInUmx(innerMod, 68, "Jack"));

        try (BufferedInputStream bis = new BufferedInputStream(Files.newInputStream(file), 1024 * 1024)) {
            UnrealMusicMod mod = new UnrealMusicMod();
            bis.mark(8192);
            assertTrue(mod.checkLoadingPossible(bis));
            bis.reset();
            mod.loadModFile(new de.quippy.javamod.io.SpiModfileInputStream(bis));
            assertEquals("UMX", mod.getModID());
            assertEquals(4, mod.getNChannels());
            assertTrue(mod.getSongLength() > 0);
        }
    }

    @Test
    void testInvalidHeaderThrows(@TempDir Path tempDir) throws IOException {
        Path badFile = tempDir.resolve("bad.umx");
        Files.write(badFile, new byte[64]);

        UnrealMusicMod mod = new UnrealMusicMod();
        try (ModfileInputStream in = new ModfileInputStream(badFile.toFile())) {
            assertThrows(IOException.class, () -> mod.loadModFile(in));
        }
    }
}
