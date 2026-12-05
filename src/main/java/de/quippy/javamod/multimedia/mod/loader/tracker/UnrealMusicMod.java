/*
 * @(#) UnrealMusicMod.java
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

import java.io.ByteArrayInputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import de.quippy.javamod.io.ModfileInputStream;
import de.quippy.javamod.io.RandomAccessInputStream;
import de.quippy.javamod.io.SpiModfileInputStream;
import de.quippy.javamod.multimedia.mod.loader.Module;
import de.quippy.javamod.multimedia.mod.midi.MidiMacros;
import de.quippy.javamod.multimedia.mod.mixer.BasicModMixer;


/**
 * Unreal Music Package (UMX) container loader, ported from OpenMPT's
 * ContainerUMX.cpp and UMXTools.cpp.
 * <p>
 * Extracts the embedded music module (IT, S3M, XM, MOD, etc.) from Unreal Engine 1
 * packages (Unreal, Unreal Tournament, Deus Ex, etc.) and delegates loading and
 * mixing to the matching {@link Module} implementation.
 */
public class UnrealMusicMod extends Module {

    private static final String[] MODFILEEXTENSION = {
            "umx"
    };

    private static final int UMX_HEADER_SIZE = 36;
    private static final String REQUIRED_TYPE = "music";

    private Module delegate;

    @Override
    public String[] getFileExtensionList() {
        return MODFILEEXTENSION;
    }

    @Override
    public BasicModMixer getModMixer(int sampleRate, int doISP, int doAmigaEmulation, int doNoLoops, int maxNNAChannels) {
        return delegate.getModMixer(sampleRate, doISP, doAmigaEmulation, doNoLoops, maxNNAChannels);
    }

    @Override
    public int getPanningSeparation() {
        return delegate.getPanningSeparation();
    }

    @Override
    public int getPanningValue(int channel) {
        return delegate.getPanningValue(channel);
    }

    @Override
    public int getChannelVolume(int channel) {
        return delegate.getChannelVolume(channel);
    }

    @Override
    public int getFrequencyTable() {
        return delegate.getFrequencyTable();
    }

    @Override
    public String getSongMessage() {
        return delegate.getSongMessage();
    }

    @Override
    public MidiMacros getMidiConfig() {
        return delegate.getMidiConfig();
    }

    @Override
    public boolean getFT2Tremolo() {
        return delegate.getFT2Tremolo();
    }

    @Override
    public boolean getModSpeedIsTicks() {
        return delegate.getModSpeedIsTicks();
    }

    @Override
    public boolean supportsAmigaFilter() {
        return delegate.supportsAmigaFilter();
    }

    private static final class UMXFileHeader {
        int packageVersion;
        int licenseMode;
        long flags;
        long nameCount;
        long nameOffset;
        long exportCount;
        long exportOffset;
        long importCount;
        long importOffset;

        static UMXFileHeader parse(byte[] buf) {
            if (buf == null || buf.length < UMX_HEADER_SIZE) {
                return null;
            }
            if ((buf[0] & 0xFF) != 0xC1 || (buf[1] & 0xFF) != 0x83
                    || (buf[2] & 0xFF) != 0x2A || (buf[3] & 0xFF) != 0x9E) {
                return null;
            }
            UMXFileHeader h = new UMXFileHeader();
            h.packageVersion = readU16LE(buf, 4);
            h.licenseMode = readU16LE(buf, 6);
            h.flags = readU32LE(buf, 8);
            h.nameCount = readU32LE(buf, 12);
            h.nameOffset = readU32LE(buf, 16);
            h.exportCount = readU32LE(buf, 20);
            h.exportOffset = readU32LE(buf, 24);
            h.importCount = readU32LE(buf, 28);
            h.importOffset = readU32LE(buf, 32);
            return h;
        }

        boolean isValid() {
            long maxU32 = 0xFFFFFFFFL;
            return nameOffset >= UMX_HEADER_SIZE
                    && exportOffset >= UMX_HEADER_SIZE
                    && importOffset >= UMX_HEADER_SIZE
                    && nameCount > 0 && nameCount <= maxU32 / 5L
                    && exportCount > 0 && exportCount <= maxU32 / 8L
                    && importCount > 0 && importCount <= maxU32 / 4L
                    && maxU32 - nameCount * 5L >= nameOffset
                    && maxU32 - exportCount * 8L >= exportOffset
                    && maxU32 - importCount * 4L >= importOffset;
        }

        long getMinimumFileSize() {
            long min = Math.max(nameOffset + nameCount * 5L, exportOffset + exportCount * 8L);
            return Math.max(min, importOffset + importCount * 4L);
        }
    }

    private static int readFully(RandomAccessInputStream in, byte[] buf, int off, int len) throws IOException {
        int total = 0;
        while (total < len) {
            int r = in.read(buf, off + total, len - total);
            if (r <= 0) {
                break;
            }
            total += r;
        }
        return total;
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

    /**
     * Reads a compressed signed Unreal integer (compact index).
     */
    private static int readIndex(RandomAccessInputStream in) throws IOException {
        int b = in.read();
        if (b < 0) return 0;
        boolean isSigned = (b & 0x80) != 0;
        long result = b & 0x3F;
        int shift = 6;

        if ((b & 0x40) != 0) {
            do {
                b = in.read();
                if (b < 0) break;
                long data = b & 0x7F;
                result |= (data << shift);
                shift += 7;
            } while ((b & 0x80) != 0 && shift < 32);
        }

        if (isSigned) {
            return (result <= Integer.MAX_VALUE) ? (int) (-result) : Integer.MIN_VALUE;
        }
        return (int) result;
    }

    private static String readNameTableEntry(RandomAccessInputStream in, int packageVersion) throws IOException {
        if (packageVersion >= 64) {
            int length = readIndex(in);
            if (length <= 0) {
                return "";
            }
        }
        StringBuilder sb = new StringBuilder();
        int chr;
        while ((chr = in.read()) > 0) {
            if (chr >= 'A' && chr <= 'Z') {
                chr = chr - 'A' + 'a';
            }
            sb.append((char) chr);
        }
        in.skip(4); // Object flags
        return sb.toString();
    }

    private static List<String> readNameTable(RandomAccessInputStream in, UMXFileHeader header) throws IOException {
        List<String> names = new ArrayList<>();
        if (header.nameOffset >= in.getLength()) {
            return names;
        }
        in.seek(header.nameOffset);
        for (long i = 0; i < header.nameCount && in.getFilePointer() + 5 <= in.getLength(); i++) {
            names.add(readNameTableEntry(in, header.packageVersion));
        }
        return names;
    }

    private static boolean findNameTableEntry(RandomAccessInputStream in, UMXFileHeader header, String target) throws IOException {
        long oldPos = in.getFilePointer();
        boolean found = false;
        if (header.nameOffset < in.getLength()) {
            in.seek(header.nameOffset);
            for (long i = 0; i < header.nameCount && in.getFilePointer() + 5 <= in.getLength(); i++) {
                if (target.equals(readNameTableEntry(in, header.packageVersion))) {
                    found = true;
                    break;
                }
            }
        }
        in.seek(oldPos);
        return found;
    }

    private static List<Integer> readImportTable(RandomAccessInputStream in, UMXFileHeader header, List<String> names) throws IOException {
        List<Integer> classes = new ArrayList<>();
        if (header.importOffset >= in.getLength()) {
            return classes;
        }
        in.seek(header.importOffset);
        for (long i = 0; i < header.importCount && in.getFilePointer() + 4 <= in.getLength(); i++) {
            readIndex(in); // Class package
            readIndex(in); // Class name
            if (header.packageVersion >= 60) {
                in.skip(4); // Package
            } else {
                readIndex(in);
            }
            int objName = readIndex(in);
            if (objName >= 0 && objName < names.size()) {
                classes.add(objName);
            }
        }
        return classes;
    }

    private static final class ExportResult {
        final byte[] data;
        final String name;

        ExportResult(byte[] data, String name) {
            this.data = data;
            this.name = name;
        }
    }

    private static ExportResult readExportTableEntry(RandomAccessInputStream in, UMXFileHeader header,
                                                     List<Integer> classes, List<String> names, String filterType) throws IOException {
        long objClass = Integer.toUnsignedLong(~readIndex(in));
        if (objClass >= classes.size()) {
            return null;
        }

        readIndex(in); // Object parent
        if (header.packageVersion >= 60) {
            in.skip(4); // Internal package / group
        }
        int objName = readIndex(in);
        in.skip(4); // Object flags
        int objSize = readIndex(in);
        int objOffset = readIndex(in);
        if (objSize <= 0 || objOffset <= UMX_HEADER_SIZE) {
            return null;
        }
        if (filterType != null && !filterType.equals(names.get(classes.get((int) objClass)))) {
            return null;
        }
        if ((long) objOffset + objSize > in.getLength()) {
            return null;
        }

        long savedPos = in.getFilePointer();
        try {
            in.seek(objOffset);
            long chunkEnd = (long) objOffset + objSize;

            if (header.packageVersion < 40) {
                in.skip(8);
            }
            if (header.packageVersion < 60) {
                in.skip(16);
            }
            readIndex(in); // Object properties ("none")

            if (header.packageVersion >= 120) {
                readIndex(in);
                in.skip(8);
            } else if (header.packageVersion >= 100) {
                in.skip(4);
                readIndex(in);
                in.skip(4);
            } else if (header.packageVersion >= 62) {
                readIndex(in);
                in.skip(4);
            } else {
                readIndex(in);
            }

            int size = readIndex(in);
            if (size <= 0 || in.getFilePointer() + size > chunkEnd) {
                return null;
            }
            byte[] data = new byte[size];
            int read = readFully(in, data, 0, size);
            if (read < size) {
                return null;
            }
            String name = (objName >= 0 && objName < names.size()) ? names.get(objName) : "";
            return new ExportResult(data, name);
        } finally {
            in.seek(savedPos);
        }
    }

    @Override
    public boolean checkLoadingPossible(ModfileInputStream inputStream) throws IOException {
        if (inputStream.getLength() < UMX_HEADER_SIZE) {
            return false;
        }
        byte[] buf = new byte[UMX_HEADER_SIZE];
        int read = readFully(inputStream, buf, 0, UMX_HEADER_SIZE);
        UMXFileHeader header = (read >= UMX_HEADER_SIZE) ? UMXFileHeader.parse(buf) : null;
        boolean ok = header != null && header.isValid()
                && inputStream.getLength() >= header.getMinimumFileSize()
                && findNameTableEntry(inputStream, header, REQUIRED_TYPE);
        inputStream.seek(0);
        return ok;
    }

    /**
     * 36 bytes (UMX FileHeader)
     */
    @Override
    public boolean checkLoadingPossible(InputStream inputStream) throws IOException {
        DataInput di = new DataInputStream(inputStream);
        byte[] buf = new byte[UMX_HEADER_SIZE];
        di.readFully(buf);
        UMXFileHeader header = UMXFileHeader.parse(buf);
        return header != null && header.isValid();
    }

    private static Module findAndLoadInnerModule(byte[] musicData) throws IOException {
        for (Module candidate : ServiceLoader.load(Module.class)) {
            if (candidate instanceof UnrealMusicMod) {
                continue;
            }
            try {
                ByteArrayInputStream probe = new ByteArrayInputStream(musicData);
                if (candidate.checkLoadingPossible(probe)) {
                    Module instance = candidate.getClass().getDeclaredConstructor().newInstance();
                    instance.loadModFile(new SpiModfileInputStream(new ByteArrayInputStream(musicData)));
                    return instance;
                }
            } catch (Exception ignore) {
                // Try next registered loader
            }
        }
        throw new IOException("No supported module format found inside UMX package");
    }

    @Override
    protected void loadModFileInternal(RandomAccessInputStream inputStream) throws IOException {
        byte[] buf = new byte[UMX_HEADER_SIZE];
        if (readFully(inputStream, buf, 0, UMX_HEADER_SIZE) < UMX_HEADER_SIZE) {
            throw new IOException("Truncated UMX header");
        }
        UMXFileHeader header = UMXFileHeader.parse(buf);
        if (header == null || !header.isValid() || inputStream.getLength() < header.getMinimumFileSize()) {
            throw new IOException("Invalid UMX package header");
        }

        List<String> names = readNameTable(inputStream, header);
        List<Integer> classes = readImportTable(inputStream, header, names);

        ExportResult extracted = null;
        inputStream.seek(header.exportOffset);
        for (long i = 0; i < header.exportCount && inputStream.getFilePointer() + 8 <= inputStream.getLength(); i++) {
            ExportResult res = readExportTableEntry(inputStream, header, classes, names, REQUIRED_TYPE);
            if (res != null && res.data.length > 0) {
                extracted = res;
                break;
            }
        }
        if (extracted == null) {
            throw new IOException("No music export found in UMX package");
        }

        delegate = findAndLoadInnerModule(extracted.data);

        // Mirror metadata from the delegate into this Module instance
        setModType(delegate.getModType());
        setModID("UMX");
        setVersion(delegate.getVersion());
        setTrackerName("Unreal Music Package (" + delegate.getTrackerName() + ")");
        String songName = delegate.getSongName();
        setSongName((songName != null && !songName.isEmpty()) ? songName : extracted.name);
        setNChannels(delegate.getNChannels());
        setNPattern(delegate.getNPattern());
        setNInstruments(delegate.getNInstruments());
        setNSamples(delegate.getNSamples());
        setSongLength(delegate.getSongLength());
        setSongRestart(delegate.getSongRestart());
        setTempo(delegate.getTempo());
        setBPMSpeed(delegate.getBPMSpeed());
        setBaseVolume(delegate.getBaseVolume());
        setMixingPreAmp(delegate.getMixingPreAmp());
        setSynthMixingPreAmp(delegate.getSynthMixingPreAmp());
        setSongFlags(delegate.getSongFlags());
        setArrangement(delegate.getArrangement());
        setInstrumentContainer(delegate.getInstrumentContainer());
        setPatternContainer(delegate.getPatternContainer());
        this.author = delegate.getAuthor();
        this.tempoMode = delegate.getTempoMode();
        this.rowsPerBeat = delegate.getRowsPerBeat();
        this.rowsPerMeasure = delegate.getRowsPerMeasure();
        this.tempoSwing = delegate.getTempoSwing();
        this.resampling = delegate.getResampling();
    }
}
