/*
 * Copyright (c) 2024 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.sampled.mod;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.function.Predicate;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineEvent;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.UnsupportedAudioFileException;

import de.quippy.javamod.mixer.Mixer;
import de.quippy.javamod.multimedia.MultimediaContainer;
import de.quippy.javamod.multimedia.MultimediaContainerManager;
import de.quippy.javamod.multimedia.mod.ModContainer;
import vavi.util.Debug;
import vavi.util.properties.annotation.Property;
import vavi.util.properties.annotation.PropsEntity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIf;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static de.quippy.javamod.io.SpiModfileInputStream.MAX_BUFFER_SIZE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static vavi.sound.SoundUtil.volume;
import static vavix.util.DelayedWorker.later;


/**
 * TestCase.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (umjammer)
 * @version 0.00 2024/11/24 umjammer initial version <br>
 */
@PropsEntity(url = "file:local.properties")
class TestCase {

    static boolean localPropertiesExists() {
        return Files.exists(Paths.get("local.properties"));
    }

    @BeforeEach
    void setup() throws Exception {
        if (localPropertiesExists()) {
            PropsEntity.Util.bind(this);
        }

        System.setProperty("javamod.player.opl.oplversion", opl);

Debug.println("volume: " + volume + ", opl: " + System.getProperty("javamod.player.opl.oplversion"));
    }

    static boolean onIde = System.getProperty("vavi.test", "").equals("ide");
    static long time = onIde ? 1000 * 1000 : 9 * 1000;

    @Property(name = "vavi.test.volume")
    double volume = 0.2;

    @Property
    String mod = "src/test/resources/test.mod";

    @Property
    String dm2;

    @Property
    String opl = "";

    @Property
    String dir;

    @Property
    String ext;

    @Test
    @Disabled("for creating prototype")
    @DisplayName("output to stream")
    void testP0() throws Exception {
        MultimediaContainerManager.setIsHeadlessMode(true);
        MultimediaContainer container = MultimediaContainerManager.getMultimediaContainer(mod);
        Mixer mixer = container.createNewMixer();
        mixer.setSoundOutputStream(new ModSoundOutputStream());
        mixer.startPlayback();
    }

    @Test
    @Disabled("for creating prototype")
    @DisplayName("container direct")
    void testP1() throws Exception {
        ModContainer container = new ModContainer();
        container.setInputStream(new BufferedInputStream(Files.newInputStream(Path.of(mod)), MAX_BUFFER_SIZE));
        Mixer mixer = container.createNewMixer();
        mixer.setSoundOutputStream(new ModSoundOutputStream());
        mixer.startPlayback();
    }

    @Test
    @DisplayName("directly")
    void test0() throws Exception {

        Path path = Paths.get(mod);
Debug.println("path: " + path);
        AudioInputStream sourceAis = new ModAudioFileReader().getAudioInputStream(new BufferedInputStream(Files.newInputStream(path), MAX_BUFFER_SIZE));

        AudioFormat inAudioFormat = sourceAis.getFormat();
Debug.println("IN: " + inAudioFormat);
        AudioFormat outAudioFormat = new AudioFormat(
                inAudioFormat.getSampleRate(),
                16,
                inAudioFormat.getChannels(),
                true,
                inAudioFormat.isBigEndian());
Debug.println("OUT: " + outAudioFormat);

        assertTrue(AudioSystem.isConversionSupported(outAudioFormat, inAudioFormat));

        AudioInputStream pcmAis = new ModFormatConversionProvider().getAudioInputStream(outAudioFormat, sourceAis);
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, pcmAis.getFormat());
        SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info);
        line.open(pcmAis.getFormat());
        line.addLineListener(ev -> Debug.println(ev.getType()));
        line.start();

        volume(line, volume);

        byte[] buf = new byte[line.getBufferSize()];
        while (!later(time).come()) {
            int r = pcmAis.read(buf, 0, buf.length);
            if (r < 0) {
                break;
            }
            line.write(buf, 0, r);
        }
        line.drain();
        line.stop();
        line.close();
    }

    @Test
    @DisplayName("via spi")
    void test1() throws Exception {

        Path path = Paths.get(mod);
Debug.println("path: " + path);
        AudioInputStream sourceAis = AudioSystem.getAudioInputStream(new BufferedInputStream(Files.newInputStream(path), MAX_BUFFER_SIZE));

        AudioFormat inAudioFormat = sourceAis.getFormat();
Debug.println("IN: " + inAudioFormat);
        AudioFormat outAudioFormat = new AudioFormat(
                inAudioFormat.getSampleRate(),
                16,
                inAudioFormat.getChannels(),
                true,
                inAudioFormat.isBigEndian());
Debug.println("OUT: " + outAudioFormat);

        assertTrue(AudioSystem.isConversionSupported(outAudioFormat, inAudioFormat));

        AudioInputStream pcmAis = AudioSystem.getAudioInputStream(outAudioFormat, sourceAis);
Debug.println(pcmAis.getClass().getName());
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, pcmAis.getFormat());
        SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info);
        line.open(pcmAis.getFormat());
        line.addLineListener(ev -> Debug.println(ev.getType()));
        line.start();

        volume(line, volume);

        byte[] buf = new byte[line.getBufferSize()];
        while (!later(time).come()) {
            int r = pcmAis.read(buf, 0, buf.length);
            if (r < 0) {
                break;
            }
            line.write(buf, 0, r);
        }
        line.drain();
        line.stop();
        line.close();
    }

    @Test
    @DisplayName("another input type 2")
    @DisabledIf("localPropertiesExists")
    void test2() throws Exception {
        URL url = Paths.get(mod).toUri().toURL();
        AudioInputStream ais = AudioSystem.getAudioInputStream(url);
Debug.print(ais.getFormat().getEncoding());
        assertEquals(ModEncoding.valueOf("MOD"), ais.getFormat().getEncoding());
    }

    @Test
    @DisplayName("another input type 3")
    @DisabledIf("localPropertiesExists")
    void test3() throws Exception {
        File file = Paths.get(mod).toFile();
        AudioInputStream ais = AudioSystem.getAudioInputStream(file);
Debug.print(ais.getClass().getName());
        assertEquals(ModEncoding.valueOf("MOD"), ais.getFormat().getEncoding());
    }

    @Test
    @EnabledIf("localPropertiesExists")
    @DisplayName("Delta Music 2.0 (.dm2) loader")
    void testDM2() throws Exception {
        Path path = Paths.get(dm2);
        assertTrue(Files.exists(path));
        AudioInputStream sourceAis = AudioSystem.getAudioInputStream(new BufferedInputStream(Files.newInputStream(path), MAX_BUFFER_SIZE));
        AudioFormat inAudioFormat = sourceAis.getFormat();
        AudioFormat outAudioFormat = new AudioFormat(
                inAudioFormat.getSampleRate(),
                16,
                inAudioFormat.getChannels(),
                true,
                inAudioFormat.isBigEndian());
        assertTrue(AudioSystem.isConversionSupported(outAudioFormat, inAudioFormat));
        AudioInputStream pcmAis = AudioSystem.getAudioInputStream(outAudioFormat, sourceAis);
        
        // Read the entire stream to check total bytes and max amplitude
        byte[] buf = new byte[8192];
        long totalRead = 0;
        int maxVal = 0;
        int r;
        try {
            while ((r = pcmAis.read(buf)) != -1) {
                totalRead += r;
                for (int i = 0; i < r - 1; i += 2) {
                    short val = (short) ((buf[i] & 0xFF) | (buf[i+1] << 8));
                    int absVal = Math.abs(val);
                    if (absVal > maxVal) {
                        maxVal = absVal;
                    }
                }
            }
            System.out.println("PCM Total Read: " + totalRead + " bytes, Max Amplitude: " + maxVal);
        } catch (Exception e) {
            System.out.println("PCM Read Exception: " + e.getMessage());
            Debug.printStackTrace(e);
        }

        pcmAis.close();
    }

    @Test
    @DisplayName("when unsupported file coming")
    void test5() throws Exception {
        InputStream is = TestCase.class.getResourceAsStream("/test.caf");
        int available = is.available();
        UnsupportedAudioFileException e = assertThrows(UnsupportedAudioFileException.class, () -> AudioSystem.getAudioInputStream(is));
Debug.println(e.getMessage() + ", " + is);
Debug.printStackTrace(e);
        assertEquals(available, is.available()); // spi must not consume input stream even one byte
    }

    @Test
    @DisplayName("clip")
    @DisabledIf("localPropertiesExists") // this never start for looped song like sid
    void test4() throws Exception {

        AudioInputStream ais = AudioSystem.getAudioInputStream(Paths.get(mod).toFile());
        AudioFormat inFormat = ais.getFormat();
Debug.println(ais.getFormat());

        Clip clip = AudioSystem.getClip();
        CountDownLatch cdl = new CountDownLatch(1);
        clip.addLineListener(ev -> {
Debug.println(ev.getType());
            if (ev.getType() == LineEvent.Type.STOP)
                cdl.countDown();
        });
        clip.open(AudioSystem.getAudioInputStream(new AudioFormat(inFormat.getSampleRate(), 16, inFormat.getChannels(), true, inFormat.isBigEndian()), ais));
        volume(clip, volume);
        clip.start();
        if (!onIde) {
            Thread.sleep(time);
            clip.stop();
Debug.println("Interrupt");
        } else {
            cdl.await();
        }
        clip.drain();
        clip.stop();
        clip.close();
    }

    /**
     * @param dir separated by ';'
     * @param ext separated by ','
     */
    static List<Path> listFilesUnderDirFilteredByExt(String dir, String ext) {
//Debug.println("dir: " + dir);
//Debug.println("ext: " + ext);
        Predicate<Path> x = p -> Arrays.stream(ext.split(",")).anyMatch(e -> p.getFileName().toString().toLowerCase().endsWith(e));
        return Arrays.stream(dir.split(File.pathSeparator)).flatMap(d -> {
            try {
                return Files.walk(Paths.get(d)).filter(x);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }).toList();
    }

    @Test
    @DisplayName("play random one in the dir filtered by ext")
    @EnabledIfSystemProperty(named = "vavi.test", matches = "ide")
    void test6() throws Exception {
        listFilesUnderDirFilteredByExt(dir, ext).stream()
                .sorted((a, b) -> Math.random() < 0.5 ? -1 : 1)
                .forEach(p -> {
                    try {
Debug.println("path: " + p);
                        AudioInputStream sourceAis = AudioSystem.getAudioInputStream(new BufferedInputStream(Files.newInputStream(p), MAX_BUFFER_SIZE));

                        AudioFormat inAudioFormat = sourceAis.getFormat();
Debug.println("IN: " + inAudioFormat);
                        AudioFormat outAudioFormat = new AudioFormat(
                                inAudioFormat.getSampleRate(),
                                16,
                                inAudioFormat.getChannels(),
                                true,
                                inAudioFormat.isBigEndian());
Debug.println("OUT: " + outAudioFormat);

                        assertTrue(AudioSystem.isConversionSupported(outAudioFormat, inAudioFormat));

                        AudioInputStream pcmAis = AudioSystem.getAudioInputStream(outAudioFormat, sourceAis);
Debug.println(pcmAis.getClass().getName());
                        DataLine.Info info = new DataLine.Info(SourceDataLine.class, pcmAis.getFormat());
                        SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info);
                        line.open(pcmAis.getFormat());
                        line.addLineListener(ev -> Debug.println(ev.getType()));
                        line.start();

                        volume(line, volume);

                        byte[] buf = new byte[line.getBufferSize()];
                        while (!later(time).come()) {
                            int r = pcmAis.read(buf, 0, buf.length);
                            if (r < 0) {
                                break;
                            }
                            line.write(buf, 0, r);
                        }
                        line.drain();
                        line.stop();
                        line.close();
                    } catch (Exception _) {
                    }
                });
    }
}
